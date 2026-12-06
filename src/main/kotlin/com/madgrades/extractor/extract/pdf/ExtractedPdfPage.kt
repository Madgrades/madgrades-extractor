package com.madgrades.extractor.extract.pdf

/**
 * Represents the extracted contents of a single PDF page.
 *
 * <p>Stores both the table data extracted from the page and the full page text extracted for
 * format-specific processing.
 *
 * @param tabularData the table data extracted from the page
 * @param fullPageText the full text extracted from the page
 */
class ExtractedPdfPage(
  /**
   * Returns the table data extracted from the page.
   *
   * @return the extracted table rows and cells
   */
  val tabularData: List<List<String>>,
  /**
   * Returns the full text extracted from the page.
   *
   * @return the page text
   */
  val fullPageText: String,
)
