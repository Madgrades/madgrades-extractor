package com.madgrades.extractor.programs

import com.madgrades.extractor.csv.CsvWriter
import java.nio.file.Files
import java.nio.file.Path
import org.apache.commons.csv.CSVFormat

/**
 * The raw layer of an undergraduate Guide edition: `toc.csv`, `headings.csv`, `prose.csv`,
 * `table_lines.csv` and `marks.csv`, each line as printed with its page and column. The clean step
 * reads programs from them alone.
 */
object ProgramRaw {
  fun write(raw: RawPrograms, dir: Path) {
    Files.createDirectories(dir)
    CsvWriter.write(
      listOf(listOf("page", "indent", "text")) +
        raw.toc.map { listOf(it.page.toString(), it.indent.toString(), it.text) },
      dir.resolve("toc.csv").toFile(),
    )
    CsvWriter.write(
      listOf(listOf("line", "page", "column", "size", "text")) +
        raw.headings.map {
          listOf(
            it.line.toString(),
            it.page.toString(),
            it.column.toString(),
            it.size.toString(),
            it.text,
          )
        },
      dir.resolve("headings.csv").toFile(),
    )
    CsvWriter.write(
      listOf(listOf("line", "page", "column", "start", "name", "text")) +
        raw.prose.map {
          listOf(
            it.line.toString(),
            it.page.toString(),
            it.column.toString(),
            it.start.toString(),
            it.name,
            it.text,
          )
        },
      dir.resolve("prose.csv").toFile(),
    )
    CsvWriter.write(
      listOf(
        listOf(
          "line",
          "table",
          "row",
          "page",
          "column",
          "indent",
          "bold",
          "start",
          "code",
          "title",
          "credits",
        )
      ) +
        raw.tables.map {
          listOf(
            it.line.toString(),
            it.table.toString(),
            it.row.toString(),
            it.page.toString(),
            it.column.toString(),
            it.indent.toString(),
            it.bold.toString(),
            it.start.toString(),
            it.code,
            it.title,
            it.credits,
          )
        },
      dir.resolve("table_lines.csv").toFile(),
    )
    CsvWriter.write(
      listOf(listOf("line", "page", "column", "start", "text", "of")) +
        raw.marks.map {
          listOf(
            it.line.toString(),
            it.page.toString(),
            it.column.toString(),
            it.start.toString(),
            it.text,
            it.of.toString(),
          )
        },
      dir.resolve("marks.csv").toFile(),
    )
  }

  fun read(dir: Path): RawPrograms =
    RawPrograms(
      records(dir.resolve("toc.csv")).map {
        ProgramTocLine(
          it.getValue("page").toInt(),
          it.getValue("indent").toInt(),
          it.getValue("text"),
        )
      },
      records(dir.resolve("headings.csv")).map {
        HeadingLine(
          it.getValue("line").toInt(),
          it.getValue("page").toInt(),
          it.getValue("column").toInt(),
          it.getValue("size").toInt(),
          it.getValue("text"),
        )
      },
      records(dir.resolve("prose.csv")).map {
        ProseLine(
          it.getValue("line").toInt(),
          it.getValue("page").toInt(),
          it.getValue("column").toInt(),
          it.getValue("start").toBoolean(),
          it.getValue("text"),
          it.getValue("name"),
        )
      },
      records(dir.resolve("table_lines.csv")).map {
        TableLine(
          it.getValue("line").toInt(),
          it.getValue("table").toInt(),
          it.getValue("row").toInt(),
          it.getValue("page").toInt(),
          it.getValue("column").toInt(),
          it.getValue("indent").toInt(),
          it.getValue("bold").toBoolean(),
          it.getValue("start").toBoolean(),
          it.getValue("code"),
          it.getValue("title"),
          it.getValue("credits"),
        )
      },
      records(dir.resolve("marks.csv")).map {
        MarkLine(
          it.getValue("line").toInt(),
          it.getValue("page").toInt(),
          it.getValue("column").toInt(),
          it.getValue("start").toBoolean(),
          it.getValue("text"),
          it.getValue("of").toInt(),
        )
      },
    )

  private fun records(path: Path): List<Map<String, String>> {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    return Files.newBufferedReader(path).use { reader -> format.parse(reader).map { it.toMap() } }
  }
}
