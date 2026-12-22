package com.madgrades.extractor.clean

import kotlin.math.abs
import kotlin.math.max

/**
 * Checks a term's clean grade rows for the mistakes that have slipped through before: a section of
 * 5 or fewer grades left unredacted, printed GPAs that disagree with the grades beside them more
 * often than rounding explains, and course names that still contain broken glyphs (U+FFFD or `¿`)
 * after corrections. Each problem fails the clean run, so a bad report or a misread layout stops
 * before its CSVs are committed.
 */
object GradeChecks {
  /** The largest section the registrar redacts. */
  const val MAX_REDACTED_GRADES = 5

  /**
   * The share of a term's sections whose printed GPA may disagree with their grades. Rounding and
   * the registrar's own small errors put every term but one under 2.5%; 1032 was 22% before its
   * misprinted GPAs were corrected.
   */
  const val MAX_GPA_MISMATCH_RATE = 0.03

  /** Fewer sections than this can't tell a misread layout from rounding, so they aren't rated. */
  const val MIN_RATED_SECTIONS = 200

  /** Grade points of each letter grade. */
  private val POINTS =
    mapOf("a" to 4.0, "ab" to 3.5, "b" to 3.0, "bc" to 2.5, "c" to 2.0, "d" to 1.0, "f" to 0.0)

  private const val EXAMPLES = 3

  /** Problems with one term's clean grade rows, as messages for the run's errors. */
  fun check(term: Int, rows: List<Map<String, String>>): List<String> =
    listOfNotNull(unredacted(term, rows), gpaMismatches(term, rows), brokenCourseNames(term, rows))

  private fun brokenCourseNames(term: Int, rows: List<Map<String, String>>): String? {
    val broken = rows.filter { row ->
      val name = row["course_name"] ?: ""
      '\uFFFD' in name || '¿' in name
    }
    if (broken.isEmpty()) return null
    return "$term: ${broken.size} sections have broken characters (U+FFFD/¿) in course_name, " +
      "e.g. ${broken.take(EXAMPLES).joinToString { "${it.getValue("source")} (${it["course_name"]})" }}"
  }

  private fun unredacted(term: Int, rows: List<Map<String, String>>): String? {
    val leaked = rows.filter {
      it.getValue("redacted") == "false" &&
        (it.getValue("num_grades").toIntOrNull() ?: 0) in 1..MAX_REDACTED_GRADES
    }
    if (leaked.isEmpty()) return null
    return "$term: ${leaked.size} sections with $MAX_REDACTED_GRADES or fewer grades aren't " +
      "redacted, e.g. ${leaked.take(EXAMPLES).joinToString { it.getValue("source") }}"
  }

  private fun gpaMismatches(term: Int, rows: List<Map<String, String>>): String? {
    var checked = 0
    val mismatched = mutableListOf<String>()
    for (row in rows) {
      // Law grades aren't on the 4.0 scale's letters, and a redacted row has no grades.
      if (row.getValue("academic_group_code") == "LAW" || row.getValue("redacted") == "true") {
        continue
      }
      val printed = row.getValue("ave_gpa").toDoubleOrNull() ?: continue
      val counts = POINTS.keys.associateWith { row.getValue("${it}_count").toIntOrNull() ?: 0 }
      val letters = counts.values.sum()
      if (letters == 0) continue
      checked++
      val computed = counts.entries.sumOf { (grade, n) -> POINTS.getValue(grade) * n } / letters
      // Counts are rounded from printed percentages, so allow half a grade point per student.
      if (abs(computed - printed) > max(0.005, 0.5 / letters) + 1e-9) {
        mismatched.add(row.getValue("source"))
      }
    }
    if (checked < MIN_RATED_SECTIONS || mismatched.size <= MAX_GPA_MISMATCH_RATE * checked)
      return null
    return "$term: ${mismatched.size} of $checked sections print a GPA their grades don't give " +
      "(over ${"%.0f".format(MAX_GPA_MISMATCH_RATE * 100)}%), e.g. " +
      mismatched.take(EXAMPLES).joinToString()
  }
}
