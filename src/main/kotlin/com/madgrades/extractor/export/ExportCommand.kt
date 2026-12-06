package com.madgrades.extractor.export

import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/** `madgrades-extractor export`: packages normalized tables for download. */
@Command(
  name = "export",
  mixinStandardHelpOptions = true,
  description =
    [
      "Packages the output of normalize for download: one CSV per table across all terms, " +
        "$DATABASE with typed columns and indexes, and $DATA_PACKAGE describing every column."
    ],
)
class ExportCommand : Callable<Int> {
  @Parameters(paramLabel = "TABLES_DIR", description = ["Directory normalize wrote to."])
  private lateinit var input: File

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write the export to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  override fun call(): Int {
    val written = export(input.toPath(), output.toPath())
    println("Wrote ${written.size} files to $output")
    return 0
  }
}
