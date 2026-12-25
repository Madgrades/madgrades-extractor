package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.catalog.CatalogLine
import com.madgrades.extractor.catalog.LineSource
import com.madgrades.extractor.catalog.Word
import org.junit.jupiter.api.Test

class ProgramTextTest {
  /** A line of words, each a (text, x) pair set 5 points a letter wide. */
  private fun line(page: Int, vararg words: Pair<String, Float>) =
    CatalogLine(
      words.joinToString(" ") { it.first },
      LineSource(page, 1),
      words = words.map { (text, x) -> Word(text, x, x + text.length * 5f) },
    )

  private fun cells(lines: List<CatalogLine>) =
    ProgramText.read(lines).tables.map { listOf(it.code, it.title, it.credits) }

  @Test
  fun `places a continued table's cells from the column's usual edge`() {
    // Page 2 holds only rows indented 11 points, so its own leftmost line isn't the column's edge.
    val lines =
      listOf(
        line(1, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        line(1, "MATH" to 36f, "221" to 62f, "Calculus" to 120f, "5" to 545f),
        line(2, "or" to 47f, "MATH" to 59f, "222" to 85f, "Calculus" to 131f, "4" to 556f),
        line(3, "Prose" to 36f),
      )
    assertThat(cells(lines))
      .containsExactly(
        listOf("MATH 221", "Calculus", "5"),
        listOf("or MATH 222", "Calculus", "4"),
        listOf("Prose", "", ""),
      )
      .inOrder()
  }

  @Test
  fun `keeps a title's last word that runs past the Credits header`() {
    val lines =
      listOf(
        line(1, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        line(
          1,
          "HISTORY" to 36f,
          "345" to 76f,
          "Experience" to 120f,
          "Since" to 504f,
          "1899" to 531f,
        ),
        line(1, "HISTORY" to 36f, "346" to 76f, "Later" to 120f, "3" to 545f),
      )
    assertThat(cells(lines))
      .containsExactly(
        listOf("HISTORY 345", "Experience Since 1899", ""),
        listOf("HISTORY 346", "Later", "3"),
      )
      .inOrder()
  }

  @Test
  fun `keeps an alternative whose long title runs past the Credits header in its table`() {
    val lines =
      listOf(
        line(1, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        line(
          1,
          "or" to 47f,
          "LAND" to 59f,
          "ARC/" to 85f,
          "Urbanism:" to 120f,
          "Engagement" to 477f,
          "in" to 529f,
          "the" to 543f,
        ),
        line(1, "CHICLA" to 59f, "475" to 95f, "City" to 120f),
      )
    assertThat(cells(lines))
      .containsExactly(
        listOf("or LAND ARC/", "Urbanism: Engagement in the", ""),
        listOf("CHICLA 475", "City", ""),
      )
      .inOrder()
  }

  @Test
  fun `keeps the prose of a part with no table beside one that has it`() {
    fun heading(size: Float, text: String) = line(1, text to 36f).copy(size = size, heading = true)
    val lines =
      listOf(
        heading(16f, "REQUIREMENTS"),
        heading(12f, "CORE"),
        line(1, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        line(1, "MATH" to 36f, "221" to 62f, "Calculus" to 120f, "5" to 545f),
        heading(12f, "ELECTIVES"),
        line(1, "Six more credits." to 36f),
        heading(16f, "CAREERS"),
        line(1, "Many jobs." to 36f),
        heading(12f, "ADVISING"),
        line(1, "See an advisor." to 36f),
      )
    assertThat(ProgramText.read(lines).prose.map { it.text }).containsExactly("Six more credits.")
  }
}
