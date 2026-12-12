package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readLines
import kotlin.io.path.writeText
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class NormalizeTest {

  @TempDir lateinit var dir: Path

  private val dirHeader =
    "term_code,academic_group_code,subject_code,subject_name,session,course_number,component," +
      "section,offer,start_time,end_time,mon,tue,wed,thu,fri,sat,sun,facility," +
      "combined_enrollment,total_enrollment,instructor_id,instructor_role,instructor_name,source"

  /** Writes DIR lines for [term] and normalizes them, returning the output directory. */
  private fun normalizeDir(term: Int, vararg lines: String): Pair<Path, Result> {
    val clean = dir.resolve("clean/dir").createDirectories()
    clean
      .resolve("$term.csv")
      .writeText((listOf(dirHeader) + lines).joinToString("\n", postfix = "\n"))
    val output = dir.resolve("tables")
    return output to normalize(dir.resolve("clean"), output)
  }

  private fun line(
    term: Int = 1272,
    section: String = "001",
    start: String = "09:00",
    total: String = "10",
    id: String = "1",
    name: String = "A B",
  ) =
    "$term,ALS,108,AAE,A1,101,LEC,$section,1,$start,09:50,true,false,false,false,false,false,false,0114 0184,,$total,$id,P,$name,x"

  @Test
  fun `the latest term's value wins`() {
    assertThat(
        LatestValue()
          .apply {
            add(1262, "OLD")
            add(1272, "NEW")
          }
          .value()
      )
      .isEqualTo("NEW")
  }

  @Test
  fun `an earlier term doesn't replace a later one`() {
    assertThat(
        LatestValue()
          .apply {
            add(1272, "NEW")
            add(1262, "OLD")
          }
          .value()
      )
      .isEqualTo("NEW")
  }

  @Test
  fun `within a term the most common value wins`() {
    assertThat(
        LatestValue()
          .apply {
            add(1272, "RARE")
            add(1272, "COMMON")
            add(1272, "COMMON")
          }
          .value()
      )
      .isEqualTo("COMMON")
  }

  @Test
  fun `a blank never replaces a value`() {
    assertThat(
        LatestValue()
          .apply {
            add(1262, "NAME")
            add(1272, "")
          }
          .value()
      )
      .isEqualTo("NAME")
  }

  @Test
  fun `no values gives a blank`() {
    assertThat(LatestValue().value()).isEmpty()
  }

  @Test
  fun `numbers sort by value`() {
    assertThat(listOf("1002", "994", "10").sortedWith(::compareKeys))
      .containsExactly("10", "994", "1002")
      .inOrder()
  }

  @Test
  fun `numbers that only differ in leading zeros stay distinct`() {
    assertThat(compareKeys("01", "1")).isNotEqualTo(0)
  }

  @Test
  fun `text sorts as text`() {
    assertThat(compareKeys("DIS", "LEC")).isLessThan(0)
  }

  @Test
  fun `a section's lines make one section`() {
    val (output, _) = normalizeDir(1272, line(start = "09:00"), line(start = "13:00"))

    assertThat(output.resolve("sections/1272.csv").readLines()).hasSize(2)
  }

  @Test
  fun `a section cites its first line's page and lines`() {
    val (output, _) =
      normalizeDir(
        1272,
        line(start = "09:00").replace(",x", ",1272-DIR.csv:5 (page 3)"),
        line(start = "13:00").replace(",x", ",1272-DIR.csv:6 (page 4)"),
        line(section = "002").replace(",x", ""),
      )

    val rows = output.resolve("sections/1272.csv").readLines()
    assertThat(rows.first().split(",").takeLast(3))
      .containsExactly("pdf_page", "raw_csv_line", "clean_csv_line")
      .inOrder()
    assertThat(rows[1].split(",").takeLast(3)).containsExactly("3", "5", "2").inOrder()
    assertThat(rows[2].split(",").takeLast(3)).containsExactly("", "", "4").inOrder()
  }

  @Test
  fun `each distinct meeting is kept`() {
    val (output, _) = normalizeDir(1272, line(start = "09:00"), line(start = "13:00"))

    assertThat(output.resolve("meetings/1272.csv").readLines()).hasSize(3)
  }

  @Test
  fun `a repeated line is one teaching`() {
    val (output, _) = normalizeDir(1272, line(), line())

    assertThat(output.resolve("teachings/1272.csv").readLines()).hasSize(2)
  }

  @Test
  fun `a line without an instructor isn't a teaching`() {
    val (output, _) = normalizeDir(1272, line(id = "", name = ""))

    assertThat(output.resolve("teachings/1272.csv").readLines())
      .containsExactly(Tables.TEACHINGS.columns.joinToString(","))
  }

  @Test
  fun `a line with no time, days or place isn't a meeting`() {
    val (output, _) =
      normalizeDir(
        1272,
        "1272,ALS,108,AAE,A1,101,IND,001,1,,,false,false,false,false,false,false,false,,,1,1,P,A B,x",
      )

    assertThat(output.resolve("meetings/1272.csv").readLines()).hasSize(1)
  }

  @Test
  fun `lines of one section that disagree on enrollment are an error`() {
    val (_, result) = normalizeDir(1272, line(total = "10"), line(total = "11"))

    assertThat(result.errors.single()).contains("total_enrollment")
  }

  @Test
  fun `an instructor gets their latest name`() {
    normalizeDir(1262, line(term = 1262, name = "OLD"))
    val (output, _) = normalizeDir(1272, line(name = "NEW"))

    assertThat(output.resolve("instructors.csv").readLines())
      .containsExactly("instructor_id,name", "1,NEW")
      .inOrder()
  }

  @Test
  fun `an instructor no report names is still listed, without a name`() {
    val (output, _) = normalizeDir(1072, line(term = 1072, id = "0002634796", name = ""))

    assertThat(output.resolve("instructors.csv").readLines())
      .containsExactly("instructor_id,name", "0002634796,")
      .inOrder()
  }

  @Test
  fun `an instructor with a blank name in one term still gets their name from another`() {
    normalizeDir(1072, line(term = 1072, id = "1", name = ""))
    val (output, _) = normalizeDir(1082, line(term = 1082, id = "1", name = "JANE DOE"))

    assertThat(output.resolve("instructors.csv").readLines())
      .containsExactly("instructor_id,name", "1,JANE DOE")
      .inOrder()
  }

  @Test
  fun `an empty input is rejected`() {
    assertThrows<IllegalArgumentException> { normalize(dir, dir.resolve("tables")) }
  }

  @Test
  fun `a report's repeated section is numbered by occurrence`() {
    val grades = dir.resolve("clean/grades").createDirectories()
    val header =
      Files.readAllLines(
          java.nio.file.Paths.get("src/test/resources/clean/goldens/grades/1264.csv")
        )
        .first()
    val row =
      Files.readAllLines(
          java.nio.file.Paths.get("src/test/resources/clean/goldens/grades/1264.csv")
        )[1]
    grades.resolve("1264.csv").writeText("$header\n$row\n$row\n")
    normalize(dir.resolve("clean"), dir.resolve("tables"))

    assertThat(dir.resolve("tables/grades/1264.csv").readLines().drop(1).map { it.split(",")[5] })
      .containsExactly("1", "2")
      .inOrder()
  }

  @Test
  fun `parses raw CSV line and PDF page from source column`() {
    assertThat(parseSource("1264-PDGR.csv:2 (page 1)")).isEqualTo(SourceLocation(2, 1))
    assertThat(parseSource("1012-PDGR.csv:144 (page 25)")).isEqualTo(SourceLocation(144, 25))
    assertThat(parseSource("1264-PDGR.csv:9 (page )")).isEqualTo(SourceLocation(9, null))
    assertThat(parseSource("(page 3)")).isEqualTo(SourceLocation(null, 3))
    assertThat(parseSource("unrecognized")).isEqualTo(SourceLocation(null, null))
    assertThat(parseSource("")).isEqualTo(SourceLocation(null, null))
    assertThat(parseSource(null)).isEqualTo(SourceLocation(null, null))
  }

  @Test
  fun `grade rows preserve pdf_page, raw_csv_line and clean_csv_line`() {
    val grades = dir.resolve("clean/grades").createDirectories()
    val lines =
      Files.readAllLines(
        java.nio.file.Paths.get("src/test/resources/clean/goldens/grades/1264.csv")
      )
    val header = lines[0]
    val row1 = lines[1]
    val row2 = lines[2].replace("1264-PDGR.csv:3 (page 1)", "")
    grades.resolve("1264.csv").writeText("$header\n$row1\n$row2\n")
    normalize(dir.resolve("clean"), dir.resolve("tables"))

    val outputLines = dir.resolve("tables/grades/1264.csv").readLines()
    assertThat(outputLines.first().split(",").takeLast(3))
      .containsExactly("pdf_page", "raw_csv_line", "clean_csv_line")
      .inOrder()
    assertThat(outputLines[1].split(",").takeLast(3)).containsExactly("1", "2", "2").inOrder()
    assertThat(outputLines[2].split(",").takeLast(3)).containsExactly("", "", "3").inOrder()
  }
}
