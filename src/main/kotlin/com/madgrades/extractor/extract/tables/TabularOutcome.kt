package com.madgrades.extractor.extract.tables

/**
 * Represents the results of tabularizing an extracted PDF.
 *
 * <p>Contains both the tabular included and excluded rows during processing.
 *
 * @param includedRows the included rows during processing
 * @param excludedRows the excluded rows during processing
 */
class TabularOutcome(
  /**
   * Returns the included rows during processing.
   *
   * @return the included rows
   */
  val includedRows: MutableList<MutableList<String?>>,
  /**
   * Returns the excluded rows during processing.
   *
   * @return the excluded rows
   */
  val excludedRows: MutableList<MutableList<String?>>,
)
