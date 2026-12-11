package com.madgrades.extractor.dapir

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.madgrades.extractor.MadgradesExtractor
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/**
 * Real workbooks covering each layout: 2010-11 (no rank, title-case names, 99 rows), 2015-16 (extra
 * formatting), 2020-21 (underscored name, ties) and 2025-26 (a notes sheet). Run with
 * `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff.
 */
class Top100Test {
  private val fixtures: Path = Paths.get("src/test/resources/dapir/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/dapir/goldens")

  @TempDir lateinit var temp: Path

  @Test
  fun `every fixture year matches its golden`() {
    val out = temp.resolve("out")
    val code = CommandLine(MadgradesExtractor()).execute("dapir-top100", "-o", "$out", "$fixtures")
    assertThat(code).isEqualTo(0)
    val years = Files.list(fixtures).use { f -> f.map { it.fileName.toString() }.sorted().toList() }
    assertThat(years).hasSize(4)
    for (year in years) {
      val actual = String(Files.readAllBytes(out.resolve("$year/top100.csv")))
      if (System.getenv("UPDATE_GOLDENS") == "1") {
        Files.createDirectories(goldens)
        Files.write(goldens.resolve("$year.csv"), actual.toByteArray())
        continue
      }
      assertWithMessage("$year (run with UPDATE_GOLDENS=1 after an intended change)")
        .that(actual)
        .isEqualTo(String(Files.readAllBytes(goldens.resolve("$year.csv"))))
    }
  }

  @Test
  fun `each year has one list per scope with term codes for single terms`() {
    val file = Files.list(fixtures.resolve("2025-26")).use { it.findFirst().get() }.toFile()
    val top = Top100Reader.read("2025-26", Xlsx.read(file))
    assertThat(top.problems).isEmpty()
    assertThat(
        top.rows.groupBy { it.scope }.mapValues { (_, rows) -> rows.map { it.termCode }.toSet() }
      )
      .containsExactly(
        Scope.FALL,
        setOf(1262),
        Scope.SPRING,
        setOf(1264),
        Scope.COMBINED,
        setOf(null),
      )
    assertThat(top.rows.first())
      .isEqualTo(
        Top100Row("2025-26", Scope.FALL, 1262, 1, null, "CHEM", "103", "General Chemistry I", 2355)
      )
  }

  @Test
  fun `a workbook from the wrong year or missing lists is a problem`() {
    val file = Files.list(fixtures.resolve("2025-26")).use { it.findFirst().get() }.toFile()
    val sheets = Xlsx.read(file)
    assertThat(Top100Reader.read("2024-25", sheets).problems).isNotEmpty()
    val fallOnly = Top100Reader.read("2025-26", sheets.take(1))
    assertThat(fallOnly.problems)
      .containsExactly("2025-26: 0 spring lists", "2025-26: 0 combined lists")
    val untitled =
      Top100Reader.read("2025-26", listOf(Sheet("x", listOf(listOf("Rank", "Enrollment")))))
    assertThat(untitled.problems).contains("2025-26 x: no term in the title")
  }

  @Test
  fun `the academic year comes from the folder or the file name`() {
    assertThat(Top100Command.academicYear(File("dapir/top-100/2019-20/whatever.xlsx")))
      .isEqualTo("2019-20")
    assertThat(Top100Command.academicYear(File("2020_21_100_Largest_Courses.xlsx")))
      .isEqualTo("2020-21")
    assertThat(Top100Command.academicYear(File("2020-22_100.xlsx"))).isNull()
    assertThat(Top100Command.academicYear(File("top.xlsx"))).isNull()
  }

  @Test
  fun `an unnamed workbook fails the run`() {
    val file = Files.list(fixtures.resolve("2025-26")).use { it.findFirst().get() }
    val unnamed = temp.resolve("in/top.xlsx")
    Files.createDirectories(unnamed.parent)
    Files.copy(file, unnamed)
    val code =
      CommandLine(MadgradesExtractor())
        .execute("dapir-top100", "-o", "${temp.resolve("out")}", "$unnamed")
    assertThat(code).isEqualTo(1)
  }
}
