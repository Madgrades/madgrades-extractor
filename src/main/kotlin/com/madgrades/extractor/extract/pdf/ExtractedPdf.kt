package com.madgrades.extractor.extract.pdf

/**
 * Represents a PDF after extraction has completed.
 *
 * <p>Contains the extracted data for each page in the order they appear in the source document.
 *
 * @param pages the extracted pages of the PDF in document order
 */
class ExtractedPdf(
  /**
   * Returns the extracted pages of the PDF.
   *
   * @return the extracted pages in document order
   */
  val pages: List<ExtractedPdfPage>
)
