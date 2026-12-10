package com.madgrades.extractor.extract.report

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ReportTest {

  @Test
  fun `term 1032 PDGR emits S and U headers instead of S-SD and U-UD`() {
    val headers = Report(1032, ReportCategory.PDGR).headers

    assertThat(headers).contains("S")
    assertThat(headers).contains("U")
    assertThat(headers).doesNotContain("S/SD")
    assertThat(headers).doesNotContain("U/UD")
    assertThat(headers.count { it == "N" }).isEqualTo(2)
  }

  @Test
  fun `term 1204 PDGR emits S-SD and U-UD headers`() {
    val headers = Report(1204, ReportCategory.PDGR).headers

    assertThat(headers).contains("S/SD")
    assertThat(headers).contains("U/UD")
  }
}
