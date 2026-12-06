package com.madgrades.extractor.extract.pdf

import com.madgrades.extractor.extract.tables.javaTrim
import java.io.IOException
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition

/**
 * An AI-written implementation that extracts PDF text similarly to PDFBox's PDFTextStripper but
 * uses stricter Y-position-based line grouping. Constants were manually tweaked until extractor
 * results were unchanged after switching to using this stripper.
 *
 * <p>This keeps PDFBox's normal TextPosition processing, including font decoding, duplicate
 * overlapping text suppression, diacritic merging, and article/bead handling. Only the final line
 * reconstruction step is replaced.
 */
class PositionBasedTextStripper @Throws(IOException::class) constructor() : PDFTextStripper() {

  private companion object {
    /*
     * PDFBox's default line grouping treats vertically overlapping bounding boxes
     * as the same line. These reports sometimes contain separate logical lines
     * whose bounding boxes overlap, so we instead group by baseline Y position.
     *
     * The problematic DIR metadata observed so far differs by about 1.90 points,
     * so 1.00 should split those lines while still allowing small glyph-level
     * baseline variation within ordinary text.
     */
    const val LINE_Y_TOLERANCE = 1.5f

    const val END_OF_LAST_TEXT_X_RESET_VALUE = -1f
    const val EXPECTED_START_OF_NEXT_WORD_X_RESET_VALUE = -Float.MAX_VALUE
    const val LAST_WORD_SPACING_RESET_VALUE = -1f
  }

  /**
   * Replacement for PDFTextStripper.writePage().
   *
   * <p>This method intentionally keeps the same high-level shape as PDFBox: page start, article
   * start, sorted text positions, line writing, article end, page end.
   *
   * <p>The key difference is line grouping. PDFBox groups text into the same line when bounding
   * boxes overlap vertically. This implementation groups text into the same line only when baseline
   * Y values are close enough.
   */
  @Throws(IOException::class)
  override fun writePage() {
    val output = getOutput()

    output.write(getPageStart())

    for (textList in getCharactersByArticle()) {
      output.write(getArticleStart())

      val positions: MutableList<TextPosition> = ArrayList(textList)

      if (getSortByPosition()) {
        positions.sortWith(compareBy<TextPosition>({ it.yDirAdj }, { it.xDirAdj }))
      }

      val lines = splitIntoLines(positions)

      for (line in lines) {
        line.sortByX()
      }

      for (i in lines.indices) {
        val lineText: String? = buildLineText(lines[i].positions())

        if (lineText == null || lineText.javaTrim().isEmpty()) {
          continue
        }

        output.write(lineText)

        if (i < lines.size - 1) {
          output.write(getLineSeparator())
        }
      }

      output.write(getArticleEnd())
    }

    output.write(getPageEnd())
  }

  private fun splitIntoLines(positions: List<TextPosition>): List<Line> {
    val lines: MutableList<Line> = ArrayList()

    for (position in positions) {
      var matchingLine = findMatchingLine(lines, position.yDirAdj)

      if (matchingLine == null) {
        matchingLine = Line(position.yDirAdj)
        lines.add(matchingLine)
      }

      matchingLine.add(position)
    }

    lines.sortWith(compareBy<Line> { it.getY() })

    return lines
  }

  private fun findMatchingLine(lines: List<Line>, y: Float): Line? {
    for (line in lines) {
      if (Math.abs(line.getY() - y) <= LINE_Y_TOLERANCE) {
        return line
      }
    }

    return null
  }

  /**
   * Builds line text using spacing logic patterned after PDFBox's writePage().
   *
   * <p>PDFBox estimates missing spaces using both the reported width of the space character and the
   * average glyph width. This method keeps that idea so the output remains close to PDFBox's normal
   * text output.
   */
  private fun buildLineText(linePositions: List<TextPosition>): String {
    val line = StringBuilder()

    var lastPosition: TextPosition? = null

    var endOfLastTextX = END_OF_LAST_TEXT_X_RESET_VALUE
    var lastWordSpacing = LAST_WORD_SPACING_RESET_VALUE
    var previousAveCharWidth = -1f

    for (position in linePositions) {
      val characterValue: String? = position.unicode

      if (characterValue == null || characterValue.isEmpty()) {
        continue
      }

      if (
        lastPosition != null &&
          (position.font !== lastPosition.font || position.fontSize != lastPosition.fontSize)
      ) {
        previousAveCharWidth = -1f
      }

      val positionX = position.xDirAdj
      val positionWidth = position.widthDirAdj

      var wordCharCount = position.individualWidths.size
      if (wordCharCount == 0) {
        wordCharCount = characterValue.length
      }
      if (wordCharCount == 0) {
        wordCharCount = 1
      }

      val wordSpacing = position.widthOfSpace

      val deltaSpace: Float =
        if (wordSpacing == 0f || wordSpacing.isNaN()) {
          Float.MAX_VALUE
        } else if (lastWordSpacing < 0) {
          wordSpacing * getSpacingTolerance()
        } else {
          (wordSpacing + lastWordSpacing) / 2f * getSpacingTolerance()
        }

      val averageCharWidth: Float =
        if (previousAveCharWidth < 0) {
          positionWidth / wordCharCount
        } else {
          (previousAveCharWidth + positionWidth / wordCharCount) / 2f
        }

      val deltaCharWidth = averageCharWidth * getAverageCharTolerance()

      var expectedStartOfNextWordX = EXPECTED_START_OF_NEXT_WORD_X_RESET_VALUE
      if (endOfLastTextX != END_OF_LAST_TEXT_X_RESET_VALUE) {
        expectedStartOfNextWordX = endOfLastTextX + Math.min(deltaSpace, deltaCharWidth)
      }

      if (
        expectedStartOfNextWordX != EXPECTED_START_OF_NEXT_WORD_X_RESET_VALUE &&
          expectedStartOfNextWordX < positionX &&
          shouldWriteWordSeparator(line, lastPosition)
      ) {
        line.append(getWordSeparator())
      }

      line.append(position.visuallyOrderedUnicode)

      endOfLastTextX = positionX + positionWidth
      lastWordSpacing = wordSpacing
      previousAveCharWidth = averageCharWidth
      lastPosition = position
    }

    return line.toString()
  }

  private fun shouldWriteWordSeparator(line: StringBuilder, lastPosition: TextPosition?): Boolean {
    if (getWordSeparator().isEmpty()) {
      return false
    }

    if (line.length == 0) {
      return false
    }

    if (lastPosition == null || lastPosition.unicode == null) {
      return true
    }

    return !lastPosition.unicode.endsWith(getWordSeparator())
  }

  private class Line(private var y: Float) {
    private var count = 0
    private val positions: MutableList<TextPosition> = ArrayList()

    fun getY(): Float {
      return y
    }

    fun add(position: TextPosition) {
      positions.add(position)
      count++
      y = y + ((position.yDirAdj - y) / count)
    }

    fun sortByX() {
      positions.sortWith(compareBy<TextPosition> { it.xDirAdj })
    }

    fun positions(): List<TextPosition> {
      return positions
    }
  }

}
