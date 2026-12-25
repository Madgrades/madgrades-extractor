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

  @Test
  fun `reads the row names of a table apart from its text`() {
    fun heading(size: Float, text: String) = line(1, text to 36f).copy(size = size, heading = true)
    fun at(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 8f)
    val lines =
      listOf(
        heading(16f, "MAJOR REQUIREMENTS"),
        heading(12f, "Science"),
        at(100f, "Complete" to 36f, "9" to 80f, "credits." to 90f),
        at(120f, "Physical" to 37f, "Complete" to 89.9f, "one" to 135f),
        at(130f, "Science" to 37f, "course." to 89.9f),
        at(150f, "Any" to 36f, "other." to 89.9f),
      )
    assertThat(ProgramText.read(lines).prose.map { Triple(it.start, it.name, it.text) })
      .containsExactly(
        Triple(true, "", "Complete 9 credits."),
        Triple(true, "Physical", "Complete one"),
        Triple(false, "Science", "course."),
        Triple(true, "", "Any other."),
      )
      .inOrder()
  }

  @Test
  fun `a name longer than its text ends before the next row and the table`() {
    fun at(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 8f)
    val lines =
      listOf(
        line(1, "MAJOR REQUIREMENTS" to 36f).copy(size = 16f, heading = true),
        line(1, "Culture" to 36f).copy(size = 12f, heading = true),
        at(100f, "European" to 37f, "Complete" to 89.9f, "one." to 135f),
        at(110f, "History" to 37f),
        at(120f, "Global" to 37f, "Complete" to 89.9f, "two." to 135f),
        at(130f, "Fine Arts Courses" to 36f),
      )
    assertThat(ProgramText.read(lines).prose.map { Triple(it.start, it.name, it.text) })
      .containsExactly(
        Triple(true, "European", "Complete one."),
        Triple(false, "History", ""),
        Triple(true, "Global", "Complete two."),
        Triple(true, "", "Fine Arts Courses"),
      )
      .inOrder()
  }

  @Test
  fun `a sentence goes on after a footnote's mark inside it`() {
    fun at(y: Float, x: Float, text: String) = line(1, text to x).copy(y = y, size = 8f)
    val mark = line(1, "1" to 200f).copy(y = 108f, size = 6f)
    fun starts(x: Float) =
      ProgramText.read(
          listOf(
            line(1, "MAJOR REQUIREMENTS" to 36f).copy(size = 16f, heading = true),
            line(1, "CORE" to 36f).copy(size = 12f, heading = true),
            at(100f, 36f, "Students may use courses to meet"),
            mark.copy(words = listOf(Word("1", x, x + 4f))),
            at(110f, 36f, "the requirements."),
            at(120f, 36f, "All of them."),
          )
        )
        .prose
        .map { it.start }
    assertThat(starts(200f)).containsExactly(true, false, false).inOrder()
    assertThat(starts(36f)).containsExactly(true, true, false).inOrder()
  }

  @Test
  fun `keeps a label's line that fills the table's width in its table`() {
    fun set(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 9f)
    val lines =
      listOf(
        set(0f, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        set(20f, "Select" to 36f, "6" to 120f, "credits" to 127f),
        set(30f, "Topics" to 36f, "in" to 120f, "dance" to 522f, "courses" to 549f, "do" to 586f),
        set(50f, "Prose" to 36f, "after" to 120f, "dance" to 522f, "courses" to 549f, "do" to 586f),
      )
    // The last line is set apart, so it is a paragraph after the table.
    assertThat(ProgramText.read(lines).tables.map { it.title })
      .containsExactly("6 credits", "in dance courses do")
      .inOrder()
  }

  @Test
  fun `keeps the marks of footnotes, which end a table`() {
    fun at(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 8f)
    fun mark(y: Float, x: Float) = line(1, "1" to x).copy(y = y, size = 6f)
    val lines =
      listOf(
        line(1, "MATHEMATICS" to 36f).copy(size = 14f, heading = true),
        at(20f, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        mark(36f, 180f),
        at(40f, "MATH 221" to 37f, "Calculus" to 120f, "5" to 545f),
        mark(56f, 36f),
        at(60f, "A" to 44f, "grade" to 50f, "of" to 120f, "C" to 130f),
        line(1, "CAREERS" to 36f).copy(size = 14f, heading = true),
        mark(76f, 100f),
        at(80f, "Many jobs." to 36f),
        line(1, "FOOTNOTES" to 36f).copy(size = 14f, heading = true),
        at(100f, "Offered in the fall." to 44f),
      )
    val raw = ProgramText.read(lines)
    assertThat(raw.tables.map { it.title }).containsExactly("Calculus")
    assertThat(raw.prose.map { it.text })
      .containsExactly("A grade of C", "Offered in the fall.")
      .inOrder()
    assertThat(raw.marks.map { Triple(it.line, it.start, it.text) })
      .containsExactly(Triple(3, false, "1"), Triple(5, true, "1"), Triple(8, false, "1"))
      .inOrder()
  }

  @Test
  fun `a mark that didn't fit after its row's words is that row's`() {
    fun at(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 8f)
    fun mark(y: Float, x: Float, text: String = "1") = line(1, text to x).copy(y = y, size = 6f)
    val lines =
      listOf(
        line(1, "MATHEMATICS" to 36f).copy(size = 14f, heading = true),
        at(20f, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        at(33f, "MATH 221" to 37f, "Calculus" to 120f, "5" to 545f),
        mark(40f, 120f),
        at(57f, "MATH 222" to 37f, "Calculus 2" to 120f, "4" to 545f),
        mark(66f, 180f, "2"),
        at(70f, "MATH 234" to 37f, "Calculus 3" to 120f, "4" to 545f),
        mark(77f, 37f, "3"),
        at(94f, "MATH 319" to 37f, "Equations" to 120f, "3" to 545f),
        // An older edition prints a note's number a point right of the column's edge.
        mark(116f, 37f),
        at(120f, "A" to 44f, "grade" to 50f, "of" to 120f, "C" to 130f),
      )
    val raw = ProgramText.read(lines)
    assertThat(raw.marks.map { Triple(it.line, it.start, it.of) })
      .containsExactly(
        Triple(4, false, 3),
        Triple(6, false, 7),
        Triple(8, false, 7),
        Triple(10, true, 11),
      )
      .inOrder()
    assertThat(raw.tables.map { it.line }).containsExactly(3, 5, 7, 9).inOrder()
  }

  @Test
  fun `a footnote's number can be set a line above it`() {
    fun at(y: Float, vararg words: Pair<String, Float>) = line(1, *words).copy(y = y, size = 8f)
    fun mark(y: Float, x: Float) = line(1, "1" to x).copy(y = y, size = 6f)
    val lines =
      listOf(
        line(1, "MATHEMATICS" to 36f).copy(size = 14f, heading = true),
        at(20f, "Code" to 36f, "Title" to 120f, "Credits" to 540f),
        at(33f, "MATH 221" to 37f, "Calculus" to 120f, "5" to 545f),
        mark(53f, 36f),
        at(67f, "Maximum of 3 credits." to 37.9f),
      )
    val raw = ProgramText.read(lines)
    assertThat(raw.marks.map { Triple(it.line, it.start, it.of) })
      .containsExactly(Triple(4, true, 5))
    assertThat(raw.prose.map { it.text }).containsExactly("Maximum of 3 credits.")
  }
}
