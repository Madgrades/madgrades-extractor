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
  for ((term, file) in gradeFiles) {
    val rows = readCsv(file)
    entities.addGrades(term, rows)
    written.add(write(Tables.GRADES, term, grades(rows), output))
  }
  for ((term, file) in dirFiles) {
    val rows = readCsv(file)
    entities.addDir(term, rows)
    written.add(write(Tables.SECTIONS, term, sections(rows, errors), output))
    written.add(write(Tables.MEETINGS, term, distinct(Tables.MEETINGS, rows.filter(::meets)), output))
    written.add(
      write(
        Tables.TEACHINGS,
        term,
        distinct(Tables.TEACHINGS, rows.filter { it.getValue("instructor_id").isNotEmpty() }),
        output,
      )
    )
  }
  written.add(write(Tables.SUBJECTS, null, entities.subjects.rows(), output))
  written.add(write(Tables.COURSES, null, entities.courses.rows(), output))
  written.add(write(Tables.INSTRUCTORS, null, entities.instructors.rows(), output))
  return Result(written, errors)
}

/** The CSVs in [dir], by term. */
private fun termFiles(dir: Path): List<Pair<Int, Path>> =
  if (!dir.exists()) emptyList()
  else dir.listDirectoryEntries("*.csv").map { it.nameWithoutExtension.toInt() to it }.sortedBy { it.first }

private fun readCsv(file: Path): List<CleanRow> =
  Files.newBufferedReader(file).use { reader ->
    CSVFormat.DEFAULT.builder()
      .setHeader()
      .setSkipHeaderRecord(true)
      .build()
      .parse(reader)
      .map { it.toMap() }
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

  fun rows(): List<CleanRow> =
    values.map { (key, latest) ->
      spec.key.zip(key).toMap() + latest.mapValues { it.value.value() }
    }
}

private class Entities {
  val subjects = EntityTable(Tables.SUBJECTS)
  val courses = EntityTable(Tables.COURSES)
  val instructors = EntityTable(Tables.INSTRUCTORS)

  fun addGrades(term: Int, rows: List<CleanRow>) {
    for (row in rows) {
      subjects.add(
        term,
        listOf(row.getValue("subject_code")),
        row,
        mapOf(
          "abbreviation" to "subject_abbreviation",
          "short_description" to "subject_short_description",
        ),
      )
      courses.add(term, courseKey(row), row, mapOf("name" to "course_name"))
    }
  }

  fun addDir(term: Int, rows: List<CleanRow>) {
    for (row in rows) {
      subjects.add(term, listOf(row.getValue("subject_code")), row, mapOf("name" to "subject_name"))
      courses.add(term, courseKey(row), row, emptyMap())
      val id = row.getValue("instructor_id")
      if (id.isNotEmpty()) instructors.add(term, listOf(id), row, mapOf("name" to "instructor_name"))
    }
  }

  private fun courseKey(row: CleanRow) = listOf(row.getValue("subject_code"), row.getValue("course_number"))
}

/** One row per section. Every DIR line of a section must agree on its values. */
private fun sections(dir: List<CleanRow>, errors: MutableList<String>): List<CleanRow> =
  dir
    .groupBy { row -> Tables.SECTIONS.key.map(row::getValue) }
    .map { (key, rows) ->
      Tables.SECTIONS.key.zip(key).toMap() +
        Tables.SECTIONS.values.associateWith { column ->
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
private fun meets(row: CleanRow): Boolean =
  Tables.MEETINGS.key.drop(Tables.SECTIONS.key.size).any { row.getValue(it) !in setOf("", "false") }

private fun distinct(spec: TableSpec, rows: List<CleanRow>): List<CleanRow> =
  rows.map { row -> spec.columns.associateWith(row::getValue) }.distinct()

/** Grade rows of one term, numbering repeats of a key in report order. */
private fun grades(rows: List<CleanRow>): List<CleanRow> {
  val seen = HashMap<List<String>, Int>()
  return rows.map { row ->
    val occurrence = seen.merge(Tables.GRADES.key.dropLast(1).map(row::getValue), 1, Int::plus)!!
    Tables.GRADES.columns.associateWith {
      if (it == "occurrence") "$occurrence" else row.getValue(it)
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
  val sorted =
    rows.sortedWith { a, b ->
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
