package com.madgrades.extractor.normalize

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import org.apache.commons.csv.CSVFormat

/**
 * The relational tables of the Guide catalog, its programs, the CDR major codes and DAPIR's top-100
 * lists, from their clean layers (`guide-catalog/<edition>/`, `guide-programs/<edition>/`,
 * `cdr-major-codes/<edition>.csv` and `dapir-top-100/<edition>.csv`): one file per edition and
 * table, each row starting with the archive's `edition_id` and the `period_id` it describes
 * (docs/DATA-HISTORY.md in madgrades.com), so the tables join on those and the shared columns.
 */
object SourceTables {
  private const val CATALOG = "guide-catalog"
  private const val DAPIR = "dapir-top-100"
  private const val PROGRAMS = "guide-programs"
  private const val CDR = "cdr-major-codes"
  private val EDITION = Regex("""^(\d{4}-\d{2})\.(\d+)$""")

  /** A table copied from a clean file: its name, the clean file, and the columns it keeps. */
  private data class Copy(val table: String, val file: String, val columns: List<String>)

  private val CATALOG_TABLES =
    listOf(
      Copy(
        "catalog_course",
        "courses.csv",
        listOf(
          "code",
          "title",
          "credits_min",
          "credits_max",
          "description",
          "requisites",
          "requisite_status",
          "repeatable",
          "last_taught_term",
          "page",
          "column",
          "learning_outcomes",
        ),
      ),
      Copy("catalog_listing", "listings.csv", listOf("code", "subject", "number")),
      Copy(
        "catalog_designation",
        "designations.csv",
        listOf("code", "category", "value", "designation_code", "section_specific"),
      ),
      Copy(
        "catalog_requisite",
        "requisites.csv",
        listOf("code", "text", "status", "tree", "exclusions"),
      ),
      Copy(
        "catalog_requisite_edge",
        "requisite_edges.csv",
        listOf("code", "required_code", "kind"),
      ),
    )

  private val PROGRAM_TABLES =
    listOf(
      Copy(
        "program",
        "programs.csv",
        listOf(
          "program",
          "name",
          "kind",
          "degree",
          "qualifier",
          "parent",
          "option",
          "school",
          "page",
          "found",
        ),
      ),
      Copy(
        "program_requirement_group",
        "requirement_groups.csv",
        listOf(
          "program",
          "group",
          "section",
          "label",
          "rule",
          "rule_count",
          "credits_min",
          "credits_max",
          "page",
          "column",
        ),
      ),
      Copy(
        "program_requirement_item",
        "requirement_items.csv",
        listOf(
          "program",
          "group",
          "item",
          "alternative",
          "courses",
          "title",
          "credits_min",
          "credits_max",
          "page",
          "column",
        ),
      ),
      Copy(
        "program_requirement_range",
        "requirement_ranges.csv",
        listOf("program", "group", "subject", "from", "to"),
      ),
    )

  private val RANK_COLUMNS =
    listOf("scope", "rank", "subject_code", "subject", "course_number", "title", "enrollment")

  /** Writes the tables for whichever of the sources [input] has. Returns the files written. */
  fun write(input: Path, output: Path): List<Path> {
    val written = mutableListOf<Path>()
    // The programs come from the same Guide editions as the courses, in their undergrad.pdf.
    for ((source, tables) in listOf(CATALOG to CATALOG_TABLES, PROGRAMS to PROGRAM_TABLES)) {
      val folder = input.resolve(source)
      if (!folder.isDirectory()) continue
      for (dir in folder.listDirectoryEntries().filter { it.isDirectory() }.sortedBy { it.name }) {
        val (year, n) = edition(dir.name)
        for (copy in tables) {
          val rows =
            read(dir.resolve(copy.file)).map { row ->
              listOf("guide-catalog:ay:$year:$n", "ay:$year") +
                copy.columns.map { row.getValue(it) }
            }
          written.add(writeTable(output, copy.table, dir.name, copy.columns, rows))
        }
      }
    }
    val dapir = input.resolve(DAPIR)
    if (dapir.isDirectory()) {
      for (file in dapir.listDirectoryEntries("*.csv").sortedBy { it.name }) {
        val name = file.name.removeSuffix(".csv")
        val (year, n) = edition(name)
        val rows =
          read(file).map { row ->
            val term = row.getValue("term_code")
            val period = if (term.isEmpty()) "ay:$year" else "term:$term"
            listOf("dapir-top-100:ay:$year:$n", period) + RANK_COLUMNS.map { row.getValue(it) }
          }
        written.add(writeTable(output, "dapir_rank", name, RANK_COLUMNS, rows))
      }
    }
    val cdr = input.resolve(CDR)
    if (cdr.isDirectory()) {
      for (file in cdr.listDirectoryEntries("*.csv").sortedBy { it.name }) {
        val name = file.name.removeSuffix(".csv")
        val (year, n) = edition(name)
        val rows =
          read(file).map { row ->
            listOf("cdr-major-codes:ay:$year:$n", "ay:$year") + CDR_COLUMNS.map { row.getValue(it) }
          }
        written.add(writeTable(output, "cdr_major", name, CDR_COLUMNS, rows))
      }
    }
    return written
  }

  private val CDR_COLUMNS =
    listOf(
      "unit",
      "cip_code",
      "major_code",
      "major_name",
      "abbreviation",
      "level",
      "degree",
      "page",
    )

  private fun edition(name: String): Pair<String, String> {
    val match = requireNotNull(EDITION.matchEntire(name)) { "$name: not an edition like 2025-26.1" }
    return match.groupValues[1] to match.groupValues[2]
  }

  private fun read(file: Path): List<Map<String, String>> {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    return Files.newBufferedReader(file).use { reader -> format.parse(reader).map { it.toMap() } }
  }

  private fun writeTable(
    output: Path,
    table: String,
    edition: String,
    columns: List<String>,
    rows: List<List<String>>,
  ): Path {
    val path = output.resolve(table).createDirectories().resolve("$edition.csv")
    Files.newBufferedWriter(path).use { writer ->
      CSVFormat.DEFAULT.print(writer).use { printer ->
        printer.printRecord(listOf("edition_id", "period_id") + columns)
        rows.forEach { printer.printRecord(it) }
      }
    }
    return path
  }
}
