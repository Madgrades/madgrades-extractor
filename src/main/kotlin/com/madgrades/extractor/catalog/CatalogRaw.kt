package com.madgrades.extractor.catalog

import com.madgrades.extractor.csv.CsvWriter
import java.nio.file.Files
import java.nio.file.Path
import org.apache.commons.csv.CSVFormat

/**
 * The raw layer of a catalog edition: `entries.csv`, one row per printed entry, and `toc.csv`, the
 * table of contents' subject lines. Nothing in them is interpreted, so the clean step can be rerun
 * from them alone.
 */
object CatalogRaw {
  private val FIELD_COLUMNS =
    linkedMapOf(
      Field.REQUISITES to "requisites",
      Field.DESIGNATION to "course_designation",
      Field.REPEATABLE to "repeatable_for_credit",
      Field.LAST_TAUGHT to "last_taught",
      Field.LEARNING_OUTCOMES to "learning_outcomes",
    )
  private val ENTRY_COLUMNS =
    listOf("page", "column", "last_page", "header", "credits", "description") + FIELD_COLUMNS.values

  fun write(raw: RawCatalog, dir: Path) {
    Files.createDirectories(dir)
    CsvWriter.write(
      listOf(ENTRY_COLUMNS) +
        raw.entries.map { e ->
          listOf(
            e.page.toString(),
            e.column.toString(),
            e.lastPage.toString(),
            e.header,
            e.credits,
            e.description,
          ) + FIELD_COLUMNS.keys.map { e.fields[it] ?: "" }
        },
      dir.resolve("entries.csv").toFile(),
    )
    CsvWriter.write(
      listOf(listOf("page", "text")) + raw.toc.map { listOf(it.page.toString(), it.text) },
      dir.resolve("toc.csv").toFile(),
    )
  }

  /** Reads an edition's raw layer back. A field's empty cell means the entry doesn't print it. */
  fun read(dir: Path): RawCatalog {
    val entries =
      records(dir.resolve("entries.csv")).map { r ->
        RawEntry(
          page = r.getValue("page").toInt(),
          column = r.getValue("column").toInt(),
          lastPage = r.getValue("last_page").toInt(),
          header = r.getValue("header"),
          credits = r.getValue("credits"),
          description = r.getValue("description"),
          fields =
            FIELD_COLUMNS.entries
              .filter { r.getValue(it.value).isNotEmpty() }
              .associate { it.key to r.getValue(it.value) },
        )
      }
    val toc =
      records(dir.resolve("toc.csv")).map {
        TocLine(it.getValue("page").toInt(), it.getValue("text"))
      }
    return RawCatalog(entries, toc, 0, 0, emptyList())
  }

  private fun records(path: Path): List<Map<String, String>> {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    return Files.newBufferedReader(path).use { reader -> format.parse(reader).map { it.toMap() } }
  }
}
