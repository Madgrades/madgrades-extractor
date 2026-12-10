package com.madgrades.extractor.extract

import com.madgrades.extractor.extract.tables.formats.PdgrFormat1

/**
 * Redacts grade report rows for sections with 5 or fewer grades, as the registrar does.
 *
 * The registrar prints a section with 5 or fewer grades with `***` for its GPA, blank A to U/UD
 * cells and `.` for CR to Other, so its students' grades can't be told apart. Two reports, 1032
 * (Fall 2002) and 1224 (Spring 2022), were published without that redaction. Redacting at
 * extraction keeps those students' grades out of every output, raw included, and gives their rows
 * the same shape as every other term's, so clean and everything after it treat them alike.
 */
object SmallSectionRedaction {
  /** The largest section the registrar redacts. */
  const val MAX_REDACTED_GRADES = 5

  const val REDACTED_GPA = "***"

  private val NUM_GRADES = PdgrFormat1.INTERNAL_HEADERS.indexOf("numGrades")
  private val AVE_GPA = PdgrFormat1.INTERNAL_HEADERS.indexOf("aveGpa")

  /** A to U/UD: blank on a redacted row. */
  private val HIDDEN =
    listOf("a", "ab", "b", "bc", "c", "d", "f", "s", "u").map(PdgrFormat1.INTERNAL_HEADERS::indexOf)

  /** CR to Other: printed as `.` on a redacted row. */
  private val DOTTED =
    listOf("cr", "n", "p", "i", "nw", "nr", "other").map {
      PdgrFormat1.INTERNAL_HEADERS.indexOf(it)
    }

  /** Whether a row is a section with 5 or fewer grades that the report printed unredacted. */
  fun needsRedaction(row: List<String?>): Boolean {
    if (row.size != PdgrFormat1.INTERNAL_HEADERS.size) return false
    val numGrades = row[NUM_GRADES]?.trim()?.toIntOrNull() ?: return false
    return numGrades in 1..MAX_REDACTED_GRADES && row[AVE_GPA]?.trim() != REDACTED_GPA
  }

  /**
   * Redacts every row of a grade report's tabularized rows that [needsRedaction], in place.
   *
   * @return how many rows were redacted
   */
  fun apply(rows: List<MutableList<String?>>): Int {
    var redacted = 0
    for (row in rows) {
      if (!needsRedaction(row)) continue
      row[AVE_GPA] = REDACTED_GPA
      HIDDEN.forEach { row[it] = "" }
      DOTTED.forEach { row[it] = "." }
      redacted++
    }
    return redacted
  }
}
