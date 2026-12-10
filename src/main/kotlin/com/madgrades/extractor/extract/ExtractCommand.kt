package com.madgrades.extractor.extract

import com.madgrades.extractor.corrections.BuiltInCorrections
import com.madgrades.extractor.csv.CsvWriter
import com.madgrades.extractor.extract.pdf.ExtractedPdf
import com.madgrades.extractor.extract.pdf.PdfExtractor
import com.madgrades.extractor.extract.report.Report
import com.madgrades.extractor.extract.report.ReportCategory
import com.madgrades.extractor.extract.tables.AbnormalRowLogger
import com.madgrades.extractor.extract.tables.TabularOutcome
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Model.CommandSpec
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters
import picocli.CommandLine.Spec

/**
 * `madgrades-extractor extract`: turns report PDFs into raw CSVs, one per PDF.
 *
 * <p>Discovers PDF files from the provided input paths, extracts report data, tabularizes the
 * results, and writes output files.
 */
@Command(
  name = "extract",
  mixinStandardHelpOptions = true,
  description = ["Extracts raw CSVs from report PDFs, one per PDF, faithful to the PDF."],
)
class ExtractCommand : Callable<Int> {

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

  @Parameters(
    arity = "1..*",
    paramLabel = "INPUT",
    description = ["PDF files and/or directories to process."],
  )
  private lateinit var inputs: Array<File>

  /**
   * Executes the extraction process using the configured command-line options.
   *
   * <p>Validates user input, discovers PDF files, processes each report, and writes the resulting
   * output files.
   *
   * @return 0, or 1 when a PDF failed to process or a grade report's sections don't add up to its
   *   Grand Total
   */
  override fun call(): Int {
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

    val failures = mutableListOf<String>()
    val threadPool = Executors.newFixedThreadPool(threadCount)
    try {
      for (pdfFile in pdfFiles) {
        try {
          println("Extracting " + pdfFile.getAbsolutePath())
          processPdf(pdfFile, threadPool)?.let { failures.add("$pdfFile: $it") }
        } catch (e: RuntimeException) {
          System.err.println("Failed to process PDF: " + pdfFile)
          e.printStackTrace(System.err)
          failures.add("$pdfFile: failed to process")
        }
      }
    } finally {
      threadPool.shutdown()
    }
    if (failures.isEmpty()) return 0
    System.err.println("${failures.size} problems:")
    failures.forEach { System.err.println("  $it") }
    return 1
  }

  /**
   * Processes a single PDF report.
   *
   * <p>Reads the PDF, extracts its contents, tabularizes the extracted data, and writes the
   * resulting files.
   *
   * @param pdfFile the PDF file to process
   * @param threadPool the executor service used for page extraction
   * @return a problem with the extracted rows that should fail the run, or null
   * @throws RuntimeException if the PDF cannot be read or output files cannot be written
   */
  private fun processPdf(pdfFile: File, threadPool: ExecutorService): String? {
    val report = readReport(pdfFile)
    val tabularOutcome = tabularize(pdfFile, report, threadPool)
    // Checked before the header rows are added below.
    val problem =
      if (report.category == ReportCategory.PDGR) {
        checkGrandTotal(tabularOutcome)
      } else {
        null
      }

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
    return problem
  }

  private fun checkGrandTotal(outcome: TabularOutcome): String? =
    when (val result = GrandTotalCheck.check(outcome.includedRows, outcome.excludedRows)) {
      is GrandTotalCheck.Outcome.Match -> null
      is GrandTotalCheck.Outcome.Mismatch ->
        "the sections have ${result.sections} grades but the Grand Total is ${result.total}"
      GrandTotalCheck.Outcome.Unavailable -> {
        println("  No Grand Total number of grades to check the sections against")
        null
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
      // So are the registrar's redactions: a report printed without them is redacted here.
      if (report.category == ReportCategory.PDGR) {
        SmallSectionRedaction.apply(outcome.includedRows)
        SmallSectionRedaction.apply(outcome.excludedRows)
      }
      return outcome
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
   *   PDF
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
