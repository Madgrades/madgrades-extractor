package com.madgrades.extractor.clean

/** A value that couldn't be cleaned, with where it came from. */
class CleanException(row: Row, field: String, problem: String) :
  IllegalArgumentException("${row.source}: $field ${problem} (\"${row[field]}\")")

/**
 * Grade distribution rows: one per course section in a grade report.
 *
 * Percentages are kept as printed, and counts are derived as `round(num_grades * pct / 100)`, the
 * same as madgrades-extractor-legacy. Counts can be off by one for small sections, which is why the
 * percentages stay.
 *
 * The registrar redacts sections with 5 or fewer grades: the GPA prints as `***` and the letter
 * grade cells are blank. Those rows have `redacted = true` and empty percentages and counts for the
 * blank cells, since the values are unknown, not zero. A `.` cell means zero.
 */
object Grades {
  /** Grade columns in report order. */
  val TYPES =
    listOf("a", "ab", "b", "bc", "c", "d", "f", "s", "u", "cr", "n", "p", "i", "nw", "nr", "other")

  val COLUMNS =
    listOf(
      "term_code",
      "academic_group_code",
      "subject_code",
      "subject_abbreviation",
      "subject_short_description",
      "course_number",
      "course_name",
      "section",
      "section_extra",
      "num_grades",
      "redacted",
      "ave_gpa",
    ) + TYPES.flatMap { listOf("${it}_pct", "${it}_count") } + listOf("source")

  private val DECIMAL = Regex("""\d+(\.\d+)?|\.\d+""")

  fun clean(row: Row): Map<String, String> {
    val numGrades =
      row[GradeField.NUM_GRADES].toIntOrNull()
        ?: throw CleanException(row, "num_grades", "isn't a whole number")
    val redacted = row[GradeField.AVE_GPA] == REDACTED
    val grades = TYPES.flatMap { type ->
      val pct = percent(row, type, redacted)
      val count =
        if (pct.isEmpty()) "" else Math.round(numGrades * pct.toDouble() / 100.0).toString()
      listOf("${type}_pct" to pct, "${type}_count" to count)
    }
    return mapOf(
      "term_code" to row.term.toString(),
      "academic_group_code" to row[GradeField.ACADEMIC_GROUP_CODE],
      "subject_code" to row[GradeField.SUBJECT_CODE],
      "subject_abbreviation" to row[GradeField.SUBJECT_ABBREVIATION],
      "subject_short_description" to row[GradeField.SUBJECT_SHORT_DESCRIPTION],
      "course_number" to row[GradeField.COURSE_NUMBER],
      "course_name" to row[GradeField.COURSE_NAME],
      "section" to row[GradeField.SECTION],
      "section_extra" to row[GradeField.SECTION_EXTRA],
      "num_grades" to numGrades.toString(),
      "redacted" to redacted.toString(),
      "ave_gpa" to gpa(row, redacted),
    ) + grades + ("source" to source(row))
  }

  private const val REDACTED = "***"

  /** "." means none; a blank cell is only allowed on a redacted row, and stays unknown. */
  private fun percent(row: Row, field: String, redacted: Boolean): String {
    val value = row[field]
    return when {
      value == "." -> "0"
      value.isEmpty() && redacted -> ""
      DECIMAL.matches(value) -> value
      else -> throw CleanException(row, field, "isn't a percentage")
    }
  }

  /** A blank or "." GPA means none was reported (e.g. only pass/fail grades). */
  private fun gpa(row: Row, redacted: Boolean): String {
    val value = row[GradeField.AVE_GPA]
    return when {
      redacted || value == "." || value.isEmpty() -> ""
      DECIMAL.matches(value) -> value
      else -> throw CleanException(row, "ave_gpa", "isn't a GPA")
    }
  }
}

/**
 * Section meeting rows: one per line of a Departmental Instructional Report, which lists each
 * meeting time and instructor of a section on its own line. Rows are kept at that grain; joining
 * them into courses or with grades is left to consumers.
 */
object DirLines {
  val COLUMNS =
    listOf(
      "term_code",
      "academic_group_code",
      "subject_code",
      "subject_name",
      "session",
      "course_number",
      "component",
      "section",
      "offer",
      "start_time",
      "end_time",
      "mon",
      "tue",
      "wed",
      "thu",
      "fri",
      "sat",
      "sun",
      "facility",
      "combined_enrollment",
      "total_enrollment",
      "instructor_id",
      "instructor_role",
      "instructor_name",
      "source",
    )

  /** Each day column holds its letter when the section meets that day. */
  private val DAY_LETTERS =
    mapOf(
      "mon" to "M",
      "tue" to "T",
      "wed" to "W",
      "thu" to "R",
      "fri" to "F",
      "sat" to "S",
      "sun" to "N",
    )

  private val SUBJECT = Regex("""(.*?)\s*\(\s*(\w+)\s*\)""")
  private val TIME = Regex("""(\d{1,2}:\d{2})?\s*-?\s*(\d{1,2}:\d{2})?""")
  private val CLOCK = Regex("""\d{1,2}:\d{2}""")
  /** "P / NAME" from 1204 on. A bare "/" means the report lists no instructor. */
  private val ROLE_AND_NAME = Regex("""([A-Z]?) ?/ ?(.*)""")

  fun clean(row: Row): Map<String, String> {
    val subject =
      SUBJECT.matchEntire(row[DirField.SUBJECT])
        ?: throw CleanException(row, "subject", "isn't \"NAME (CODE)\"")
    val (start, end) = times(row)
    val days = DAY_LETTERS.mapValues { (day, letter) ->
      when (row[day]) {
        "" -> "false"
        letter -> "true"
        else -> throw CleanException(row, day, "should be \"$letter\" or empty")
      }
    }
    val instructor = ROLE_AND_NAME.matchEntire(row[DirField.INSTRUCTOR])
    return mapOf(
      "term_code" to row.term.toString(),
      "academic_group_code" to row[DirField.ACADEMIC_GROUP_CODE],
      "subject_code" to subject.groupValues[2],
      "subject_name" to subject.groupValues[1],
      "session" to row[DirField.SESSION],
      "course_number" to row[DirField.COURSE_NUMBER],
      "component" to row[DirField.COMPONENT],
      "section" to row[DirField.SECTION],
      "offer" to row[DirField.OFFER],
      "start_time" to start,
      "end_time" to end,
    ) +
      days +
      mapOf(
        "facility" to row[DirField.FACILITY],
        "combined_enrollment" to count(row, "combined_enrollment"),
        "total_enrollment" to count(row, "total_enrollment"),
        "instructor_id" to row[DirField.INSTRUCTOR_ID],
        "instructor_role" to (instructor?.groupValues?.get(1) ?: ""),
        "instructor_name" to (instructor?.groupValues?.get(2) ?: row[DirField.INSTRUCTOR]),
        "source" to source(row),
      )
  }

  /** 1124 prints start and end in their own columns; other terms print "HH:MM - HH:MM". */
  private fun times(row: Row): Pair<String, String> {
    if (DirField.START_TIME.key in row.fields || DirField.END_TIME.key in row.fields) {
      for (field in listOf("start_time", "end_time")) {
        if (row[field].isNotEmpty() && !CLOCK.matches(row[field])) {
          throw CleanException(row, field, "isn't a time")
        }
      }
      return row[DirField.START_TIME] to row[DirField.END_TIME]
    }
    val m =
      TIME.matchEntire(row[DirField.TIME].trim())
        ?: throw CleanException(row, "time", "isn't a time range")
    return m.groupValues[1] to m.groupValues[2]
  }

  private fun count(row: Row, field: String): String {
    val value = row[field]
    if (value.isEmpty() || value.all { it.isDigit() }) return value
    throw CleanException(row, field, "isn't a whole number")
  }
}

/** The extractor CSV line and the PDF page it came from. */
private fun source(row: Row): String = "${row.source} (page ${row[DirField.SOURCE_PAGE]})"
