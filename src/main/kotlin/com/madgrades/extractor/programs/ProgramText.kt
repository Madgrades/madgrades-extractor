package com.madgrades.extractor.programs

import com.madgrades.extractor.catalog.CatalogLine

/** A table of contents line as printed, with its indent from the column's left edge in points. */
data class ProgramTocLine(val page: Int, val indent: Int, val text: String)

/** A heading line as printed. [line] numbers the PDF's lines in reading order from 1. */
data class HeadingLine(val line: Int, val page: Int, val column: Int, val text: String)

/**
 * One printed line of a `Code Title Credits` table, its words put in the cell under whose header
 * they start. [table] numbers the edition's tables from 1, [row] the table's lines from 1, and
 * [line] the PDF's lines in reading order from 1.
 */
data class TableLine(
  val line: Int,
  val table: Int,
  val row: Int,
  val page: Int,
  val column: Int,
  val code: String,
  val title: String,
  val credits: String,
)

/** What an undergraduate Guide PDF prints that the programs are read from, nothing interpreted. */
data class RawPrograms(
  val toc: List<ProgramTocLine>,
  val headings: List<HeadingLine>,
  val tables: List<TableLine>,
)

/**
 * Finds the table of contents, the headings and the requirement tables in an undergraduate Guide's
 * lines. A table starts at a `Code Title Credits` or `Code Title` header and runs, across columns
 * and pages, to its `Total Credits` line, the next heading or a paragraph's line.
 */
object ProgramText {
  private val LEADER = Regex("""\.{4,}\s*\d+$""")

  /** A credits cell starts this far left of its header at most, since CourseLeaf centers it. */
  private const val CREDITS_SLACK = 12f

  /** Cells of a table row are at least this far apart; words of a sentence are closer. */
  private const val CELL_GAP = 4f

  /** A title starts at most this far left of its header. */
  private const val TITLE_SLACK = 2f

  fun read(lines: List<CatalogLine>): RawPrograms {
    val left = HashMap<Pair<Int, Int>, Float>()
    for (line in lines) {
      val x = line.words.firstOrNull()?.x ?: continue
      val key = line.source.page to line.source.column
      left[key] = minOf(left[key] ?: x, x)
    }
    // CourseLeaf sets every page's columns at the same x, so a column's left edge is where most
    // pages' leftmost lines in it start. A page with no line at the edge, only indented table rows,
    // or with a stray cell left of it, would shift every cell of a table continued from the column
    // before.
    val margins =
      left.entries.groupBy({ it.key.second }, { it.value }).mapValues { (_, edges) ->
        edges.groupingBy { it }.eachCount().maxWith(compareBy({ it.value }, { -it.key })).key
      }
    // The contents are the first run of pages mostly of dotted leaders; the index at the back is
    // another.
    val pages = lines.groupBy { it.source.page }
    val leaders = pages.filter { (_, page) ->
      page.count { LEADER.containsMatchIn(it.text) } * 2 >= page.size
    }
    val first = leaders.keys.minOrNull()
    val tocPages = generateSequence(first) { it + 1 }.takeWhile { it in leaders }.toSet()
    val toc = mutableListOf<ProgramTocLine>()
    val headings = mutableListOf<HeadingLine>()
    val tables = mutableListOf<TableLine>()
    var header: Header? = null
    var table = 0
    var row = 0
    for ((index, line) in lines.withIndex()) {
      val number = index + 1
      val source = line.source
      if (source.page in tocPages) {
        val edge = left[source.page to source.column] ?: 0f
        if (!line.heading) {
          val indent = ((line.words.firstOrNull()?.x ?: edge) - edge).toInt()
          toc += ProgramTocLine(source.page, indent, line.text)
        }
        continue
      }
      if (line.heading) {
        headings += HeadingLine(number, source.page, source.column, line.text)
        header = null
        continue
      }
      val edge = margins[source.column] ?: 0f
      val words = line.words
      val texts = words.map { it.text }
      val columns =
        when {
          texts.takeLast(3) == listOf("Code", "Title", "Credits") -> 3
          texts == listOf("Code", "Title") -> 2
          else -> 0
        }
      if (columns > 0) {
        if (header == null) {
          table++
          row = 0
        }
        val code = words.size - columns
        header =
          Header(
            words[code + 1].x - edge,
            if (columns == 3) words[code + 2].x - edge else Float.MAX_VALUE,
          )
        continue
      }
      val open = header ?: continue
      val cells = listOf(StringBuilder(), StringBuilder(), StringBuilder())
      var prose = false
      var last = -1
      for ((i, word) in words.withIndex()) {
        val x = word.x - edge
        val cell =
          when {
            x >= open.credits - CREDITS_SLACK && x > open.title -> 2
            x >= open.title - TITLE_SLACK -> 1
            else -> 0
          }
        // Text running on into the credits cell at a word's spacing is a paragraph after the table.
        if (cell == 2 && last == 1 && word.x - words[i - 1].end < CELL_GAP) prose = true
        last = cell
        if (cells[cell].isNotEmpty()) cells[cell].append(' ')
        cells[cell].append(word.text)
      }
      // A long title's last word can run past the Credits header's edge, as "1899" in
      // "...Experience
      // Since 1899" does; one such word is the title's, not a paragraph.
      val runOn = cells[2].toString()
      if (prose && ' ' !in runOn && !CREDITS.matches(runOn)) {
        cells[1].append(' ').append(runOn)
        cells[2].clear()
        prose = false
      }
      if (prose) {
        header = null
        continue
      }
      val (code, title, credits) = cells
      row++
      tables +=
        TableLine(number, table, row, source.page, source.column, "$code", "$title", "$credits")
      if (line.text.startsWith("Total Credits")) header = null
    }
    return RawPrograms(toc, headings, tables)
  }

  /** A credits cell's text, such as `3` or `1-6`. */
  private val CREDITS = Regex("""^\d{1,2}(?:-\d{1,2})?$""")

  private data class Header(val title: Float, val credits: Float)
}
