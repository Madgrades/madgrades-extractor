package com.madgrades.extractor.clean

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.madgrades.extractor.corrections.BuiltInCorrections
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * Cleans real raw rows (`src/test/resources/clean/raw`: a few pages from each report format, plus
 * 1032's `#Num!` rows) with the built-in corrections and compares each output with its golden.
 *
 * Run with `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff. A changed golden is a
 * changed dataset and needs a reason in the commit message.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GoldenTest {

  private val resources = Paths.get("src/test/resources/clean")
  private val goldens = resources.resolve("goldens")
  private lateinit var output: Path
  private lateinit var result: Result

  @BeforeAll
  fun runOnce() {
    output = createTempDirectory("course-data-golden")
    result = clean(resources.resolve("raw"), output, BuiltInCorrections.all)
  }

  fun outputs(): List<String> = result.written.map { output.relativize(it).toString() }

  @Test
  fun `every row cleans`() {
    assertThat(result.errors).isEmpty()
  }

  @Test
  fun `every data error rule fires on the fixtures`() {
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `writes one file per report`() {
    assertThat(outputs())
      .containsExactly(
        "dir/1102.csv",
        "dir/1124.csv",
        "dir/1194.csv",
        "dir/1272.csv",
        "grades/1012.csv",
        "grades/1032.csv",
        "grades/1174.csv",
        "grades/1184.csv",
        "grades/1204.csv",
        "grades/1264.csv",
      )
  }

  @ParameterizedTest
  @MethodSource("outputs")
  fun `output matches its golden`(file: String) {
    val actual = output.resolve(file)
    val golden = goldens.resolve(file)
    if (System.getenv("UPDATE_GOLDENS") == "1") {
      golden.parent.createDirectories()
      Files.copy(actual, golden, StandardCopyOption.REPLACE_EXISTING)
      return
    }

    assertWithMessage("$golden (run with UPDATE_GOLDENS=1 after an intended change)")
      .that(actual.readText())
      .isEqualTo(golden.readText())
  }
}
