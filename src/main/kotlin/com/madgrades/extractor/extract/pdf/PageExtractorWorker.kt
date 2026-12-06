package com.madgrades.extractor.extract.pdf

import java.io.IOException
import java.util.concurrent.Callable
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import technology.tabula.ObjectExtractor
import technology.tabula.Page
import technology.tabula.Table
import technology.tabula.extractors.BasicExtractionAlgorithm

/**
 * Extracts the contents of a single PDF page.
 *
 * <p>Each worker loads the PDF, extracts the page's raw text using PDFBox, extracts tabular data
 * using Tabula, and returns the results as an {@link ExtractedPdfPage}. Instances are intended to
 * be executed by an {@link java.util.concurrent.ExecutorService}.
 *
 * @param pdfBytes the PDF document bytes
 * @param pageNumber the one-based page number to extract
 * @param columns the column boundaries used for table extraction
 */
class PageExtractorWorker(
  private val pdfBytes: ByteArray,
  private val pageNumber: Int,
  private val columns: List<Float>,
) : Callable<ExtractedPdfPage> {

  /**
   * Extracts the page's text and table data.
   *
   * @return the extracted contents of the page
   * @throws IOException if extraction fails
   */
  @Throws(IOException::class)
  override fun call(): ExtractedPdfPage {
    val tabularData: MutableList<List<String>> = ArrayList()
    var rawText = ""

    PDDocument.load(pdfBytes).use { threadDoc ->
      ObjectExtractor(threadDoc).use { extractor ->

        // We use a custom stripper here because in the DIR reports from terms 1066 to
        // 1104, there is overlapping text that PDFBox fails to separate. Note that, per
        // the design of the ExtractedPdfPage returned by this method, this custom
        // stripper can only possibly affect the PDF page -> text conversion, not
        // Tabula's row and column based algorithm. Because the page's raw text is only
        // used for determining page-wide information at the point of writing this, only
        // the page-wide information in the final output could possibly be affected by
        // this custom stripper.
        val stripper: PDFTextStripper = PositionBasedTextStripper()

        stripper.startPage = pageNumber
        stripper.endPage = pageNumber
        stripper.sortByPosition = true
        rawText = stripper.getText(threadDoc)

        val tabulaPage: Page = extractor.extract(pageNumber) // TODO: � characters are lost here
        val algorithm = BasicExtractionAlgorithm()
        val tables: List<Table>? = algorithm.extract(tabulaPage, columns)

        if (tables != null && !tables.isEmpty()) {
          tabularData.addAll(cellTexts(tables[0]))
        }
      }
    }
    return ExtractedPdfPage(tabularData, rawText)
  }

  private companion object {
    // Tabula's Table.getRows() returns raw RectangularTextContainer types.
    fun cellTexts(table: Table): List<List<String>> {
      val rows: MutableList<List<String>> = ArrayList()
      for (row in table.rows) {
        val cells: MutableList<String> = ArrayList()
        for (cell in row) {
          cells.add(if (cell.text != null) cell.text else "")
        }
        rows.add(cells)
      }
      return rows
    }
  }
}
