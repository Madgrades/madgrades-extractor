package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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
 * Normalizes the clean goldens (`src/test/resources/clean/goldens`) and compares each table with
 * its golden in `src/test/resources/normalize/goldens`.
 *
 * Run with `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GoldenTest {

  private val goldens = Paths.get("src/test/resources/normalize/goldens")
  private lateinit var output: Path
  private lateinit var result: Result

  @BeforeAll
  fun runOnce() {
    output = createTempDirectory("normalize-golden")
    result = normalize(Paths.get("src/test/resources/clean/goldens"), output)
  }

  fun outputs(): List<String> = result.written.map { output.relativize(it).toString() }

  @Test
  fun `no section disagrees with itself`() {
    assertThat(result.errors).isEmpty()
  }

  @Test
  fun `writes entity tables once and the rest per term`() {
    assertThat(outputs())
      .containsExactly(
        "offerings/1012.csv",
        "grades/1012.csv",
        "offerings/1032.csv",
        "grades/1032.csv",
        "offerings/1102.csv",
        "sections/1102.csv",
        "meetings/1102.csv",
        "teachings/1102.csv",
        "offerings/1124.csv",
        "sections/1124.csv",
        "meetings/1124.csv",
        "teachings/1124.csv",
        "offerings/1174.csv",
        "grades/1174.csv",
        "offerings/1184.csv",
        "grades/1184.csv",
        "offerings/1194.csv",
        "sections/1194.csv",
        "meetings/1194.csv",
        "teachings/1194.csv",
        "offerings/1204.csv",
        "grades/1204.csv",
        "offerings/1264.csv",
        "grades/1264.csv",
        "offerings/1272.csv",
        "sections/1272.csv",
        "meetings/1272.csv",
        "teachings/1272.csv",
        "subjects.csv",
        "instructors.csv",
      )
      .inOrder()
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
