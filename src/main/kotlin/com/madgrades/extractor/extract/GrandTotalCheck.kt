package com.madgrades.extractor.extract

import com.madgrades.extractor.extract.tables.TableUtils
import com.madgrades.extractor.extract.tables.formats.PdgrFormat1

/**
 * Checks a grade report's sections against the Grand Total on its last page.
 *
 * The registrar ends each grade report with a Grand Total line whose number of grades is every
 * section's, so the sections extracted must add up to it exactly. A dropped page, a missed row or a
 * misread number of grades shows up as a difference.
 */
object GrandTotalCheck {
  private val NUM_GRADES = PdgrFormat1.INTERNAL_HEADERS.indexOf("numGrades")
  private val LABEL =
    PdgrFormat1.INTERNAL_HEADERS.indexOf("courseName")..PdgrFormat1.INTERNAL_HEADERS.indexOf(
        "section"
      )

  /** What the check found. */
  sealed interface Outcome {
    /** The sections add up to the Grand Total. */
    data class Match(val total: Int) : Outcome

    /** They don't. */
    data class Mismatch(val total: Int, val sections: Long) : Outcome

    /**
     * The report has no Grand Total with a number of grades to check against, as in 1064, 1072,
     * 1084 and 1094, whose last pages print spreadsheet errors instead.
     */
    data object Unavailable : Outcome
  }

  /**
   * Compares the number of grades of a grade report's sections, [includedRows], with the Grand
   * Total among its [excludedRows].
   */
  fun check(
    includedRows: List<List<String?>>,
    excludedRows: List<List<String?>>,
  ): Outcome {
    val grandTotal =
      excludedRows
        .lastOrNull { row ->
          row.size == PdgrFormat1.INTERNAL_HEADERS.size &&
            TableUtils.collapseRowToString(row.slice(LABEL)).startsWith("GrandTotal")
        }
        ?.get(NUM_GRADES)
        ?.trim()
        ?.toIntOrNull() ?: return Outcome.Unavailable
    val sections = includedRows.sumOf { it.getOrNull(NUM_GRADES)?.trim()?.toLongOrNull() ?: 0L }
    return if (sections == grandTotal.toLong()) Outcome.Match(grandTotal)
    else Outcome.Mismatch(grandTotal, sections)
  }
}
