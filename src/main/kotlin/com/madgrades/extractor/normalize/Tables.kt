package com.madgrades.extractor.normalize

import com.madgrades.extractor.clean.Grades

/**
 * A normalized table: one row per [key], with the key columns first.
 *
 * Tables that belong to a term are [partitioned] into one file per term, which keeps each file
 * small and makes a new term a new file.
 */
data class TableSpec(
  val name: String,
  val key: List<String>,
  val values: List<String>,
  val partitioned: Boolean,
) {
  val columns: List<String> = key + values
}

/** The normalized tables `normalize` writes, and what each row is. */
object Tables {
  private val SECTION_KEY =
    listOf(
      "term_code",
      "subject_code",
      "course_number",
      "offer",
      "session",
      "component",
      "section",
    )

  /** A subject, e.g. 108 (A A E). Names come from the latest term that prints them. */
  val SUBJECTS =
    TableSpec(
      name = "subjects",
      key = listOf("subject_code"),
      values = listOf("abbreviation", "name", "short_description"),
      partitioned = false,
    )

  /** An instructor by employee ID, with the name from the latest term they taught. */
  val INSTRUCTORS =
    TableSpec(
      name = "instructors",
      key = listOf("instructor_id"),
      values = listOf("name"),
      partitioned = false,
    )

  /**
   * A section of a course offering in a term, from the DIRs. A course offered under the same
   * subject more than once in a term has one offering per `offer` number.
   */
  val SECTIONS =
    TableSpec(
      name = "sections",
      key = SECTION_KEY,
      values = listOf("academic_group_code", "combined_enrollment", "total_enrollment"),
      partitioned = true,
    )

  /**
   * A course offered in a term under one subject and number, with its title that term and the
   * cross-listed course it belongs to. See [offerings].
   */
  val OFFERINGS =
    TableSpec(
      name = "offerings",
      key = listOf("term_code", "subject_code", "course_number", "offer"),
      values = listOf("title", "cross_listing", "cross_listing_basis"),
      partitioned = true,
    )

  /** A time and place a section meets. Every column is part of the key. */
  val MEETINGS =
    TableSpec(
      name = "meetings",
      key =
        SECTION_KEY +
          listOf(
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
          ),
      values = emptyList(),
      partitioned = true,
    )

  /** An instructor of a section, and their role from 1204 on (e.g. P for primary). */
  val TEACHINGS =
    TableSpec(
      name = "teachings",
      key = SECTION_KEY + listOf("instructor_id", "instructor_role"),
      values = emptyList(),
      partitioned = true,
    )

  /**
   * A grade distribution, from the grade reports. These don't print a section's session or
   * component, and go back further than the DIRs, so they're a table of their own; they join to
   * [SECTIONS] on term, subject, course and section.
   *
   * `occurrence` numbers rows a report prints more than once for the same section (e.g. the same
   * section number in two sessions), in report order. It's 1 for nearly every row.
   */
  val GRADES =
    TableSpec(
      name = "grades",
      key =
        listOf(
          "term_code",
          "subject_code",
          "course_number",
          "section",
          "section_extra",
          "occurrence",
        ),
      values =
        listOf("academic_group_code", "num_grades", "redacted", "ave_gpa") +
          Grades.TYPES.flatMap { listOf("${it}_pct", "${it}_count") },
      partitioned = true,
    )

  val ALL = listOf(SUBJECTS, INSTRUCTORS, OFFERINGS, SECTIONS, MEETINGS, TEACHINGS, GRADES)
}
