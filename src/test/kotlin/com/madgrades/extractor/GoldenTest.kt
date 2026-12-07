package com.madgrades.extractor

import com.google.common.truth.Truth.assertWithMessage
import com.madgrades.extractor.csv.CsvWriter
import com.madgrades.extractor.extract.ExtractCommand
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * Runs each fixture PDF (a few real pages cut from an archived report) through the same path as the
 * command line and compares each CSV it produces (included and excluded rows) with its golden.
 *
 * Run with `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff. A changed golden is a
 * changed extraction result and needs a reason in the commit message.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GoldenTest {

  private val fixtures: Path = Paths.get("src/test/resources/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/goldens")
  private val threadPool: ExecutorService = Executors.newFixedThreadPool(2)

  @TempDir lateinit var output: Path

  /** Each fixture's CSV text, extracted once and shared by its two tests. */
  private val extracted = mutableMapOf<String, Map<String, String>>()

  @AfterAll
  fun stopPool() {
    threadPool.shutdown()
  }

  /** One golden per fixture and kind of row: `1032-grades-p1-191.csv` and its `-excluded.csv`. */
  fun outputs(): List<String> =
    Files.list(fixtures).use { files ->
      files
        .map { it.fileName.toString().removeSuffix(".pdf") }
        .sorted()
        .toList()
        .flatMap { listOf("$it.csv", "$it-excluded.csv") }
    }

  private fun extract(stem: String): Map<String, String> =
    extracted.getOrPut(stem) {
      val pdf = fixtures.resolve("$stem.pdf").toFile()
      val report = ExtractCommand.readReport(pdf)
      val outcome = ExtractCommand.tabularize(pdf, report, threadPool)
      mapOf("$stem.csv" to outcome.includedRows, "$stem-excluded.csv" to outcome.excludedRows)
        .mapValues { (name, rows) ->
          val csv = output.resolve(name)
          CsvWriter.write(listOf(report.headers) + rows, csv.toFile())
          String(Files.readAllBytes(csv))
        }
    }

  @BeforeAll
  fun hasFixtures() {
    assertWithMessage("no fixtures in $fixtures").that(outputs()).isNotEmpty()
  }

  @ParameterizedTest
  @MethodSource("outputs")
  fun `output matches its golden`(name: String) {
    val actual = extract(name.removeSuffix(".csv").removeSuffix("-excluded")).getValue(name)
    if (System.getenv("UPDATE_GOLDENS") == "1") {
      Files.write(goldens.resolve(name), actual.toByteArray())
      return
    }

    assertWithMessage("$name (run with UPDATE_GOLDENS=1 after an intended change)")
      .that(actual)
      .isEqualTo(String(Files.readAllBytes(goldens.resolve(name))))
  }
}
