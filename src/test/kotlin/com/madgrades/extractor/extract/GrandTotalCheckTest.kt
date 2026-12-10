package com.madgrades.extractor.extract

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class GrandTotalCheckTest {

  /** A tabularized grade report row with a label split as Tabula splits it, and its # Grades. */
  private fun row(name: String, number: String, section: String, numGrades: String): List<String?> =
    listOf("1264", "ALS", "AGRICULTURAL", "108", "A A E", name, number, section, numGrades) +
      List(17) { "." } +
      listOf("1", "5")

  private val sections =
    listOf(row("Intro", "215", "001", "63"), row("Climate", "246", "001", "74"))

  @Test
  fun `sections that add up to the Grand Total match`() {
    val excluded = listOf(row("", "Gran", "d Total", "137"))

    assertThat(GrandTotalCheck.check(sections, excluded))
      .isEqualTo(GrandTotalCheck.Outcome.Match(137))
  }

  @Test
  fun `a missing section is a mismatch`() {
    val excluded = listOf(row("", "Gran", "d Total", "200"))

    assertThat(GrandTotalCheck.check(sections, excluded))
      .isEqualTo(GrandTotalCheck.Outcome.Mismatch(200, 137))
  }

  @Test
  fun `a Grand Total without a number can't be checked`() {
    val excluded = listOf(row("", "Gran", "d Total #", "Name?#"))

    assertThat(GrandTotalCheck.check(sections, excluded))
      .isEqualTo(GrandTotalCheck.Outcome.Unavailable)
  }

  @Test
  fun `a report without a Grand Total can't be checked`() {
    val excluded = listOf(row("Intro", "C", "ourse Total", "137"))

    assertThat(GrandTotalCheck.check(sections, excluded))
      .isEqualTo(GrandTotalCheck.Outcome.Unavailable)
  }
}
