package com.madgrades.extractor

import com.madgrades.extractor.catalog.CatalogCommand
import com.madgrades.extractor.cdr.MajorCodesCommand
import com.madgrades.extractor.clean.CleanCommand
import com.madgrades.extractor.dapir.Top100Command
import com.madgrades.extractor.export.ExportCommand
import com.madgrades.extractor.extract.ExtractCommand
import com.madgrades.extractor.normalize.NormalizeCommand
import com.madgrades.extractor.programs.ProgramsCommand
import java.util.concurrent.Callable
import kotlin.system.exitProcess
import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Unmatched

/**
 * Command-line entry point. Running it with PDFs and no subcommand runs `extract`, as it always
 * has.
 */
@Command(
  name = "madgrades-extractor",
  mixinStandardHelpOptions = true,
  description = ["Extracts tabular data from UW-Madison report PDFs."],
  version = ["1.0.0"],
  subcommands =
    [
      ExtractCommand::class,
      CleanCommand::class,
      NormalizeCommand::class,
      ExportCommand::class,
      CatalogCommand::class,
      Top100Command::class,
      ProgramsCommand::class,
      MajorCodesCommand::class,
    ],
)
class MadgradesExtractor : Callable<Int> {

  @Unmatched private var extractArgs: MutableList<String> = mutableListOf()

  override fun call(): Int = CommandLine(ExtractCommand()).execute(*extractArgs.toTypedArray())

  companion object {
    @JvmStatic
    fun main(args: Array<String>) {
      exitProcess(CommandLine(MadgradesExtractor()).execute(*args))
    }
  }
}
