package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertWithMessage
import com.madgrades.extractor.catalog.CatalogText
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * Runs each programs fixture (real pages cut from an undergraduate Guide, named `<edition>-p<first
 * printed page>.pdf`, with `<stem>.toc.csv`, the table of contents lines for its programs) through
 * the raw reader and the clean parser, and compares every file with the goldens.
 *
 * `2026-27.2-p52` is Agricultural and Applied Economics, BS: a major's requirements with "Complete
 * one of the following" groups, "&" and "or" rows, codes wrapped after a slash, a label that wraps
 * and names a course range, and the CALS tables printed in it. `2026-27.2-p105` is the named option
 * Biology: Evolutionary Biology, whose degree comes from its parent. `2026-27.2-p757` is Computer
 * Sciences, BS: unlabeled groups that are all required, "Complete one:" and "Complete two:" groups,
 * and an "or" row printed with no space between the course number and its title (COMP SCI 538).
 * `2021-22.2-p86` is the named option Biology: Plant Biology in an older edition, whose footnotes'
 * numbers are a point right of the column's edge and don't always fit beside the row they mark.
 * `2023-24.2-p303` is Electrical Engineering: Machine Learning and Data Science, in an edition that
 * sets a footnote's number a line above it.
 *
 * Run with `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProgramsGoldenTest {
  private val fixtures: Path = Paths.get("src/test/resources/programs/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/programs/goldens")

  @TempDir lateinit var temp: Path

  fun fixtures(): List<String> =
    Files.list(fixtures).use { files ->
      files
        .map { it.fileName.toString() }
        .filter { it.endsWith(".pdf") }
        .map { it.removeSuffix(".pdf") }
        .sorted()
        .toList()
    }

  @ParameterizedTest
  @MethodSource("fixtures")
  fun `files match their goldens`(stem: String) {
    val firstPage = stem.substringAfterLast("-p").toInt()
    val raw = temp.resolve("raw")
    val read = ProgramText.read(CatalogText.read(fixtures.resolve("$stem.pdf").toFile(), firstPage))
    ProgramRaw.write(read, raw)
    // The cut pages carry no contents, so the fixture's own lines stand in for them.
    Files.copy(
      fixtures.resolve("$stem.toc.csv"),
      raw.resolve("toc.csv"),
      StandardCopyOption.REPLACE_EXISTING,
    )
    val clean = temp.resolve("clean")
    ProgramRun.write(ProgramParser.parse(ProgramRaw.read(raw)), clean)

    val expected = goldens.resolve(stem)
    for ((dir, name) in
      listOf(
        raw to "headings.csv",
        raw to "prose.csv",
        raw to "table_lines.csv",
        raw to "marks.csv",
        clean to "programs.csv",
        clean to "requirement_groups.csv",
        clean to "requirement_items.csv",
        clean to "requirement_ranges.csv",
      )) {
      val actual = String(Files.readAllBytes(dir.resolve(name)))
      if (System.getenv("UPDATE_GOLDENS") == "1") {
        Files.createDirectories(expected)
        Files.write(expected.resolve(name), actual.toByteArray())
        continue
      }
      assertWithMessage("$stem/$name (run with UPDATE_GOLDENS=1 after an intended change)")
        .that(actual)
        .isEqualTo(String(Files.readAllBytes(expected.resolve(name))))
    }
  }
}
