package com.madgrades.extractor.cdr

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.madgrades.extractor.MadgradesExtractor
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/**
 * Reads four real pages of the 2025-26 list (1, 4, 6 and 7: bachelors with two degrees, an
 * education specialist, a professional MD, and the nursing practice doctorate) through the raw and
 * clean layers and compares them with the goldens. Run with `UPDATE_GOLDENS=1` to rewrite them.
 */
class MajorCodesTest {
  @TempDir lateinit var temp: Path

  private val fixture = Paths.get("src/test/resources/cdr/2025-26.1-p1-4-6-7.pdf")
  private val goldens = Paths.get("src/test/resources/cdr/goldens")

  @Test
  fun `raw and clean match their goldens`() {
    val pdf = Files.copy(fixture, temp.resolve("2025-26.1.pdf"))
    val raw = temp.resolve("raw")
    val code =
      CommandLine(MadgradesExtractor())
        .execute("cdr-major-codes", "-o", raw.toString(), pdf.toString())
    assertThat(code).isEqualTo(0)
    assertThat(MajorCodes.clean(raw, temp.resolve("clean"))).isEmpty()

    for ((name, actualFile) in
      listOf(
        "raw.csv" to raw.resolve("2025-26.1.csv"),
        "clean.csv" to temp.resolve("clean/2025-26.1.csv"),
      )) {
      val actual = String(Files.readAllBytes(actualFile))
      if (System.getenv("UPDATE_GOLDENS") == "1") {
        Files.createDirectories(goldens)
        Files.write(goldens.resolve(name), actual.toByteArray())
        continue
      }
      assertWithMessage("$name (run with UPDATE_GOLDENS=1 after an intended change)")
        .that(actual)
        .isEqualTo(String(Files.readAllBytes(goldens.resolve(name))))
    }
  }

  @Test
  fun `refuses a file not named for its edition`() {
    val pdf = Files.copy(fixture, temp.resolve("majors.pdf"))
    val code =
      CommandLine(MadgradesExtractor())
        .execute("cdr-major-codes", "-o", temp.resolve("raw").toString(), pdf.toString())
    assertThat(code).isNotEqualTo(0)
  }

  @Test
  fun `clean reports a misnamed file and a bad CIP code`() {
    val raw = Files.createDirectories(temp.resolve("raw"))
    Files.write(raw.resolve("majors.csv"), listOf(MajorCodes.RAW_COLUMNS.joinToString(",")))
    Files.write(
      raw.resolve("2025-26.1.csv"),
      listOf(
        MajorCodes.RAW_COLUMNS.joinToString(","),
        "1,MSN,5020,22111,AFRICAN AMERICAN STUDIES,AFRO STD,,BA,,,,,",
      ),
    )
    assertThat(MajorCodes.clean(raw, temp.resolve("clean")))
      .containsExactly(
        "$raw/majors.csv: not named for an edition, like 2025-26.1.csv",
        "2025-26.1: CIP code 5020",
      )
  }
}
