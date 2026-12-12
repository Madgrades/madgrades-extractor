package com.madgrades.extractor.normalize

import com.madgrades.extractor.clean.Grades

/** What a column holds. CSVs store every value as text; `export` uses this to type them. */
enum class ColumnType {
  /** Text, including codes with leading zeros such as section `001` or `000A`. */
  TEXT,
  INTEGER,
  DECIMAL,
  /** `true` or `false`. */
  BOOLEAN,
}

/** A column of a normalized table: its name, type and what it means. Blank means unknown. */
data class Column(val name: String, val type: ColumnType, val description: String)

/**
 * A normalized table: one row per key, with the key columns first.
 *
 * Tables that belong to a term are [partitioned] into one file per term, which keeps each file
 * small and makes a new term a new file.
 */
data class TableSpec(
  val name: String,
  val description: String,
  val keyColumns: List<Column>,
  val valueColumns: List<Column>,
  val partitioned: Boolean,
) {
  val key: List<String> = keyColumns.map { it.name }
  val values: List<String> = valueColumns.map { it.name }
  val columns: List<String> = key + values
  val allColumns: List<Column> = keyColumns + valueColumns
}

private fun text(name: String, description: String) = Column(name, ColumnType.TEXT, description)

private fun integer(name: String, description: String) =
  Column(name, ColumnType.INTEGER, description)

private fun decimal(name: String, description: String) =
  Column(name, ColumnType.DECIMAL, description)

private fun boolean(name: String, description: String) =
  Column(name, ColumnType.BOOLEAN, description)

/** The normalized tables `normalize` writes, and what each row is. */
object Tables {
  private val TERM_CODE =
    integer(
      "term_code",
      "Term, e.g. 1272 for fall 2026: 1, the last two digits of the academic year's end, then 2 " +
        "for fall, 4 for spring or 6 for summer.",
    )
  private val SUBJECT_CODE =
    text("subject_code", "Numeric subject code, e.g. 266 for Computer Sciences. See subjects.")
  private val COURSE_NUMBER = text("course_number", "Course number within the subject, e.g. 300.")
  private val SECTION = text("section", "Section number, e.g. 001.")
  private val ACADEMIC_GROUP = text("academic_group_code", "School or college, e.g. L&S.")
  private val INSTRUCTOR_ID = text("instructor_id", "Instructor's employee ID. See instructors.")

  private val SECTION_KEY =
    listOf(
      TERM_CODE,
      SUBJECT_CODE,
      COURSE_NUMBER,
      integer(
        "offer",
        "Offering number. From 1204 on, it numbers the listings of a cross-listed course.",
      ),
      text("session", "Session code, e.g. A1 for the regular semester."),
      text("component", "Section type, e.g. LEC, DIS, LAB, SEM."),
      SECTION,
    )

  private val GRADE_NAMES =
    mapOf(
      "a" to "A",
      "ab" to "AB",
      "b" to "B",
      "bc" to "BC",
      "c" to "C",
      "d" to "D",
      "f" to "F",
      "s" to "S (satisfactory)",
      "u" to "U (unsatisfactory)",
      "cr" to "CR (credit)",
      "n" to "N (no credit)",
      "p" to "P (progress)",
      "i" to "I (incomplete)",
      "nw" to "NW (no work)",
      "nr" to "NR (not reported)",
      "other" to "other",
    )

  /** A subject, e.g. 108 (A A E). Names come from the latest term that prints them. */
  val SUBJECTS =
    TableSpec(
      name = "subjects",
      description = "One row per subject, with its current names.",
      keyColumns = listOf(SUBJECT_CODE.copy(description = "Numeric subject code, e.g. 266.")),
      valueColumns =
        listOf(
          text("abbreviation", "Subject abbreviation, e.g. COMP SCI."),
          text("name", "Full subject name, from the DIRs."),
          text("short_description", "Subject name as grade reports print it, often truncated."),
        ),
      partitioned = false,
    )

  /** An instructor by employee ID, with the name from the latest term they taught. */
  val INSTRUCTORS =
    TableSpec(
      name = "instructors",
      description = "One row per instructor, with their current name.",
      keyColumns = listOf(INSTRUCTOR_ID.copy(description = "Instructor's employee ID.")),
      valueColumns = listOf(text("name", "Instructor's name.")),
      partitioned = false,
    )

  /**
   * A section of a course offering in a term, from the DIRs. A course offered under the same
   * subject more than once in a term has one offering per `offer` number.
   */
  val SECTIONS =
    TableSpec(
      name = "sections",
      description =
        "One row per section, from the Departmental Instructional Reports (DIRs, summer 2006 on).",
      keyColumns = SECTION_KEY,
      valueColumns =
        listOf(
          ACADEMIC_GROUP,
          integer(
            "combined_enrollment",
            "Enrollment across all sections combined with this one (cross-listed or meeting " +
              "together); the same total repeats on each.",
          ),
          integer("total_enrollment", "Enrollment in this section."),
          integer(
            "pdf_page",
            "1-based page number in the term's DIR PDF of the section's first line.",
          ),
          integer("raw_csv_line", "1-based line number of that line in the term's raw DIR CSV."),
          integer(
            "clean_csv_line",
            "1-based line number of that line in the term's cleaned DIR CSV.",
          ),
        ),
      partitioned = true,
    )

  /**
   * A course offered in a term under one subject and number, with its title that term and the
   * cross-listed course it belongs to. See [offerings].
   */
  val OFFERINGS =
    TableSpec(
      name = "offerings",
      description =
        "One row per course offered under a subject and number in a term, with its title and " +
          "cross-listing.",
      keyColumns =
        listOf(
          TERM_CODE,
          SUBJECT_CODE,
          COURSE_NUMBER,
          integer(
            "offer",
            "Offering number; blank when the term has no DIR. From 1204 on, it numbers the " +
              "listings of a cross-listed course.",
          ),
        ),
      valueColumns =
        listOf(
          text(
            "title",
            "Course title that term, from the grade report; blank if the term has none yet.",
          ),
          text(
            "cross_listing",
            "The cross-listed course this listing belongs to that term, named by its primary " +
              "listing as subject_code-course_number.",
          ),
          text(
            "cross_listing_basis",
            "How cross_listing was decided: offer_numbers (confirmed by offering numbers, 1204 " +
              "on), shared_sections (inferred from identical sections), or blank (unknown).",
          ),
        ),
      partitioned = true,
    )

  /** A time and place a section meets. Every column is part of the key. */
  val MEETINGS =
    TableSpec(
      name = "meetings",
      description =
        "One row per time and place a section meets. Joins to sections on its first seven " +
          "columns.",
      keyColumns =
        SECTION_KEY +
          listOf(
            text("start_time", "Start time, HH:MM, 24-hour."),
            text("end_time", "End time, HH:MM, 24-hour."),
          ) +
          listOf(
              "mon" to "Monday",
              "tue" to "Tuesday",
              "wed" to "Wednesday",
              "thu" to "Thursday",
              "fri" to "Friday",
              "sat" to "Saturday",
              "sun" to "Sunday",
            )
            .map { (day, name) -> boolean(day, "Whether the section meets on $name.") } +
          text("facility", "Building and room codes, e.g. 0114 0184, or ONLINE."),
      valueColumns = emptyList(),
      partitioned = true,
    )

  /** An instructor of a section, and their role from 1204 on (e.g. P for primary). */
  val TEACHINGS =
    TableSpec(
      name = "teachings",
      description =
        "One row per instructor of a section. Joins to sections on its first seven columns, and " +
          "to instructors on instructor_id.",
      keyColumns =
        SECTION_KEY +
          listOf(
            INSTRUCTOR_ID,
            text("instructor_role", "Role from 1204 on, e.g. P for primary instructor."),
          ),
      valueColumns = emptyList(),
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
      description =
        "One row per grade distribution in a grade report (fall 1996 on). Joins to sections, " +
          "where the term has a DIR, on term_code, subject_code, course_number and section.",
      keyColumns =
        listOf(
          TERM_CODE,
          SUBJECT_CODE,
          COURSE_NUMBER,
          SECTION,
          text("section_extra", "Rest of a combined section number (1032 only)."),
          integer("occurrence", "1, or 2 and up for a section the report prints more than once."),
        ),
      valueColumns =
        listOf(
          ACADEMIC_GROUP,
          integer("num_grades", "Number of grades given."),
          boolean(
            "redacted",
            "Whether the registrar redacted the section (5 or fewer grades): its GPA and grades " +
              "are blank, meaning unknown.",
          ),
          decimal(
            "ave_gpa",
            "Average GPA; blank when redacted or when only non-GPA grades were given.",
          ),
        ) +
          Grades.TYPES.flatMap { type ->
            val grade = GRADE_NAMES.getValue(type)
            listOf(
              decimal("${type}_pct", "Percent of grades that were $grade, as printed."),
              integer("${type}_count", "Number of $grade grades, derived from the percent."),
            )
          } +
          listOf(
            integer("pdf_page", "1-based page number in the term's grade report PDF."),
            integer("raw_csv_line", "1-based line number in the term's raw PDGR CSV."),
            integer("clean_csv_line", "1-based line number in the term's cleaned grades CSV."),
          ),
      partitioned = true,
    )

  val ALL = listOf(SUBJECTS, INSTRUCTORS, OFFERINGS, SECTIONS, MEETINGS, TEACHINGS, GRADES)
}
