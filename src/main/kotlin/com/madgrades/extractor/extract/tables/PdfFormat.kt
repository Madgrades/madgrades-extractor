package com.madgrades.extractor.extract.tables

import com.madgrades.extractor.extract.pdf.ExtractedPdf

/**
 * Defines the extraction columns boundaries and tabularization behavior for a specific PDF format.
 */
interface PdfFormat {

  /**
   * Returns the column boundaries used for table extraction.
   *
   * @return the column boundaries
   */
  val columns: List<Float>

  /**
   * Converts an extracted PDF into tabular output.
   *
   * @param extractedPdf the extracted PDF
   * @param termCode the term code associated with the report
   * @return the tabular results and skipped rows
   */
  fun tabularize(extractedPdf: ExtractedPdf, termCode: Int): TabularOutcome
}
