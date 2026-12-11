package com.madgrades.extractor.clean

import com.madgrades.extractor.catalog.CatalogRun
import com.madgrades.extractor.cdr.MajorCodes
import com.madgrades.extractor.corrections.BuiltInCorrections
import com.madgrades.extractor.corrections.CorrectionReport
import com.madgrades.extractor.corrections.Corrections
import com.madgrades.extractor.dapir.Top100Raw
import com.madgrades.extractor.extract.report.ReportCategory
import com.madgrades.extractor.programs.ProgramRun
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import org.apache.commons.csv.CSVFormat
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/** What one clean run produced. [errors] fail the run; [warnings] fail it only with --strict. */
data class Result(
  val written: List<Path>,
  val report: CorrectionReport,
  val errors: List<String>,
  val warnings: List<String>,
)

/**
 * Cleans every raw extractor CSV in [input] into [output]/grades/<term>.csv and
 * [output]/dir/<term>.csv, renaming columns per the schema and applying [corrections]. Personal
 * requests always apply on top, whatever [corrections] holds.
 */
fun clean(input: Path, output: Path, corrections: Corrections): Result {
  val files = input.listDirectoryEntries("*.csv").filter(RawTable::isResultFile).sorted()
  require(files.isNotEmpty()) { "no raw extractor CSVs in $input" }

  var report = CorrectionReport.EMPTY
  val errors = mutableListOf<String>()
  val written = mutableListOf<Path>()
  for (file in files) {
    val table = RawTable.read(file)
    val (rows, applied) =
      (corrections + BuiltInCorrections.personalRequests.without(corrections)).apply(
        table.kind,
        table.term,
        ColumnMap.SCHEMA.apply(table),
      )
    report += applied
    val (dir, header, cleanRow) =
      when (table.kind) {
        ReportCategory.PDGR -> Triple("grades", Grades.COLUMNS, Grades::clean)
        ReportCategory.DIR -> Triple("dir", DirLines.COLUMNS, DirLines::clean)
      }
    val out = rows.mapNotNull { row ->
      try {
        cleanRow(row)
      } catch (e: CleanException) {
        errors.add(e.message!!)
        null
      }
    }
    if (table.kind == ReportCategory.PDGR) errors.addAll(GradeChecks.check(table.term, out))
    val target = output.resolve(dir).createDirectories().resolve("${table.term}.csv")
    writeCsv(target, header, out)
    written.add(target)
  }
  val warnings = report.stale.map { "correction $it applies to these reports but changed nothing" }
  return Result(written, report, errors, warnings)
}

private fun writeCsv(path: Path, header: List<String>, rows: List<Map<String, String>>) {
  Files.newBufferedWriter(path).use { writer ->
    CSVFormat.DEFAULT.print(writer).use { printer ->
      printer.printRecord(header)
      for (row in rows) printer.printRecord(header.map { row.getValue(it) })
    }
  }
}

/**
 * `madgrades-extractor clean`: turns raw CSVs from a previous extraction into a clean dataset with
 * consistent columns and types across every report format.
 */
@Command(
  name = "clean",
  mixinStandardHelpOptions = true,
  description =
    [
      "Turns raw CSVs from this extractor into grades/<term>.csv and dir/<term>.csv with " +
        "consistent columns and types, applying the extractor's suggested corrections, and the " +
        "raw guide-catalog/, guide-programs/, cdr-major-codes/ and dapir-top-100/ folders, when " +
        "present, into " +
        "clean tables of the " +
        "same names. It reads nothing but RAW_DIR."
    ],
)
class CleanCommand : Callable<Int> {
  private companion object {
    const val CATALOG = "guide-catalog"
    const val DAPIR = "dapir-top-100"
    const val PROGRAMS = "guide-programs"
    const val CDR = "cdr-major-codes"
  }

  @Parameters(
    paramLabel = "RAW_DIR",
    description = ["Directory of raw CSVs (<term>-PDGR.csv, <term>-DIR.csv)."],
  )
  private lateinit var input: File

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write grades/ and dir/ to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  @Option(
    names = ["--no-corrections"],
    description = ["Skip the suggested data error corrections. Personal requests still apply."],
  )
  private var noCorrections = false

  @Option(
    names = ["--strict"],
    description = ["Fail when a correction applies to these reports but changes nothing."],
  )
  private var strict = false

  override fun call(): Int {
    val corrections = if (noCorrections) Corrections(emptyList()) else BuiltInCorrections.all
    val result = clean(input.toPath(), output.toPath(), corrections)
    // The newer sources' raw layers, when present, clean into folders of the same names.
    val sourceProblems = mutableListOf<String>()
    val catalog = input.toPath().resolve(CATALOG)
    if (Files.isDirectory(catalog)) {
      val run = CatalogRun.clean(catalog, output.toPath().resolve(CATALOG))
      println(run.summary)
      sourceProblems += run.problems
    }
    val dapir = input.toPath().resolve(DAPIR)
    if (Files.isDirectory(dapir))
      sourceProblems += Top100Raw.clean(dapir, output.toPath().resolve(DAPIR))
    val programs = input.toPath().resolve(PROGRAMS)
    if (Files.isDirectory(programs)) ProgramRun.clean(programs, output.toPath().resolve(PROGRAMS))
    val cdr = input.toPath().resolve(CDR)
    if (Files.isDirectory(cdr))
      sourceProblems += MajorCodes.clean(cdr, output.toPath().resolve(CDR))

    println("Wrote ${result.written.size} files to $output")
    if (result.report.changes.isNotEmpty()) {
      println("Corrections (changes per rule):")
      for ((id, n) in result.report.changes) println("  $id: $n")
    }
    result.warnings.forEach { System.err.println("warning: $it") }
    val failures = result.errors + sourceProblems + if (strict) result.warnings else emptyList()
    if (failures.isEmpty()) return 0
    System.err.println("${failures.size} problems:")
    failures.forEach { System.err.println("  $it") }
    return 1
  }
}
