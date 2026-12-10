package com.madgrades.extractor.extract.tables.formats

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.extract.pdf.ExtractedPdf
import com.madgrades.extractor.extract.pdf.ExtractedPdfPage
import org.junit.jupiter.api.Test

class PdgrFormat1Test {

  @Test
  fun `skips the Spring 2021 Law School GPA footnote`() {
    val pageText =
      """
      University of Wisconsin - Madison
      LAW
      LAW Section
      528 LAW Grades GPA
      """
        .trimIndent() + "\n"
    val courseRow =
      listOf("Directed Reading", "991", "069", "1", "***") + List(9) { "" } + List(7) { "." }
    val footnoteRow =
      listOf(
        "**** Starting in Spring 2021 Law School G",
        "PAs",
        "take into ac",
        "count all",
        "grades.",
        "Prior to t",
        "his term",
        ", only gra",
        "des tha",
        "t matche",
        "d the s",
        "tandard",
        "grading",
        "scale w",
        "ere includ",
        "ed whic",
        "h incorr",
        "ectly de",
        "creased",
        "Law S",
        "chool's overall GPA.",
      )

    val outcome =
      PdgrFormat1.tabularize(
        ExtractedPdf(listOf(ExtractedPdfPage(listOf(courseRow, footnoteRow), pageText))),
        1214,
      )

    assertThat(outcome.includedRows).hasSize(1)
    assertThat(outcome.includedRows[0][PdgrFormat1.INTERNAL_HEADERS.indexOf("courseName")])
      .isEqualTo("Directed Reading")
    assertThat(outcome.excludedRows).hasSize(1)
    assertThat(outcome.excludedRows[0][PdgrFormat1.INTERNAL_HEADERS.indexOf("courseName")])
      .startsWith("**** Starting in Spring 2021 Law School")
  }

  @Test
  fun `handles a summary-only PDF with no included rows`() {
    val pageText =
      """
      University of Wisconsin - Madison
      ALS
      AGRICULTURAL AND APPLIED E Section
      108 A A E Grades GPA
      """
        .trimIndent() + "\n"
    val headerRow = listOf("TERM: 1032") + List(20) { "" }

    val outcome =
      PdgrFormat1.tabularize(
        ExtractedPdf(listOf(ExtractedPdfPage(listOf(headerRow), pageText))),
        1032,
      )

    assertThat(outcome.includedRows).isEmpty()
    assertThat(outcome.excludedRows).hasSize(1)
  }

  @Test
  fun `does not bleed next course title onto an untitled course in the same subject`() {
    val pageText =
      """
      University of Wisconsin - Madison
      HEC
      HUMAN ECOLOGY Section
      498 HEC Grades GPA
      """
        .trimIndent() + "\n"
    val untitledRow = listOf("", "150", "001", "10", "3.500") + List(16) { "." }
    val nextCourseSection = listOf("", "299", "001", "5", "4.000") + List(16) { "." }
    val nextCourseTotal =
      listOf("Independent Study", "C", "ourse Total", "5", "4.000") + List(16) { "." }

    val outcome =
      PdgrFormat1.tabularize(
        ExtractedPdf(
          listOf(
            ExtractedPdfPage(listOf(untitledRow, nextCourseSection, nextCourseTotal), pageText)
          )
        ),
        1012,
      )

    val courseNameIdx = PdgrFormat1.INTERNAL_HEADERS.indexOf("courseName")
    assertThat(outcome.includedRows).hasSize(2)
    assertThat(outcome.includedRows[0][courseNameIdx]).isEmpty()
    assertThat(outcome.includedRows[1][courseNameIdx]).isEqualTo("Independent Study")
  }
}
