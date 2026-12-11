package com.madgrades.extractor.catalog

import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/** `madgrades-extractor catalog`: reads Guide catalog courses PDFs into per-edition tables. */
@Command(
  name = "catalog",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads Guide catalog courses PDFs (named like 2025-2026-fall-courses.pdf, or courses.pdf in " +
        "a folder named like 2025-26-fall) into courses, requisites and designations per edition."
    ],
)
class CatalogCommand : Callable<Int> {
  @Parameters(paramLabel = "PDF", description = ["Courses PDFs, or folders holding courses.pdf."])
  private lateinit var inputs: List<File>

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write courses/, requisites/, designations/ and coverage.md to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  @Option(
    names = ["--tables"],
    description =
      [
        "A normalize output directory (subjects.csv, offerings/). When given, the coverage report " +
          "lists catalog subjects Madgrades has no sections for and requisite courses neither in " +
          "their edition nor ever offered."
      ],
  )
  private var tables: File? = null

  @Option(
    names = ["--dump-text"],
    description = ["Only print each PDF's lines in reading order, with page and column, and exit."],
  )
  private var dumpText = false

  override fun call(): Int {
    val pdfs = inputs.map { input ->
      val pdf = if (input.isDirectory) File(input, "courses.pdf") else input
      val issue =
        CatalogIssue.fromFileName(pdf.name) ?: CatalogIssue.fromFolderName(pdf.parentFile?.name)
      requireNotNull(issue) { "can't tell the edition of $pdf from its name" }
      issue to pdf
    }
    if (dumpText) {
      for ((_, pdf) in pdfs) {
        for (line in CatalogText.read(pdf)) {
          val mark = if (line.heading) "#" else " "
          println("${line.source.page}:${line.source.column}$mark ${line.text}")
        }
      }
      return 0
    }
    val known = tables?.let { KnownCoursesReader.read(it.toPath()) }
    val result = CatalogRun.run(pdfs.sortedBy { it.first }, known, output.toPath())
    println(result.summary)
    if (result.problems.isEmpty()) return 0
    System.err.println("${result.problems.size} problems:")
    result.problems.forEach { System.err.println("  $it") }
    return 1
  }
}
