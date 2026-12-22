package com.madgrades.extractor.clean

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class GradeChecksTest {

  /** A clean grade row with only the fields the checks read. */
  private fun row(
    numGrades: Int,
    gpa: String,
    a: Int = 0,
    d: Int = 0,
    redacted: Boolean = false,
    group: String = "L&S",
    line: Int = 2,
  ): Map<String, String> {
    val counts =
      listOf("a", "ab", "b", "bc", "c", "d", "f").associate {
        "${it}_count" to
          when {
            redacted -> ""
            it == "a" -> "$a"
            it == "d" -> "$d"
            else -> "0"
          }
      }
    return counts +
      mapOf(
        "academic_group_code" to group,
        "num_grades" to "$numGrades",
        "redacted" to "$redacted",
        "ave_gpa" to gpa,
        "source" to "1224-PDGR.csv:$line (page 1)",
      )
  }

  /** [n] sections of 10 A grades whose printed GPA is 4.000. */
  private fun goodSections(n: Int) = List(n) { row(10, "4.000", a = 10, line = it + 2) }

  @Test
  fun `a term without problems passes`() {
    assertThat(GradeChecks.check(1224, goodSections(300) + row(3, "***", redacted = true)))
      .isEmpty()
  }

  @Test
  fun `an unredacted section of 5 or fewer grades fails with its source line`() {
    val problems = GradeChecks.check(1224, goodSections(1) + row(1, "4.000", a = 1, line = 9))

    assertThat(problems).hasSize(1)
    assertThat(problems.single()).contains("1224-PDGR.csv:9")
  }

  @Test
  fun `an unredacted section of 6 grades passes`() {
    assertThat(GradeChecks.check(1224, listOf(row(6, "4.000", a = 6)))).isEmpty()
  }

  @Test
  fun `a term where many printed GPAs disagree with their grades fails`() {
    // 10 of 300 sections give 3.7 but print 4.000, as when a column is misread.
    val misread = List(10) { row(10, "4.000", a = 9, d = 1, line = 1000 + it) }

    val problems = GradeChecks.check(1224, goodSections(290) + misread)

    assertThat(problems).hasSize(1)
    assertThat(problems.single()).contains("10 of 300 sections")
  }

  @Test
  fun `a few disagreeing GPAs within rounding's share pass`() {
    val misread = List(5) { row(10, "4.000", a = 9, d = 1) }

    assertThat(GradeChecks.check(1224, goodSections(295) + misread)).isEmpty()
  }

  @Test
  fun `a GPA off by less than half a grade point per student passes`() {
    // 9 A and 1 D give 3.7; with 10 students, 3.74 is within rounding.
    assertThat(GradeChecks.check(1224, List(300) { row(10, "3.740", a = 9, d = 1) })).isEmpty()
  }

  @Test
  fun `law sections and blank GPAs aren't rated`() {
    val unrated =
      List(300) { row(10, "4.000", a = 9, d = 1, group = "LAW") } +
        List(300) { row(10, "", a = 9, d = 1) }

    assertThat(GradeChecks.check(1224, unrated)).isEmpty()
  }

  @Test
  fun `too few sections aren't rated`() {
    assertThat(GradeChecks.check(1224, List(10) { row(10, "4.000", a = 9, d = 1) })).isEmpty()
  }

  @Test
  fun `fails when a course name still contains U+FFFD or inverted question mark`() {
    val rows =
      listOf(
        row(10, "4.000", a = 10, line = 2) + ("course_name" to "Normal Title"),
        row(10, "4.000", a = 10, line = 5) + ("course_name" to "Culture et soci\uFFFDt\uFFFDs"),
        row(10, "4.000", a = 10, line = 9) + ("course_name" to "Cin¿ma"),
      )

    val problems = GradeChecks.check(1204, rows)

    assertThat(problems).hasSize(1)
    assertThat(problems.single()).contains("2 sections")
    assertThat(problems.single()).contains("1224-PDGR.csv:5")
    assertThat(problems.single()).contains("1224-PDGR.csv:9")
  }

  @Test
  fun `clean course names pass`() {
    val rows = listOf(row(10, "4.000", a = 10) + ("course_name" to "Culture et sociétés"))

    assertThat(GradeChecks.check(1204, rows)).isEmpty()
  }
}
