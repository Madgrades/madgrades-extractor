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
}
