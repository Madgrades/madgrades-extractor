package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/** Runs `madgrades-extractor normalize` itself, as a user would. */
class NormalizeCommandTest {

  @TempDir lateinit var output: Path

  private val clean = Paths.get("src/test/resources/clean/goldens")

  private fun run(vararg args: String): Int =
    CommandLine(MadgradesExtractor()).execute("normalize", *args)

  @Test
  fun `succeeds on cleaned data`() {
    assertThat(run("-o", "$output", "$clean")).isEqualTo(0)
  }

  @Test
  fun `writes the tables to the output directory`() {
    run("-o", "$output", "$clean")

    assertThat(output.resolve("sections/1272.csv").exists()).isTrue()
  }

  @Test
  fun `a section that disagrees with itself fails the run`() {
    val dir = output.resolve("in/dir").createDirectories()
    val header = clean.resolve("dir/1272.csv").toFile().readLines().first()
    val line = clean.resolve("dir/1272.csv").toFile().readLines()[1]
    val changed =
      line.split(",").toMutableList().apply { this[20] = "${this[20]}9" }.joinToString(",")
    dir.resolve("1272.csv").writeText("$header\n$line\n$changed\n")

    assertThat(run("-o", "${output.resolve("out")}", "${output.resolve("in")}")).isEqualTo(1)
  }
}
