package com.madgrades.extractor.catalog

import java.io.File
import java.io.IOException
import java.io.StringWriter
import kotlin.math.abs
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition

/**
 * Where a line sits in the PDF: its 1-based page and column (0 for full width, 1 left, 2 right).
 */
data class LineSource(val page: Int, val column: Int)

/** A word of a line and where it starts and ends across the page, in points. */
data class Word(val text: String, val x: Float, val end: Float)

/**
 * One line of a catalog PDF in reading order. [heading] marks text set larger than the page's body
 * text, such as a subject's name where its courses start. [words] places the line's words, for
 * reading tables by column. [size] is its largest type in points, [bold] whether it starts in a
 * bold font and [y] its baseline from the page's top.
 */
data class CatalogLine(
  val text: String,
  val source: LineSource,
  val heading: Boolean = false,
  val words: List<Word> = emptyList(),
  val size: Float = 0f,
  val bold: Boolean = false,
  val y: Float = 0f,
)

/** Reads a CourseLeaf catalog PDF as lines in reading order, a column at a time. */
object CatalogText {
  /** Below this, two runs of text on a line are separate words, not separate columns. */
  private const val MIN_COLUMN_GAP = 6f

  /** At most this many lines run across the gutter of a page of two columns. */
  private const val MAX_OVERRUNS = 4

  /** Glyphs whose baselines differ by at most this share a line. */
  private const val LINE_Y_TOLERANCE = 1.5f

  /** A line set at least this much larger than the page's body text is a heading. */
  private const val HEADING_SCALE = 1.25f

  /**
   * Reads [pdf]. [firstPage] is the printed number of its first page, for a few pages cut from an
   * edition: the running header is found by its page number. Without [columns], each page is read
   * as one column, as for a table across the page.
   */
  @Throws(IOException::class)
  fun read(pdf: File, firstPage: Int = 1, columns: Boolean = true): List<CatalogLine> =
    PDDocument.load(pdf).use { document ->
      val stripper = ColumnStripper(firstPage - 1, columns)
      stripper.getText(document)
      stripper.lines
    }

  /** A glyph reduced to what the layout needs. */
  internal data class Glyph(
    val text: String,
    val x: Float,
    val width: Float,
    val y: Float,
    val size: Float,
    val spaceWidth: Float,
    val bold: Boolean = false,
  )

  /**
   * Lays one page out: drops the running header (the top line, which carries the page number),
   * splits the rest at the widest empty vertical band near the middle, if there is one, then reads
   * the left column and then the right.
   */
  internal fun layOut(
    page: Int,
    glyphs: List<Glyph>,
    pageWidth: Float,
    split: Boolean = true,
  ): List<CatalogLine> {
    val visible = glyphs.filter { it.text.isNotBlank() }
    if (visible.isEmpty()) return emptyList()
    val body = dropRunningHeader(page, visible)
    if (body.isEmpty()) return emptyList()
    val bodySize = body.map { it.size }.sorted()[body.size / 2]
    val at = if (split) columnSplit(body, pageWidth) else null
    val overrun = if (split && at == null) overrunColumns(body, pageWidth) else null
    val columns =
      if (overrun != null) overrun
      else if (at == null) listOf(0 to body)
      else
        listOf(
          1 to body.filter { it.x + it.width / 2 < at },
          2 to body.filter { it.x + it.width / 2 >= at },
        )
    return columns.flatMap { (column, columnGlyphs) ->
      lines(columnGlyphs).map { line ->
        CatalogLine(
          text = lineText(line),
          source = LineSource(page, column),
          heading = line.maxOf { it.size } >= bodySize * HEADING_SCALE,
          words = words(line),
          size = line.maxOf { it.size },
          bold = line.first().bold,
          y = line.first().y,
        )
      }
    }
  }

  /** The running header is the page's top line when it starts or ends with the page number. */
  private fun dropRunningHeader(page: Int, glyphs: List<Glyph>): List<Glyph> {
    val top = lines(glyphs).first()
    val words = lineText(top).split(' ')
    return if (words.first() == page.toString() || words.last() == page.toString()) {
      glyphs - top.toSet()
    } else {
      glyphs
    }
  }

  /**
   * Finds the x of the band in the middle half of the page that no glyph touches, at least
   * [MIN_COLUMN_GAP] wide, nearest the page's center, where a two-column page's gutter is. A wide
   * table's cells can leave a wider gap inside a column than the gutter, and its credits can reach
   * just past the center. A page with one column has none.
   */
  internal fun columnSplit(glyphs: List<Glyph>, pageWidth: Float): Float? {
    val width = pageWidth.toInt() + 1
    val covered = BooleanArray(width)
    for (glyph in glyphs) {
      val from = glyph.x.toInt().coerceIn(0, width - 1)
      val to = (glyph.x + glyph.width).toInt().coerceIn(0, width - 1)
      for (x in from..to) covered[x] = true
    }
    val low = (pageWidth * 0.25f).toInt()
    val high = (pageWidth * 0.75f).toInt()
    val bands = mutableListOf<IntRange>()
    var start = -1
    for (x in low..high) {
      if (!covered[x] && start < 0) start = x
      if ((covered[x] || x == high) && start >= 0) {
        val end = if (covered[x]) x - 1 else x
        if (end - start + 1 >= MIN_COLUMN_GAP) bands += start..end
        start = -1
      }
    }
    val center = (pageWidth / 2).toInt()
    val best =
      bands.minWithOrNull(
        compareBy({ maxOf(it.first - center, center - it.last, 0) }, { it.first - it.last })
      )
    // Text must sit on both sides, or the band is just the right margin of a short page.
    return best
      ?.let { (it.first + it.last) / 2f }
      ?.takeIf { split -> glyphs.any { it.x > split } && glyphs.any { it.x + it.width < split } }
  }

  /**
   * The two columns of a page whose gutter a few lines run across, such as a web address too long
   * to wrap: the split is found without those lines, and each goes whole to the column it starts
   * in. Null when more than [MAX_OVERRUNS] do, as on a page of one column.
   */
  private fun overrunColumns(glyphs: List<Glyph>, pageWidth: Float): List<Pair<Int, List<Glyph>>>? {
    // Glyphs come in the order they're drawn, so a run is one column's even where it's drawn over
    // the other's text.
    val runs = mutableListOf<MutableList<Glyph>>()
    for (glyph in glyphs) {
      val last = runs.lastOrNull()?.last()
      val gap = if (last == null) 0f else glyph.x - (last.x + last.width)
      if (last != null && abs(last.y - glyph.y) <= LINE_Y_TOLERANCE && gap in -1f..MIN_COLUMN_GAP)
        runs.last() += glyph
      else runs += mutableListOf(glyph)
    }
    val (across, within) =
      runs.partition { run ->
        run.first().x < pageWidth / 2 && run.last().let { it.x + it.width } > pageWidth / 2
      }
    if (across.size !in 1..MAX_OVERRUNS) return null
    val at = columnSplit(within.flatten(), pageWidth) ?: return null
    val (left, right) = (within + across).partition { run -> run.first().x < at }
    return listOf(1 to left.flatten(), 2 to right.flatten())
  }

  /** Groups glyphs into lines by baseline, top to bottom, each sorted left to right. */
  private fun lines(glyphs: List<Glyph>): List<List<Glyph>> {
    val lines = mutableListOf<MutableList<Glyph>>()
    val baselines = mutableListOf<Float>()
    for (glyph in glyphs.sortedWith(compareBy({ it.y }, { it.x }))) {
      val index = baselines.indexOfFirst { abs(it - glyph.y) <= LINE_Y_TOLERANCE }
      if (index < 0) {
        lines.add(mutableListOf(glyph))
        baselines.add(glyph.y)
      } else {
        lines[index].add(glyph)
      }
    }
    return lines.map { line -> line.sortedBy { it.x } }
  }

  /** Splits a line's glyphs into words where [lineText] would put a space. */
  private fun words(line: List<Glyph>): List<Word> {
    val words = mutableListOf<Word>()
    var text = StringBuilder()
    var start = Float.NaN
    var end = Float.NaN
    for (glyph in line) {
      val gap = glyph.x - end
      if (!end.isNaN() && (gap > glyph.spaceWidth / 3 || glyph.text.isBlank())) {
        if (text.isNotBlank()) words += Word(text.toString().trim(), start, end)
        text = StringBuilder()
        start = Float.NaN
      }
      if (glyph.text.isNotBlank()) {
        if (start.isNaN()) start = glyph.x
        text.append(glyph.text)
      }
      end = glyph.x + glyph.width
    }
    if (text.isNotBlank()) words += Word(text.toString().trim(), start, end)
    return words
  }

  /** Joins a line's glyphs, adding a space wherever the gap is wider than a third of a space. */
  private fun lineText(line: List<Glyph>): String {
    val text = StringBuilder()
    var end = Float.NaN
    for (glyph in line) {
      val gap = glyph.x - end
      if (!end.isNaN() && gap > glyph.spaceWidth / 3 && !text.endsWith(' ')) text.append(' ')
      text.append(glyph.text)
      end = glyph.x + glyph.width
    }
    return text.toString().replace(Regex("\\s+"), " ").trim()
  }

  private class ColumnStripper(private val pageOffset: Int, private val split: Boolean) :
    PDFTextStripper() {
    val lines = mutableListOf<CatalogLine>()

    init {
      sortByPosition = false
    }

    override fun writePage() {
      val glyphs =
        charactersByArticle.flatten().map { position: TextPosition ->
          Glyph(
            text = position.unicode ?: "",
            x = position.xDirAdj,
            width = position.widthDirAdj,
            y = position.yDirAdj,
            size = position.fontSizeInPt,
            spaceWidth = position.widthOfSpace.takeIf { it > 0 && !it.isNaN() } ?: 2f,
            bold = position.font?.name.orEmpty().contains("Bold"),
          )
        }
      lines += layOut(currentPageNo + pageOffset, glyphs, currentPage.mediaBox.width, split)
    }

    override fun getText(doc: PDDocument): String {
      writeText(doc, StringWriter())
      return ""
    }
  }
}
