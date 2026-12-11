package com.madgrades.extractor.dapir

import com.madgrades.extractor.csv.CsvWriter
import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/** `madgrades-extractor dapir-top100`: reads DAPIR's yearly "100 Largest Courses" workbooks. */
@Command(
  name = "dapir-top100",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads DAPIR's 100 Largest Courses workbooks (.xlsx in a folder named like 2025-26, or named " +
        "like 2025-26_100_Largest_Courses.xlsx) into one top100.csv per academic year."
    ],
)
class Top100Command : Callable<Int> {
  @Parameters(
    paramLabel = "INPUT",
    description =
      ["Workbooks, or folders searched for them (such as the archive's dapir/top-100)."],
  )
  private lateinit var inputs: List<File>

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write <year>/top100.csv to."],
  )
  private var output = File("out")

  override fun call(): Int {
    val workbooks = inputs.flatMap { input ->
      if (input.isDirectory) input.walkTopDown().filter { it.name.endsWith(".xlsx") }.toList()
      else listOf(input)
    }
    val problems = mutableListOf<String>()
    for (workbook in workbooks.sortedBy { it.path }) {
      val year = academicYear(workbook)
      if (year == null) {
        problems += "$workbook: can't tell the academic year from its name or folder"
        continue
      }
      val top = Top100Reader.read(year, Xlsx.read(workbook))
      problems += top.problems
      val dir = File(output, year).apply { mkdirs() }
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
        File(dir, "top100.csv"),
      )
      println("$year: ${top.rows.size} rows")
    }
    if (problems.isEmpty()) return 0
    System.err.println("${problems.size} problems:")
    problems.forEach { System.err.println("  $it") }
    return 1
  }

  companion object {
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

    private val YEAR = Regex("""^(\d{4})[-_](\d{2})(?:\D|$)""")

    /** `2025-26` from a folder named so, or a file name starting so (`2020_21_100_...`). */
    fun academicYear(file: File): String? =
      listOfNotNull(file.parentFile?.name, file.name).firstNotNullOfOrNull { name ->
        YEAR.find(name)
          ?.takeIf { it.groupValues[2].toInt() == (it.groupValues[1].toInt() + 1) % 100 }
          ?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }
      }
  }
}
