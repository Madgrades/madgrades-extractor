package com.madgrades.extractor

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/** Runs the command line itself over the fixtures, as a user would. */
class CommandLineTest {

  @TempDir lateinit var output: Path

  private val fixtures: Path = Paths.get("src/test/resources/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/goldens")

  private fun run(vararg args: String): Int = CommandLine(MadgradesExtractor()).execute(*args)

  private fun outputFiles(): List<String> =
    Files.list(output).use { files -> files.map { it.fileName.toString() }.sorted().toList() }

  @Test
  fun `a directory of PDFs gives each a results and an excluded CSV`() {
    run("-e", "-v", "-t", "2", "-o", "$output", "$fixtures")

    assertThat(outputFiles())
      .containsExactly(
        "1032-PDGR-excluded.csv",
        "1032-PDGR.csv",
        "1102-DIR-excluded.csv",
        "1102-DIR.csv",
        "1124-DIR-excluded.csv",
        "1124-DIR.csv",
        "1194-DIR-excluded.csv",
        "1194-DIR.csv",
        "1204-PDGR-excluded.csv",
        "1204-PDGR.csv",
        "1264-PDGR-excluded.csv",
        "1264-PDGR.csv",
        "1272-DIR-excluded.csv",
        "1272-DIR.csv",
      )
      .inOrder()
  }

  @Test
  fun `the extract subcommand writes the same CSV as running without one`() {
    run("extract", "-o", "$output", "${fixtures.resolve("1272-dir-p1-590.pdf")}")

    assertThat(String(Files.readAllBytes(output.resolve("1272-DIR.csv"))))
      .isEqualTo(String(Files.readAllBytes(goldens.resolve("1272-dir-p1-590.csv"))))
  }

  @Test
  fun `a successful run exits zero`() {
    assertThat(run("-o", "$output", "$fixtures")).isEqualTo(0)
  }

  @Test
  fun `the command line writes the same CSV as the golden test`() {
    run("-o", "$output", "${fixtures.resolve("1272-dir-p1-590.pdf")}")

    assertThat(String(Files.readAllBytes(output.resolve("1272-DIR.csv"))))
      .isEqualTo(String(Files.readAllBytes(goldens.resolve("1272-dir-p1-590.csv"))))
  }

  @Test
  fun `excluded rows are only written when asked`() {
    run("-o", "$output", "${fixtures.resolve("1032-grades-p1-191.pdf")}")

    assertThat(outputFiles()).containsExactly("1032-PDGR.csv")
  }

  @Test
  fun `zero threads is rejected`() {
    assertThat(run("-t", "0", "-o", "$output", "$fixtures")).isNotEqualTo(0)
  }

  @Test
  fun `inputs without PDFs are rejected`() {
    assertThat(run("-o", "$output", "$output")).isNotEqualTo(0)
  }

  @Test
  fun `an output path that's a file is rejected`() {
    assertThat(run("-o", "${Files.createFile(output.resolve("file.txt"))}", "$fixtures"))
      .isNotEqualTo(0)
  }
}
