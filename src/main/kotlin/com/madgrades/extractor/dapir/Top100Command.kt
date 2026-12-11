package com.madgrades.extractor.dapir

import com.madgrades.extractor.csv.CsvWriter
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.listDirectoryEntries
import org.apache.commons.csv.CSVFormat
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/**
 * `madgrades-extractor dapir-top100`: copies DAPIR's yearly "100 Largest Courses" workbooks into
 * their raw layer, every non-empty row of every sheet as printed. `clean` reads that layer.
 */
@Command(
  name = "dapir-top100",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads DAPIR's 100 Largest Courses workbooks, each named for its edition like " +
        "2025-26.1.xlsx, into <edition>.csv: each sheet's rows as printed, by sheet, row number " +
        "and column letter."
    ],
)
class Top100Command : Callable<Int> {
  @Parameters(paramLabel = "XLSX", description = ["Workbooks named like 2025-26.1.xlsx."])
  private lateinit var inputs: List<File>

  @Option(names = ["-o", "--output-dir"], description = ["Directory to write <edition>.csv to."])
  private var output = File("out")

  override fun call(): Int {
    output.mkdirs()
    for (workbook in inputs) {
      val name = workbook.name.removeSuffix(".xlsx")
      requireNotNull(Top100Raw.academicYear(name)) {
        "$workbook: not named for an edition, like 2025-26.1.xlsx"
      }
      val sheets = Xlsx.read(workbook)
      Top100Raw.write(sheets, File(output, "$name.csv"))
      println("$name: ${sheets.sumOf { s -> s.rows.count { it.isNotEmpty() } }} rows")
    }
    return 0
  }
}

/** The raw layer of a DAPIR workbook, and the clean step that reads it into ranked rows. */
object Top100Raw {
  private val NAME = Regex("""^(\d{4})-(\d{2})\.(\d+)$""")

  /** `2025-26` from an edition name such as `2025-26.1`, or null. */
  fun academicYear(name: String): String? =
    NAME.matchEntire(name)
      ?.takeIf { (it.groupValues[1].toInt() + 1) % 100 == it.groupValues[2].toInt() }
      ?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }

  private fun letters(column: Int): String {
    var n = column + 1
    val out = StringBuilder()
    while (n > 0) {
      out.insert(0, 'A' + (n - 1) % 26)
      n = (n - 1) / 26
    }
    return out.toString()
  }

  /** Writes every non-empty row: its sheet, its row number, then a cell per column letter. */
  fun write(sheets: List<Sheet>, file: File) {
    val width = sheets.flatMap { it.rows }.maxOfOrNull { it.size } ?: 0
    CsvWriter.write(
      listOf(listOf("sheet", "row") + (0 until width).map { letters(it) }) +
        sheets.flatMap { sheet ->
          sheet.rows
            .withIndex()
            .filter { it.value.isNotEmpty() }
            .map { (i, row) ->
              listOf(sheet.name, (i + 1).toString()) + row + List(width - row.size) { null }
            }
        },
      file,
    )
  }

  /** Reads a raw file back into its sheets, an empty cell as a missing one. */
  fun read(path: Path): List<Sheet> {
    val records =
      Files.newBufferedReader(path).use {
        CSVFormat.DEFAULT.parse(it).records.map { r -> r.toList() }
      }
    val bySheet = linkedMapOf<String, MutableMap<Int, List<String?>>>()
    for (record in records.drop(1)) {
      val cells = record.drop(2).map { it.ifEmpty { null } }
      bySheet.getOrPut(record[0]) { sortedMapOf() }[record[1].toInt()] = cells.dropLastWhile {
        it == null
      }
    }
    return bySheet.map { (name, rows) ->
      Sheet(name, (1..(rows.keys.maxOrNull() ?: 0)).map { rows[it] ?: emptyList() })
    }
  }

  private val COLUMNS =
    listOf(
      "academic_year",
      "scope",
      "term_code",
      "rank",
      "subject_code",
      "subject",
      "course_number",
      "title",
      "enrollment",
    )

  /**
   * The clean step for DAPIR: reads each `<edition>.csv` in [raw] (such as `raw/dapir-top-100`)
   * into [output]/`<edition>.csv`. Returns the problems found.
   */
  fun clean(raw: Path, output: Path): List<String> {
    Files.createDirectories(output)
    val problems = mutableListOf<String>()
    val files = raw.listDirectoryEntries("*.csv").sorted()
    for (file in files) {
      val name = file.fileName.toString().removeSuffix(".csv")
      val year =
        requireNotNull(academicYear(name)) { "$file: not named for an edition, like 2025-26.1" }
      val top = Top100Reader.read(year, read(file))
      problems += top.problems.map { "$name: $it" }
      CsvWriter.write(
        listOf(COLUMNS) +
          top.rows.map {
            listOf(
              it.academicYear,
              it.scope.label,
              it.termCode?.toString(),
              it.rank.toString(),
              it.subjectCode,
              it.subject,
              it.number,
              it.title,
              it.enrollment.toString(),
            )
          },
        output.resolve("$name.csv").toFile(),
      )
    }
    return problems
  }
}
