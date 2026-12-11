package com.madgrades.extractor.catalog

import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/**
 * `madgrades-extractor catalog`: reads Guide catalog courses PDFs into their raw layer, each entry
 * as printed. `clean` reads that layer into tables.
 */
@Command(
  name = "catalog",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads Guide catalog courses PDFs, each named for its edition like 2025-26.1.pdf, into " +
        "<edition>/entries.csv (each entry as printed, with its page and column) and " +
        "<edition>/toc.csv (the table of contents' subject lines)."
    ],
)
class CatalogCommand : Callable<Int> {
  @Parameters(paramLabel = "PDF", description = ["Courses PDFs named like 2025-26.1.pdf."])
  private lateinit var inputs: List<File>

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write each edition's folder to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  @Option(
    names = ["--dump-text"],
    description = ["Only print each PDF's lines in reading order, with page and column, and exit."],
  )
  private var dumpText = false

  override fun call(): Int {
    if (dumpText) {
      for (pdf in inputs) {
        for (line in CatalogText.read(pdf)) {
          val mark = if (line.heading) "#" else " "
          println("${line.source.page}:${line.source.column}$mark ${line.text}")
        }
      }
      return 0
    }
    val problems = mutableListOf<String>()
    for (pdf in inputs) {
      val name = pdf.name.removeSuffix(".pdf")
      requireNotNull(CatalogIssue.fromName(name)) {
        "$pdf: not named for an edition, like 2025-26.1.pdf"
      }
      val raw = CourseEntryReader.readRaw(CatalogText.read(pdf))
      problems += raw.problems.map { "$name: $it" }
      CatalogRaw.write(raw, output.toPath().resolve(name))
      println(
        "$name: ${raw.entries.size} entries; ${raw.unassignedLines} of ${raw.totalLines} lines " +
          "belong to no entry"
      )
    }
    if (problems.isEmpty()) return 0
    System.err.println("${problems.size} problems:")
    problems.forEach { System.err.println("  $it") }
    return 1
  }
}
