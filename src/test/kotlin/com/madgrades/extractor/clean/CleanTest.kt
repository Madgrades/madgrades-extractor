package com.madgrades.extractor.clean

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.extract.report.ReportCategory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CleanTest {

  private fun grades(vararg fields: Pair<String, String>) =
    Row(
      1264,
      ReportCategory.PDGR,
      mapOf("num_grades" to "10", "ave_gpa" to "3.500") +
        Grades.TYPES.associateWith { "." } +
        fields.toMap(),
      "1264-PDGR.csv:2",
    )

  private fun section(vararg fields: Pair<String, String>) =
    Row(
      1272,
      ReportCategory.DIR,
      mapOf("subject" to "AGRICULTURAL AND APPLIED ECONOMICS (108)", "time" to "13:00 - 14:15") +
        fields.toMap(),
      "1272-DIR.csv:2",
    )

  private fun Map<String, String>.only(vararg keys: String) = filterKeys { it in keys }

  @Test
  fun `grade rows have the documented columns in order`() {
    assertThat(Grades.clean(grades()).keys).containsExactlyElementsIn(Grades.COLUMNS).inOrder()
  }

  @Test
  fun `grade counts are rounded from the percentages`() {
    assertThat(Grades.clean(grades("a" to "33.3", "b" to "66.7")).only("a_count", "b_count"))
      .containsExactly("a_count", "3", "b_count", "7")
  }

  @Test
  fun `a dot means zero`() {
    assertThat(Grades.clean(grades("c" to ".")).only("c_pct", "c_count"))
      .containsExactly("c_pct", "0", "c_count", "0")
  }

  @Test
  fun `redacted rows keep unknown grades blank, not zero`() {
    assertThat(
        Grades.clean(grades("num_grades" to "3", "ave_gpa" to "***", "a" to "", "s" to "."))
          .only("redacted", "ave_gpa", "a_pct", "a_count", "s_count")
      )
      .containsExactly(
        "redacted",
        "true",
        "ave_gpa",
        "",
        "a_pct",
        "",
        "a_count",
        "",
        "s_count",
        "0",
      )
  }

  @Test
  fun `a dot GPA means none reported`() {
    assertThat(Grades.clean(grades("ave_gpa" to "."))["ave_gpa"]).isEmpty()
  }

  @Test
  fun `a blank grade outside a redacted row is an error with its source`() {
    assertThat(assertThrows<CleanException> { Grades.clean(grades("a" to "")) })
      .hasMessageThat()
      .isEqualTo("1264-PDGR.csv:2: a isn't a percentage (\"\")")
  }

  @Test
  fun `a non-numeric grade count is an error`() {
    assertThrows<CleanException> { Grades.clean(grades("num_grades" to "ten")) }
  }

  @Test
  fun `a non-numeric GPA is an error`() {
    assertThrows<CleanException> { Grades.clean(grades("ave_gpa" to "#Num!")) }
  }

  @Test
  fun `section rows have the documented columns in order`() {
    assertThat(DirLines.clean(section()).keys).containsExactlyElementsIn(DirLines.COLUMNS).inOrder()
  }

  @Test
  fun `subjects split into code and name`() {
    assertThat(DirLines.clean(section()).only("subject_code", "subject_name"))
      .containsExactly("subject_code", "108", "subject_name", "AGRICULTURAL AND APPLIED ECONOMICS")
  }

  @Test
  fun `older subjects with spaced codes split the same way`() {
    assertThat(
        DirLines.clean(section("subject" to "AGRICULTURAL AND APPLIED ECONOMICS ( 108 )"))[
            "subject_code"]
      )
      .isEqualTo("108")
  }

  @Test
  fun `time ranges split into start and end`() {
    assertThat(DirLines.clean(section()).only("start_time", "end_time"))
      .containsExactly("start_time", "13:00", "end_time", "14:15")
  }

  @Test
  fun `separate start and end columns are kept`() {
    assertThat(
        DirLines.clean(section("start_time" to "11:00", "end_time" to "11:50"))
          .only("start_time", "end_time")
      )
      .containsExactly("start_time", "11:00", "end_time", "11:50")
  }

  @Test
  fun `a bare dash means no meeting time`() {
    assertThat(DirLines.clean(section("time" to "-")).only("start_time", "end_time"))
      .containsExactly("start_time", "", "end_time", "")
  }

  @Test
  fun `day letters become booleans`() {
    assertThat(
        DirLines.clean(section("tue" to "T", "thu" to "R", "sun" to "N"))
          .only("mon", "tue", "wed", "thu", "fri", "sat", "sun")
      )
      .containsExactly(
        "mon",
        "false",
        "tue",
        "true",
        "wed",
        "false",
        "thu",
        "true",
        "fri",
        "false",
        "sat",
        "false",
        "sun",
        "true",
      )
  }

  @Test
  fun `role and name split apart`() {
    assertThat(
        DirLines.clean(section("instructor" to "P / KEVIN ROTH"))
          .only("instructor_role", "instructor_name")
      )
      .containsExactly("instructor_role", "P", "instructor_name", "KEVIN ROTH")
  }

  @Test
  fun `a bare slash means no instructor`() {
    assertThat(
        DirLines.clean(section("instructor" to "/")).only("instructor_role", "instructor_name")
      )
      .containsExactly("instructor_role", "", "instructor_name", "")
  }

  @Test
  fun `names without a role are kept whole`() {
    assertThat(
        DirLines.clean(section("instructor" to "BOWLES,CHELCY L"))
          .only("instructor_role", "instructor_name")
      )
      .containsExactly("instructor_role", "", "instructor_name", "BOWLES,CHELCY L")
  }

  @Test
  fun `a subject without a code is an error`() {
    assertThrows<CleanException> { DirLines.clean(section("subject" to "NO CODE")) }
  }

  @Test
  fun `the wrong letter in a day column is an error`() {
    assertThrows<CleanException> { DirLines.clean(section("mon" to "X")) }
  }

  @Test
  fun `a time range that isn't one is an error`() {
    assertThrows<CleanException> { DirLines.clean(section("time" to "noon")) }
  }

  @Test
  fun `a separate start time that isn't a time is an error`() {
    assertThrows<CleanException> {
      DirLines.clean(section("start_time" to "11am", "end_time" to ""))
    }
  }

  @Test
  fun `a non-numeric enrollment is an error`() {
    assertThrows<CleanException> { DirLines.clean(section("total_enrollment" to "x")) }
  }
}
