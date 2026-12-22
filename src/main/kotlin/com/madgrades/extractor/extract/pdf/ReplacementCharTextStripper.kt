package com.madgrades.extractor.extract.pdf

import java.io.IOException
import kotlin.math.abs
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.TextPosition
import technology.tabula.Page
import technology.tabula.PageDims
import technology.tabula.Rectangle
import technology.tabula.TextElement
import technology.tabula.TextStripper
import technology.tabula.Utils

/**
 * Tabula [TextStripper] that preserves U+FFFD (`REPLACEMENT CHARACTER`) glyphs.
 *
 * <p>Tabula 1.0.5 rejects every character in [Character.UnicodeBlock.SPECIALS] in its private
 * `isPrintable` filter, which drops U+FFFD glyphs and leaves a gap that Tabula turns into a space.
 * See tabulapdf/tabula-java#592 and Madgrades/madgrades-extractor#1.
 */
internal class ReplacementCharTextStripper
@Throws(IOException::class)
constructor(document: PDDocument, pageNumber: Int) : TextStripper(document, pageNumber) {

  private var minWidth = Float.MAX_VALUE
  private var minHeight = Float.MAX_VALUE

  val effectiveMinCharWidth: Float
    get() = minOf(super.getMinCharWidth(), minWidth)

  val effectiveMinCharHeight: Float
    get() = minOf(super.getMinCharHeight(), minHeight)

  @Throws(IOException::class)
  override fun writeString(string: String, textPositions: List<TextPosition>) {
    if (textPositions.none { isReplacementOnly(it) }) {
      super.writeString(string, textPositions)
      return
    }
    for (tp in textPositions) {
      if (isReplacementOnly(tp)) {
        val h = tp.heightDir
        val te =
          TextElement(
            Utils.round((tp.yDirAdj - h).toDouble(), 2),
            Utils.round(tp.xDirAdj.toDouble(), 2),
            Utils.round(tp.widthDirAdj.toDouble(), 2),
            Utils.round(h.toDouble(), 2),
            tp.font,
            tp.fontSizeInPt,
            tp.unicode,
            tp.widthOfSpace,
            tp.dir,
          )
        minWidth = minOf(minWidth, te.getWidth().toFloat())
        minHeight = minOf(minHeight, te.getHeight().toFloat())
        spatialIndex.add(te)
        textElements.add(te)
      } else {
        super.writeString(string, listOf(tp))
      }
    }
  }

  companion object {
    private const val REPLACEMENT_CHAR = '\uFFFD'

    private fun isReplacementOnly(tp: TextPosition?): Boolean {
      val unicode = tp?.unicode ?: return false
      return unicode.isNotEmpty() && unicode.all { it == REPLACEMENT_CHAR }
    }

    /**
     * Extracts a Tabula [Page] for [pageNumber] (one-based) without running Tabula's ruling stream
     * engine, matching what `BasicExtractionAlgorithm` needs while preserving U+FFFD glyphs.
     */
    @Throws(IOException::class)
    fun extractPage(document: PDDocument, pageNumber: Int): Page {
      val pdPage = document.getPage(pageNumber - 1)
      val stripper = ReplacementCharTextStripper(document, pageNumber)
      stripper.process()

      @Suppress("DEPRECATION") // Matches ObjectExtractor.extractPage in tabula-java 1.0.5.
      Utils.sort(stripper.textElements, Rectangle.ILL_DEFINED_ORDER)

      val rotation = pdPage.rotation
      val cropBox = pdPage.cropBox
      val (width, height) =
        if (abs(rotation) == 90 || abs(rotation) == 270) {
          cropBox.height to cropBox.width
        } else {
          cropBox.width to cropBox.height
        }

      return Page.Builder.newInstance()
        .withPageDims(PageDims.of(0f, 0f, width, height))
        .withRotation(rotation)
        .withNumber(pageNumber)
        .withPdPage(pdPage)
        .withPdDocument(document)
        .withRulings(emptyList())
        .withTextElements(stripper.textElements)
        .withMinCharWidth(stripper.effectiveMinCharWidth)
        .withMinCharHeight(stripper.effectiveMinCharHeight)
        .withIndex(stripper.spatialIndex)
        .build()
    }
  }
}
