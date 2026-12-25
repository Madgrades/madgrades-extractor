package com.madgrades.extractor.programs

import com.madgrades.extractor.catalog.CatalogLine
import com.madgrades.extractor.catalog.LineSource
import kotlin.math.abs
import kotlin.math.roundToInt

/** A table of contents line as printed, with its indent from the column's left edge in points. */
data class ProgramTocLine(val page: Int, val indent: Int, val text: String)

/**
 * A heading line as printed, set in type of [size] points: a larger heading's section holds the
 * smaller ones after it. [line] numbers the PDF's lines in reading order from 1.
 */
data class HeadingLine(
  val line: Int,
  val page: Int,
  val column: Int,
  val size: Int,
  val text: String,
)

/**
 * A line of prose as printed, such as "Complete two courses from:" above a table. [start] is
 * whether a paragraph starts with it. [name] is what the line prints in the left cell of a table
 * that names its rows, as "Literature" beside "Complete a course with the Literature designation".
 */
data class ProseLine(
  val line: Int,
  val page: Int,
  val column: Int,
  val start: Boolean,
  val text: String,
  val name: String = "",
)

/**
 * A footnote's number, set small above the line of number [of]: before the note itself when it
 * [starts][start] one, else after a word of the row, heading or sentence the note is about. That's
 * the next line, but for a number that didn't fit after its words and is printed below them. [text]
 * can hold several, as in "1, 2".
 */
data class MarkLine(
  val line: Int,
  val page: Int,
  val column: Int,
  val start: Boolean,
  val text: String,
  val of: Int = line + 1,
)

/**
 * One printed line of a `Code Title Credits` table, its words put in the cell under whose header
 * they start. [table] numbers the edition's tables from 1, [row] the table's lines from 1, and
 * [line] the PDF's lines in reading order from 1. [indent] is how far in from the column's left
 * edge it starts, in points: courses set further in than the label above them are that label's.
 * [bold] marks an area's label, and [start] a line that starts a row rather than wrapping the one
 * above.
 */
data class TableLine(
  val line: Int,
  val table: Int,
  val row: Int,
  val page: Int,
  val column: Int,
  val indent: Int,
  val bold: Boolean,
  val start: Boolean,
  val code: String,
  val title: String,
  val credits: String,
)

/**
 * What an undergraduate Guide PDF prints that the programs are read from, nothing interpreted.
 * [prose] is only that of the sections that hold a table, of the smaller sections beside them, such
 * as "ELECTIVES" after "CAPSTONE", of those under a heading for requirements, of those on the
 * grades and residence a program asks for, and of footnotes. [marks] are only those beside a line
 * kept.
 */
data class RawPrograms(
  val toc: List<ProgramTocLine>,
  val headings: List<HeadingLine>,
  val prose: List<ProseLine>,
  val tables: List<TableLine>,
  val marks: List<MarkLine> = emptyList(),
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

  /** Lines further apart than this many times their type's size are separate paragraphs. */
  private const val PARAGRAPH_GAP = 1.5f

  /** Text smaller than this share of the body's is a footnote's mark, and not a line of it. */
  private const val MARK_SCALE = 0.9f

  /** A mark is this many times its line's type size above it at most. */
  private const val MARK_GAP = 1.1f

  /** A cell's text starts this far right of the column's edge, where a paragraph's is at it. */
  private val CELL_INDENT = 0.4f..1.6f

  /** A footnote's text starts less than this far right of the edge when its number is above it. */
  private const val NOTE_INDENT = 3f

  /** In a table that names its rows, the text starts this far right of the name. */
  private val NAME_WIDTH = 52.6f..53.2f

  /** A heading over what a program asks for. */
  private val REQUIREMENTS = Regex("\\b(?:REQUIREMENTS?|CURRICULUM)\\b", RegexOption.IGNORE_CASE)

  /** A heading over what the university, a school or a degree asks for, whatever the program. */
  private val SHARED =
    Regex("\\b(?:UNIVERSITY|COLLEGE|SCHOOL|DEGREE|GENERAL)\\b", RegexOption.IGNORE_CASE)

  private val FOOTNOTES = Regex("FOOTNOTES?")

  private val MARK = Regex("""^[\d, ]+$""")

  /** A row starts at most this far left of the Code header. */
  private const val ROW_SLACK = 0.5f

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
    val prose = mutableListOf<ProseLine>()
    val tables = mutableListOf<TableLine>()
    val marks = mutableListOf<MarkLine>()
    var previous: CatalogLine? = null
    var header: Header? = null
    var table = 0
    var row = 0
    var names: Names? = null
    // Whether the line above was only the end of a long name, whose text was over.
    var nameGoesOn = false
    // The last line of prose, or a mark inside its sentence.
    var lastProse = 0
    // The last line that isn't a mark.
    var lastLine = 0
    val body = lines.groupingBy { it.size }.eachCount().maxByOrNull { it.value }?.key ?: 0f
    for ((index, line) in lines.withIndex()) {
      val number = index + 1
      val source = line.source
      // A footnote's mark set above its line is a line of its own.
      if (line.size < body * MARK_SCALE && MARK.matches(line.text)) {
        // One at the column's edge starts a footnote. Another is inside a sentence that goes on.
        val x = (line.words.firstOrNull()?.x ?: 0f) - (margins[source.column] ?: 0f)
        val below = lines.getOrNull(index + 1)
        val above = below?.source == source && below.y - line.y <= below.size * MARK_GAP
        // A wrapped one can be at the edge of a cell, but has no text beside it. Some editions set
        // a
        // note's number a line above it, both where a paragraph starts.
        val beside = (below?.words?.firstOrNull()?.x ?: 0f) - (margins[below?.source?.column] ?: 0f)
        val start =
          above && x <= CELL_INDENT.endInclusive ||
            below != null &&
              !below.heading &&
              x < CELL_INDENT.start &&
              beside !in CELL_INDENT &&
              beside < NOTE_INDENT
        if (lastProse == number - 1 && !start) lastProse = number
        val of = if (start || above || lastLine == 0) number + 1 else lastLine
        marks += MarkLine(number, source.page, source.column, start, line.text, of)
        // A table's notes are after it.
        if (start) header = null
        continue
      }
      lastLine = number
      if (source.page in tocPages) {
        val edge = left[source.page to source.column] ?: 0f
        if (!line.heading) {
          val indent = ((line.words.firstOrNull()?.x ?: edge) - edge).toInt()
          toc += ProgramTocLine(source.page, indent, line.text)
        }
        continue
      }
      if (line.heading) {
        headings +=
          HeadingLine(number, source.page, source.column, line.size.roundToInt(), line.text)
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
            words[code].x - edge,
            words[code + 1].x - edge,
            if (columns == 3) words[code + 2].x - edge else Float.MAX_VALUE,
          )
        continue
      }
      val open = header
      val above = previous
      previous = line
      if (open == null) {
        val named = names != null
        names = Names.of(line, edge) ?: names?.takeIf { it.goesOn(line) }
        val (name, text) = names?.cells(line) ?: ("" to line.text)
        val start =
          lastProse != number - 1 ||
            above == null ||
            startsParagraph(above, line) ||
            named && names == null ||
            nameGoesOn && name.isNotEmpty() && text.isNotEmpty()
        nameGoesOn = name.isNotEmpty() && text.isEmpty()
        prose += ProseLine(number, source.page, source.column, start, text, name)
        lastProse = number
        continue
      }
      val cells = listOf(StringBuilder(), StringBuilder(), StringBuilder())
      // Rows start no further left than the Code header; a paragraph after the table does.
      val outside = words.isNotEmpty() && words.first().x - edge < open.code - ROW_SLACK
      var paragraph = outside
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
        if (cell == 2 && last == 1 && word.x - words[i - 1].end < CELL_GAP) paragraph = true
        last = cell
        if (cells[cell].isNotEmpty()) cells[cell].append(' ')
        cells[cell].append(word.text)
      }
      // A long title can run past the Credits header's edge, as "1899" in "...Experience Since
      // 1899"
      // does: what one word, or any number on a course's row, prints there is the title's.
      val runOn = cells[2].toString()
      val course = CourseRow.starts("${cells[0]}", "${cells[1]}")
      if (paragraph && !outside && (course || ' ' !in runOn) && !CREDITS.matches(runOn)) {
        cells[1].append(' ').append(runOn)
        cells[2].clear()
        paragraph = false
      }
      // A label's long sentence can fill its lines to the edge too, set no further apart than they
      // are.
      if (paragraph && !outside && row > 0 && above?.source == source && !apart(above, line)) {
        cells[1].append(' ').append(runOn)
        cells[2].clear()
        paragraph = false
      }
      if (paragraph) {
        header = null
        prose += ProseLine(number, source.page, source.column, true, line.text)
        names = null
        lastProse = number
        continue
      }
      val (code, title, credits) = cells
      row++
      tables +=
        TableLine(
          number,
          table,
          row,
          source.page,
          source.column,
          (words.first().x - edge).roundToInt(),
          line.bold,
          row == 1 || above == null || startsRow(above, line, "$code"),
          "$code",
          "$title",
          "$credits",
        )
      if (line.text.startsWith("Total Credits")) header = null
    }
    val beside = besideTables(prose, headings, tables)
    return RawPrograms(toc, headings, beside, tables, marks)
  }

  private fun apart(above: CatalogLine, line: CatalogLine) =
    line.y - above.y > line.size * PARAGRAPH_GAP

  /**
   * Whether [line] starts a paragraph after [above]: it's set apart, or, at the top of another
   * column, [above] ended its sentence.
   */
  private fun startsParagraph(above: CatalogLine, line: CatalogLine) =
    if (above.source == line.source) apart(above, line)
    else above.text.trimEnd().lastOrNull()?.let { it in ".:;!?" } != false

  /**
   * Whether [line] starts a table row after [above]: it's set apart, or, at the top of another
   * column, it starts in the [code] cell and not mid-sentence.
   */
  private fun startsRow(above: CatalogLine, line: CatalogLine, code: String) =
    if (above.source == line.source) apart(above, line)
    else code.isNotEmpty() && (!code.first().isLowerCase() || code.startsWith("or "))

  /**
   * The lines of [prose] in a section that also holds a table, such as "Complete courses from two
   * of these areas:" above headings with a table each, or in one without a table that is part of a
   * section that holds one, such as "ELECTIVES" under "REQUIREMENTS FOR THE MAJOR", or under a
   * heading for requirements, such as "RELATED COURSE REQUIREMENTS", that isn't about the
   * university's or a degree's, or in one that [asks for grades][ProgramParser.asksForGrades] or
   * holds footnotes. A section ends at the next heading of its size or larger.
   */
  private fun besideTables(
    prose: List<ProseLine>,
    headings: List<HeadingLine>,
    tables: List<TableLine>,
  ): List<ProseLine> {
    val starts = tables.filter { it.row == 1 }.map { it.line }
    fun holdsTable(own: HeadingLine): Boolean {
      val end = headings.firstOrNull { it.line > own.line && it.size >= own.size }?.line
      return starts.any { it > own.line && (end == null || it < end) }
    }
    // Each line of a wrapped heading is one here: "RELATED COURSE" over "REQUIREMENTS".
    val byLine = headings.associateBy { it.line }
    fun whole(heading: HeadingLine) =
      generateSequence(heading) { byLine[it.line - 1]?.takeIf { up -> up.size == it.size } }
        .toList()
        .reversed()
        .joinToString(" ") { it.text }
    fun overRequirements(above: HeadingLine): Boolean {
      val text = whole(above)
      return REQUIREMENTS.containsMatchIn(text) && !SHARED.containsMatchIn(text)
    }
    return prose.filter { line ->
      val own = headings.lastOrNull { it.line < line.line } ?: return@filter false
      val above = headings.lastOrNull { it.line < own.line && it.size > own.size }
      holdsTable(own) ||
        FOOTNOTES.matches(own.text) ||
        ProgramParser.asksForGrades(whole(own), above?.let(::whole)) ||
        own.size <= PART_SIZE &&
          (above?.let(::holdsTable) == true || above?.let(::overRequirements) == true)
    }
  }

  /** The Guide sets the headings of a section's parts in type of at most this many points. */
  private const val PART_SIZE = 12

  /** A credits cell's text, such as `3` or `1-6`. */
  private val CREDITS = Regex("""^\d{1,2}(?:-\d{1,2})?$""")

  /**
   * The cells of a table that names its rows, on [page] and [column]: the row's name at [name], and
   * its text at [text].
   */
  private data class Names(val source: LineSource, val name: Float, val text: Float) {
    /** Whether [line] is one of the table's too, not a paragraph or a caption after it. */
    fun goesOn(line: CatalogLine): Boolean {
      val x = line.words.firstOrNull()?.x ?: return false
      return line.source == source && (abs(x - name) < ROW_SLACK || x > text - ROW_SLACK)
    }

    fun cells(line: CatalogLine): Pair<String, String> {
      val (left, right) = line.words.partition { it.x < text - ROW_SLACK }
      return left.joinToString(" ") { it.text } to right.joinToString(" ") { it.text }
    }

    companion object {
      fun of(line: CatalogLine, edge: Float): Names? {
        val first = line.words.firstOrNull() ?: return null
        val name = first.x
        if (!first.text.first().isLetter()) return null
        if (name - edge !in CELL_INDENT) return null
        val text = line.words.firstOrNull { it.x - name in NAME_WIDTH }?.x ?: return null
        return Names(line.source, name, text)
      }
    }
  }

  private data class Header(val code: Float, val title: Float, val credits: Float)
}
