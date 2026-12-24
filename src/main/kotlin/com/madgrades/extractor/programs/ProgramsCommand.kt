package com.madgrades.extractor.programs

import com.madgrades.extractor.catalog.CatalogIssue
import com.madgrades.extractor.catalog.CatalogText
import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/**
 * `madgrades-extractor programs`: reads undergraduate Guide PDFs into their raw layer, the table of
 * contents, headings and requirement tables as printed. `clean` reads that layer into programs.
 */
@Command(
  name = "programs",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads undergraduate Guide PDFs, each named for its edition like 2025-26.1.pdf, into " +
        "<edition>/toc.csv, <edition>/headings.csv, <edition>/prose.csv (the text of sections with a " +
        "table) and <edition>/table_lines.csv (every line of " +
        "every Code Title Credits table, its words put under the header they start below)."
    ],
)
class ProgramsCommand : Callable<Int> {
  @Parameters(paramLabel = "PDF", description = ["Undergraduate PDFs named like 2025-26.1.pdf."])
  private lateinit var inputs: List<File>

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write each edition's folder to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  override fun call(): Int {
    for (pdf in inputs) {
      val name = pdf.name.removeSuffix(".pdf")
      requireNotNull(CatalogIssue.fromName(name)) {
        "$pdf: not named for an edition, like 2025-26.1.pdf"
      }
      val raw = ProgramText.read(CatalogText.read(pdf))
      ProgramRaw.write(raw, output.toPath().resolve(name))
      println(
        "$name: ${raw.toc.size} contents lines, ${raw.headings.size} headings, " +
          "${raw.tables.maxOfOrNull { it.table } ?: 0} tables of ${raw.tables.size} lines"
      )
    }
    return 0
  }
}
