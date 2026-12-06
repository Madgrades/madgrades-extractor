package com.madgrades.extractor

import com.madgrades.extractor.normalize.BuiltInCorrections
import com.madgrades.extractor.normalize.NormalizeCommand

import com.madgrades.extractor.extraction.ExtractedPdf
import com.madgrades.extractor.extraction.PdfExtractor
import com.madgrades.extractor.output.AbnormalRowLogger
import com.madgrades.extractor.output.CsvWriter
import com.madgrades.extractor.report.Report
import com.madgrades.extractor.tabularization.TabularOutcome
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.system.exitProcess
import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Model.CommandSpec
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters
import picocli.CommandLine.Spec

/**
 * Command-line entry point for Madgrades Extractor.
 *
 * <p>Discovers PDF files from the provided input paths, extracts report data, tabularizes the
 * results, and writes output files.
 */
@Command(
  name = "madgrades-extractor",
  mixinStandardHelpOptions = true,
  description = ["Extracts tabular data from UW-Madison report PDFs."],
  version = ["1.0.0"],
  subcommands = [NormalizeCommand::class],
)
class MadgradesExtractor : Runnable {

  @Spec private lateinit var spec: CommandSpec

  @Option(names = ["-v", "--verbose"], description = ["Print abnormal-row warnings."])
  private var verbose = false

  @Option(names = ["-t", "--threads"], description = ["Number of extraction threads."])
  private var threadCount = Runtime.getRuntime().availableProcessors()

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory where output files will be written."],
    defaultValue = ".",
  )
  private lateinit var outputDirectory: File

  @Option(names = ["-e", "--excluded"], description = ["Also write excluded rows output files."])
  private var writeExcludedFiles = false

  // Optional to the parser so the normalize subcommand can run without it; extracting with no
  // INPUT still fails with "No PDF files were provided."
  @Parameters(
    arity = "0..*",
    paramLabel = "INPUT",
    description = ["PDF files and/or directories to process."],
  )
  private var inputs: Array<File> = emptyArray()

  /**
   * Executes the extraction process using the configured command-line options.
   *
   * <p>Validates user input, discovers PDF files, processes each report, and writes the resulting
   * output files.
   */
  override fun run() {
    AbnormalRowLogger.setEnabled(verbose)

    if (threadCount < 1) {
      throw CommandLine.ParameterException(spec.commandLine(), "Thread count must be at least 1")
    }

    if (outputDirectory.exists() && !outputDirectory.isDirectory()) {
      throw CommandLine.ParameterException(
        spec.commandLine(),
        outputDirectory.toString() + " is not a directory",
      )
    }

    try {
      Files.createDirectories(outputDirectory.toPath())
    } catch (e: IOException) {
      throw RuntimeException("Could not create output directory: " + outputDirectory, e)
    }

    val pdfFiles = discoverPdfFiles()

    if (pdfFiles.isEmpty()) {
      throw CommandLine.ParameterException(spec.commandLine(), "No PDF files were provided.")
    }

    val threadPool = Executors.newFixedThreadPool(threadCount)
    try {
      for (pdfFile in pdfFiles) {
        try {
          println("Extracting " + pdfFile.getAbsolutePath())
          processPdf(pdfFile, threadPool)
        } catch (e: RuntimeException) {
          System.err.println("Failed to process PDF: " + pdfFile)
          e.printStackTrace(System.err)
        }
      }
    } finally {
      threadPool.shutdown()
    }
  }

  /**
   * Processes a single PDF report.
   *
   * <p>Reads the PDF, extracts its contents, tabularizes the extracted data, and writes the
   * resulting files.
   *
   * @param pdfFile the PDF file to process
   * @param threadPool the executor service used for page extraction
   * @throws RuntimeException if the PDF cannot be read or output files cannot be written
   */
  private fun processPdf(pdfFile: File, threadPool: ExecutorService) {
    val report = readReport(pdfFile)
    val tabularOutcome = tabularize(pdfFile, report, threadPool)

    val includedFile = File(outputDirectory, report.resultsFileName)
    try {
      val includedRows = tabularOutcome.includedRows
      includedRows.add(0, report.headers.toMutableList())
      CsvWriter.write(includedRows, includedFile)
    } catch (e: IOException) {
      throw RuntimeException("Failed to write results file: " + includedFile, e)
    }

    if (writeExcludedFiles) {
      val excludedFile = File(outputDirectory, report.excludedFileName)
      try {
        val excludedRows = tabularOutcome.excludedRows
        excludedRows.add(0, report.headers.toMutableList())
        CsvWriter.write(excludedRows, excludedFile)
      } catch (e: IOException) {
        throw RuntimeException("Failed to write excluded rows file: " + excludedFile, e)
      }
    }
  }

  companion object {
    /**
     * Identifies the report type and term of a PDF.
     *
     * @param pdfFile the PDF file to read
     * @return the report described by the PDF's first page
     * @throws RuntimeException if the PDF cannot be read
     */
    @JvmStatic
    internal fun readReport(pdfFile: File): Report {
      try {
        return Report.fromPdf(pdfFile)
      } catch (e: IOException) {
        throw RuntimeException("Failed to read PDF file: " + pdfFile, e)
      }
    }

    /**
     * Extracts a PDF's pages and tabularizes them with the report's format. The golden tests call
     * this directly, so they exercise the same path as the command line.
     *
     * @param pdfFile the PDF file to extract
     * @param report the report read from the same PDF
     * @param threadPool the executor service used for page extraction
     * @return the included and excluded rows, without headers
     * @throws RuntimeException if the PDF cannot be read or extraction is interrupted
     */
    @JvmStatic
    internal fun tabularize(
      pdfFile: File,
      report: Report,
      threadPool: ExecutorService,
    ): TabularOutcome {
      val extractedPdf: ExtractedPdf
      try {
        val pdfBytes = Files.readAllBytes(pdfFile.toPath())
        extractedPdf = PdfExtractor.extract(pdfBytes, report.pdfFormat.columns, threadPool)
      } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw RuntimeException("PDF extraction was interrupted: " + pdfFile, e)
      } catch (e: IOException) {
        throw RuntimeException("Failed to extract PDF: " + pdfFile, e)
      }
      val outcome = report.pdfFormat.tabularize(extractedPdf, report.termCode)
    // Personal requests apply to raw output too, so they're honored however the tool is run.
    for (rows in listOf(outcome.includedRows, outcome.excludedRows)) {
      BuiltInCorrections.applyToRaw(report.category, report.termCode, report.headers, rows)
    }
    return outcome
    }

    /**
     * Launches the command-line application.
     *
     * @param args command-line arguments
     */
    @JvmStatic
    fun main(args: Array<String>) {
      val exitCode = CommandLine(MadgradesExtractor()).execute(*args)
      exitProcess(exitCode)
    }
  }

  /**
   * Discovers PDF files from the configured input paths.
   *
   * <p>Individual PDF files are included directly. Directories are searched recursively and all PDF
   * files found within them are included.
   *
   * @return the discovered PDF files
   * @throws CommandLine.ParameterException if an input path does not exist or a file input is not a
   *     PDF
   * @throws RuntimeException if a directory cannot be scanned
   */
  private fun discoverPdfFiles(): List<File> {
    val pdfFiles: MutableList<File> = ArrayList()

    for (input in inputs) {
      if (!input.exists()) {
        throw CommandLine.ParameterException(spec.commandLine(), "Input does not exist: " + input)
      }

      if (input.isFile()) {
        if (!input.getName().lowercase(Locale.getDefault()).endsWith(".pdf")) {
          throw CommandLine.ParameterException(
            spec.commandLine(),
            "Input file is not a PDF: " + input,
          )
        }

        pdfFiles.add(input)
      } else if (input.isDirectory()) {
        try {
          Files.walk(input.toPath()).use { paths ->
            paths
              .filter { Files.isRegularFile(it) }
              .map(Path::toFile)
              .filter { file -> file.getName().lowercase(Locale.getDefault()).endsWith(".pdf") }
              .forEach { pdfFiles.add(it) }
          }
        } catch (e: IOException) {
          throw RuntimeException("Failed to scan directory: " + input, e)
        }
      }
    }

    return pdfFiles
  }
}
