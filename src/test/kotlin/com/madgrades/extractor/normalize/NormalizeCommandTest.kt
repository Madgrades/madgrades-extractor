package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/** Runs `madgrades-extractor normalize` itself, as a user would. */
class NormalizeCommandTest {

  @TempDir lateinit var output: Path

  private val resources = Paths.get("src/test/resources/normalize")

  private fun run(vararg args: String): Int =
    CommandLine(MadgradesExtractor()).execute("normalize", *args)

  @Test
  fun `writes grades and sections for each raw csv`() {
    run("--strict", "-o", "$output", "${resources.resolve("raw")}")

    assertThat(Files.walk(output).use { files -> files.filter(Files::isRegularFile).map { output.relativize(it).toString() }.sorted().toList() })
      .containsExactly(
        "grades/1032.csv",
        "grades/1174.csv",
        "grades/1184.csv",
        "grades/1204.csv",
        "grades/1264.csv",
        "sections/1102.csv",
        "sections/1124.csv",
        "sections/1194.csv",
        "sections/1272.csv",
      )
      .inOrder()
  }

  @Test
  fun `succeeds when every row normalizes`() {
    assertThat(
        run("--strict", "-o", "$output", "${resources.resolve("raw")}")
      )
      .isEqualTo(0)
  }

  @Test
  fun `without the corrections a value it can't read fails the run`() {
    assertThat(run("--no-corrections", "-o", "$output", "${resources.resolve("raw")}")).isEqualTo(1)
  }

  @Test
  fun `reports each value it can't read with its source line`() {
    val stderr = ByteArrayOutputStream()
    val original = System.err
    System.setErr(PrintStream(stderr, true, "UTF-8"))
    try {
      run("--no-corrections", "-o", "$output", "${resources.resolve("raw")}")
    } finally {
      System.setErr(original)
    }

    assertThat(stderr.toString("UTF-8")).contains("1032-PDGR.csv:")
  }
}
