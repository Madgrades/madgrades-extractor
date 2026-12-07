package com.madgrades.extractor.normalize

import java.io.File
import java.util.concurrent.Callable
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/** `madgrades-extractor normalize`: turns a cleaned dataset into relational tables. */
@Command(
  name = "normalize",
  mixinStandardHelpOptions = true,
  description =
    [
      "Turns the output of clean into relational tables, one row per key: subjects, instructors, " +
        "and per term offerings, sections, meetings, teachings and grades."
    ],
)
class NormalizeCommand : Callable<Int> {
  @Parameters(
    paramLabel = "CLEAN_DIR",
    description = ["Directory clean wrote grades/ and dir/ to."],
  )
  private lateinit var input: File

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write the tables to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  override fun call(): Int {
    val result = normalize(input.toPath(), output.toPath())
    println("Wrote ${result.written.size} files to $output")
    if (result.errors.isEmpty()) return 0
    System.err.println("${result.errors.size} problems:")
    result.errors.forEach { System.err.println("  $it") }
    return 1
  }
}
