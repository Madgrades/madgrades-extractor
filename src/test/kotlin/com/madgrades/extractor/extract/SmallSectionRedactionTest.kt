package com.madgrades.extractor.extract

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SmallSectionRedactionTest {

  /** A grade report row as tabularized, in PdgrFormat1.INTERNAL_HEADERS order. */
  private fun row(
    numGrades: String,
    gpa: String,
    a: String,
    i: String = ".",
  ): MutableList<String?> =
    mutableListOf<String?>(
      "1224",
      "ALS",
      "AGRICULTURAL AND APPLIED E",
      "108",
      "A A E",
      "Independent Study",
      "299",
      "080",
      numGrades,
      gpa,
      a,
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      ".",
      i,
      ".",
      ".",
      ".",
      "1",
      "9",
    )

  @Test
  fun `a section of 5 or fewer grades is printed as the registrar redacts it`() {
    val rows = mutableListOf(row("1", "4.000", "100.0", i = "."))

    SmallSectionRedaction.apply(rows)

    assertThat(rows.single())
      .containsExactly(
        "1224",
        "ALS",
        "AGRICULTURAL AND APPLIED E",
        "108",
        "A A E",
        "Independent Study",
        "299",
        "080",
        "1",
        "***",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        ".",
        ".",
        ".",
        ".",
        ".",
        ".",
        ".",
        "1",
        "9",
      )
      .inOrder()
  }

  @Test
  fun `grades outside A to F are hidden too`() {
    val rows = mutableListOf(row("1", "", ".", i = "100.0"))

    SmallSectionRedaction.apply(rows)

    assertThat(rows.single()[22]).isEqualTo(".")
  }

  @Test
  fun `a section of 6 grades is left as printed`() {
    val rows = mutableListOf(row("6", "4.000", "100.0"))

    assertThat(SmallSectionRedaction.apply(rows)).isEqualTo(0)
    assertThat(rows.single()[10]).isEqualTo("100.0")
  }

  @Test
  fun `a row the registrar already redacted is left as printed`() {
    assertThat(SmallSectionRedaction.needsRedaction(row("5", "***", ""))).isFalse()
  }

  @Test
  fun `a row without a number of grades is left as printed`() {
    assertThat(SmallSectionRedaction.needsRedaction(row("", "", ""))).isFalse()
  }
}
