package com.madgrades.extractor.dapir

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
 * Real workbooks covering each layout: 2010-11 (no rank, title-case names, 99 rows), 2015-16 (extra
 * formatting), 2020-21 (underscored name, ties) and 2025-26 (a notes sheet). Run with
 * `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff.
 */
class Top100Test {
  private val fixtures: Path = Paths.get("src/test/resources/dapir/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/dapir/goldens")

  @TempDir lateinit var temp: Path

  @Test
  fun `every fixture year matches its golden, through the raw layer`() {
    val input = temp.resolve("in")
    Files.createDirectories(input)
    val years = Files.list(fixtures).use { f -> f.map { it.fileName.toString() }.sorted().toList() }
    assertThat(years).hasSize(4)
    for (year in years) {
      val workbook = Files.list(fixtures.resolve(year)).use { it.findFirst().get() }
      Files.copy(workbook, input.resolve("$year.1.xlsx"))
    }
    val raw = temp.resolve("raw")
    val workbooks = years.map { "${input.resolve("$it.1.xlsx")}" }.toTypedArray()
    val code = CommandLine(MadgradesExtractor()).execute("dapir-top100", "-o", "$raw", *workbooks)
    assertThat(code).isEqualTo(0)
    val clean = temp.resolve("clean")
    assertThat(Top100Raw.clean(raw, clean)).isEmpty()
    for (year in years) {
      for ((actualFile, golden) in
        listOf(
          raw.resolve("$year.1.csv") to "raw/$year.1.csv",
          clean.resolve("$year.1.csv") to "$year.csv",
        )) {
        val actual = String(Files.readAllBytes(actualFile))
        if (System.getenv("UPDATE_GOLDENS") == "1") {
          Files.createDirectories(goldens.resolve(golden).parent)
          Files.write(goldens.resolve(golden), actual.toByteArray())
          continue
        }
        assertWithMessage("$golden (run with UPDATE_GOLDENS=1 after an intended change)")
          .that(actual)
          .isEqualTo(String(Files.readAllBytes(goldens.resolve(golden))))
      }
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
  fun `the academic year comes from the edition name`() {
    assertThat(Top100Raw.academicYear("2019-20.1")).isEqualTo("2019-20")
    assertThat(Top100Raw.academicYear("2020-22.1")).isNull()
    assertThat(Top100Raw.academicYear("2020_21_100_Largest_Courses")).isNull()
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
