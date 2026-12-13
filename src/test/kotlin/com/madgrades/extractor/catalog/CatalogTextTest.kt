package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CatalogTextTest {
  private fun glyph(x: Float, end: Float) = CatalogText.Glyph("x", x, end - x, 100f, 9f, 2.5f)

  @Test
  fun `splits columns at the gutter nearest the page's center, not the widest gap`() {
    // A wide table's title and credits cells leave 90 points between them, wider than the 20-point
    // gutter at the center.
    val glyphs = listOf(glyph(40f, 160f), glyph(250f, 296f), glyph(316f, 420f), glyph(430f, 570f))
    assertThat(CatalogText.columnSplit(glyphs, 612f)).isEqualTo(306f)
  }

  @Test
  fun `finds no split on a page of one column`() {
    assertThat(CatalogText.columnSplit(listOf(glyph(40f, 570f)), 612f)).isNull()
  }
}
