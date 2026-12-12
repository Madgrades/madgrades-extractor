package com.madgrades.extractor.normalize

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import org.apache.commons.csv.CSVFormat

/** What one normalize run wrote. [errors] are rows that disagree on a value their key fixes. */
data class Result(val written: List<Path>, val errors: List<String>)

private typealias CleanRow = Map<String, String>

/**
 * Normalizes a cleaned dataset ([input]/grades and [input]/dir, as `clean` writes them) into the
 * relational [Tables], written to [output]: `<table>.csv` for tables across terms and
 * `<table>/<term>.csv` for tables per term.
 *
 * Reads one term at a time, so memory stays bounded by the largest report.
 */
fun normalize(input: Path, output: Path): Result {
  val gradeFiles = termFiles(input.resolve("grades"))
  val dirFiles = termFiles(input.resolve("dir"))
  require(gradeFiles.isNotEmpty() || dirFiles.isNotEmpty()) {
    "no cleaned CSVs in $input/grades or $input/dir"
  }

  val entities = Entities()
  val errors = mutableListOf<String>()
  val written = mutableListOf<Path>()
  val gradesByTerm = gradeFiles.toMap()
  val dirsByTerm = dirFiles.toMap()
  for (term in (gradesByTerm.keys + dirsByTerm.keys).sorted()) {
    val gradeRows = gradesByTerm[term]?.let(::readCsv).orEmpty()
    val dirRows = dirsByTerm[term]?.let(::readCsv).orEmpty()
    entities.add(term, gradeRows, dirRows)
    written.add(write(Tables.OFFERINGS, term, offerings(term, gradeRows, dirRows), output))
    if (gradeRows.isNotEmpty()) written.add(write(Tables.GRADES, term, grades(gradeRows), output))
    if (dirRows.isEmpty()) continue
    written.add(write(Tables.SECTIONS, term, sections(dirRows, errors), output))
    written.add(
      write(Tables.MEETINGS, term, distinct(Tables.MEETINGS, dirRows.filter(::meets)), output)
    )
    written.add(
      write(
        Tables.TEACHINGS,
        term,
        distinct(Tables.TEACHINGS, dirRows.filter { it.getValue("instructor_id").isNotEmpty() }),
        output,
      )
    )
  }
  written.add(write(Tables.SUBJECTS, null, entities.subjects.rows(), output))
  written.add(write(Tables.INSTRUCTORS, null, entities.instructors.rows(), output))
  written.addAll(SourceTables.write(input, output))
  ProgramCip.write(input, output).forEach(::println)
  return Result(written, errors)
}

/** The CSVs in [dir], by term. */
private fun termFiles(dir: Path): List<Pair<Int, Path>> =
  if (!dir.exists()) emptyList()
  else
    dir
      .listDirectoryEntries("*.csv")
      .map { it.nameWithoutExtension.toInt() to it }
      .sortedBy { it.first }

private fun readCsv(file: Path): List<CleanRow> =
  Files.newBufferedReader(file).use { reader ->
    CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader).map {
      it.toMap()
    }
  }

/**
 * The value an entity has now: the most common non-blank value in the latest term that has one.
 * Ties go to the value seen first. Blank when no term has a value.
 */
internal class LatestValue {
  private var term = Int.MIN_VALUE
  private val counts = LinkedHashMap<String, Int>()

  fun add(term: Int, value: String) {
    if (value.isEmpty() || term < this.term) return
    if (term > this.term) {
      this.term = term
      counts.clear()
    }
    counts.merge(value, 1, Int::plus)
  }

  fun value(): String = counts.maxByOrNull { it.value }?.key ?: ""
}

/** An entity table built across terms: each key's latest value of each column. */
private class EntityTable(private val spec: TableSpec) {
  private val values = HashMap<List<String>, Map<String, LatestValue>>()

  /** Records [row]'s key, and its values for [columns] (table column to cleaned column). */
  fun add(term: Int, key: List<String>, row: CleanRow, columns: Map<String, String>) {
    val latest = values.getOrPut(key) { spec.values.associateWith { LatestValue() } }
    for ((column, from) in columns) latest.getValue(column).add(term, row.getValue(from))
  }

  fun rows(): List<CleanRow> = values.map { (key, latest) ->
    spec.key.zip(key).toMap() + latest.mapValues { it.value.value() }
  }
}

private class Entities {
  val subjects = EntityTable(Tables.SUBJECTS)
  val instructors = EntityTable(Tables.INSTRUCTORS)

  fun add(term: Int, grades: List<CleanRow>, dir: List<CleanRow>) {
    for (row in grades) {
      subjects.add(
        term,
        listOf(row.getValue("subject_code")),
        row,
        mapOf(
          "abbreviation" to "subject_abbreviation",
          "short_description" to "subject_short_description",
        ),
      )
    }
    for (row in dir) {
      subjects.add(term, listOf(row.getValue("subject_code")), row, mapOf("name" to "subject_name"))
      // Every instructor teachings refers to is listed, even one no report names, so teachings
      // always joins to instructors.
      val id = row.getValue("instructor_id")
      if (id.isNotEmpty())
        instructors.add(term, listOf(id), row, mapOf("name" to "instructor_name"))
    }
  }
}

/** Where a section's DIR lines start: the source columns that tables add to the DIR's. */
private val SECTION_SOURCE = listOf("pdf_page", "raw_csv_line", "clean_csv_line")

/**
 * One row per section. Every DIR line of a section must agree on its values. Its source is its
 * first line's: the page and lines a citation points to.
 */
private fun sections(dir: List<CleanRow>, errors: MutableList<String>): List<CleanRow> =
  dir
    .withIndex()
    .groupBy { (_, row) -> Tables.SECTIONS.key.map(row::getValue) }
    .map { (key, lines) ->
      val rows = lines.map { it.value }
      val first = lines.first()
      val location = parseSource(first.value["source"])
      Tables.SECTIONS.key.zip(key).toMap() +
        mapOf(
          "pdf_page" to (location.pdfPage?.toString() ?: ""),
          "raw_csv_line" to (location.rawCsvLine?.toString() ?: ""),
          "clean_csv_line" to (first.index + 2).toString(),
        ) +
        (Tables.SECTIONS.values - SECTION_SOURCE).associateWith { column ->
          val values = rows.map { it.getValue(column) }.distinct()
          if (values.size > 1) {
            errors.add(
              "section ${key.joinToString(" ")} has more than one $column: $values " +
                "(${rows.first().getValue("source")})"
            )
          }
          values.first()
        }
    }

/** Whether a DIR line says anything about when or where its section meets. */
internal fun meets(row: Map<String, String>): Boolean =
  Tables.MEETINGS.key.drop(Tables.SECTIONS.key.size).any { row.getValue(it) !in setOf("", "false") }

private fun distinct(spec: TableSpec, rows: List<CleanRow>): List<CleanRow> =
  rows.map { row -> spec.columns.associateWith(row::getValue) }.distinct()

/** Parsed provenance from a cleaned row's `source` column, e.g. `1264-PDGR.csv:2 (page 1)`. */
internal data class SourceLocation(val rawCsvLine: Int?, val pdfPage: Int?)

private val RAW_LINE_PATTERN = Regex("""^[^:]+:(\d+)(?:\s|$)""")
private val PDF_PAGE_PATTERN = Regex("""\(page\s+(\d+)\)""")

internal fun parseSource(source: String?): SourceLocation {
  if (source.isNullOrBlank()) return SourceLocation(null, null)
  val rawLine = RAW_LINE_PATTERN.find(source)?.groupValues?.get(1)?.toIntOrNull()
  val pdfPage = PDF_PAGE_PATTERN.find(source)?.groupValues?.get(1)?.toIntOrNull()
  return SourceLocation(rawLine, pdfPage)
}

/** Grade rows of one term, numbering repeats of a key in report order. */
private fun grades(rows: List<CleanRow>): List<CleanRow> {
  val seen = HashMap<List<String>, Int>()
  return rows.mapIndexed { index, row ->
    val occurrence = seen.merge(Tables.GRADES.key.dropLast(1).map(row::getValue), 1, Int::plus)!!
    val location = parseSource(row["source"])
    val cleanCsvLine = (index + 2).toString()
    Tables.GRADES.columns.associateWith {
      when (it) {
        "occurrence" -> "$occurrence"
        "pdf_page" -> location.pdfPage?.toString() ?: ""
        "raw_csv_line" -> location.rawCsvLine?.toString() ?: ""
        "clean_csv_line" -> cleanCsvLine
        else -> row.getValue(it)
      }
    }
  }
}

private val DIGITS = Regex("""\d+""")

/** Numbers by value (then as text, so "01" and "1" still differ), and everything else as text. */
internal fun compareKeys(a: String, b: String): Int =
  if (DIGITS.matches(a) && DIGITS.matches(b)) {
    a.toBigInteger().compareTo(b.toBigInteger()).takeIf { it != 0 } ?: a.compareTo(b)
  } else {
    a.compareTo(b)
  }

/** Writes [rows] sorted by key, to `<table>.csv`, or `<table>/<term>.csv` for a [term]. */
private fun write(spec: TableSpec, term: Int?, rows: List<CleanRow>, output: Path): Path {
  val path =
    if (term == null) output.createDirectories().resolve("${spec.name}.csv")
    else output.resolve(spec.name).createDirectories().resolve("$term.csv")
  val sorted = rows.sortedWith { a, b ->
    spec.key
      .asSequence()
      .map { compareKeys(a.getValue(it), b.getValue(it)) }
      .firstOrNull { it != 0 } ?: 0
  }
  Files.newBufferedWriter(path).use { writer ->
    CSVFormat.DEFAULT.print(writer).use { printer ->
      printer.printRecord(spec.columns)
      for (row in sorted) printer.printRecord(spec.columns.map(row::getValue))
    }
  }
  return path
}
