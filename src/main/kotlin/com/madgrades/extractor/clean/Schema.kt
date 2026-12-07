package com.madgrades.extractor.clean

import com.madgrades.extractor.extract.report.ReportCategory

/**
 * A field of an extractor row, after renaming: what it means and which report headers hold it.
 *
 * Every header madgrades-extractor writes must belong to exactly one field, so a new report format
 * fails loudly instead of losing a column. A header printed twice in one report is listed with its
 * position, e.g. `"N (2nd)"`.
 */
sealed interface Field {
  /** The field's name in rows and in `corrections.textproto`. */
  val key: String
  /** Report headers that hold this field; empty for fields that only corrections set. */
  val headers: List<String>
}

/** Fields of a grade report (PDGR) row. Grade columns hold the percent of grades of that type. */
enum class GradeField(override val headers: List<String>) : Field {
  /** Term code, e.g. 1264 for Spring 2026. */
  TERM_CODE(listOf("Term Code")),
  /** School or college code, e.g. ALS, L&S. */
  ACADEMIC_GROUP_CODE(listOf("Academic Group Code")),
  /** Subject name as printed in the report, often truncated. */
  SUBJECT_SHORT_DESCRIPTION(listOf("Subject Short Description")),
  /** Numeric subject code, e.g. 108. */
  SUBJECT_CODE(listOf("Subject Code")),
  /** Subject abbreviation, e.g. A A E. */
  SUBJECT_ABBREVIATION(listOf("Subject Abbreviation")),
  /** Course title as printed. */
  COURSE_NAME(listOf("Course Name")),
  /** Course number within the subject, e.g. 101. */
  COURSE_NUMBER(listOf("Course Number")),
  /** Section number, e.g. 001. */
  SECTION(listOf("Section")),
  /** Rest of a combined section (1032 only), set by a correction rule. */
  SECTION_EXTRA(emptyList()),
  /** Number of grades given in the section. */
  NUM_GRADES(listOf("# Grades")),
  /** Average GPA; "***" when the section is redacted (5 or fewer grades). */
  AVE_GPA(listOf("Ave GPA")),
  A(listOf("A")),
  AB(listOf("AB")),
  B(listOf("B")),
  BC(listOf("BC")),
  C(listOf("C")),
  D(listOf("D")),
  F(listOf("F")),
  /** Satisfactory. 1204 merges in SD (Satisfactory-Disruption). */
  S(listOf("S", "S/SD")),
  /** Unsatisfactory. 1204 merges in UD (Unsatisfactory-Disruption). */
  U(listOf("U", "U/UD")),
  /** Credit. */
  CR(listOf("CR")),
  /** No credit. */
  N(listOf("N")),
  /** Progress (a course that continues into the next term). */
  P(listOf("P")),
  /** Incomplete. */
  I(listOf("I")),
  /** No work (never attended). 1032 prints it as a second "N". */
  NW(listOf("NW", "N (2nd)")),
  /** No grade reported. */
  NR(listOf("NR")),
  /** Any other grade. */
  OTHER(listOf("Other")),
  /** PDF page the row came from. */
  SOURCE_PAGE(listOf("PDF Page Number")),
  /** Row index on that page, as Tabula numbered it. */
  SOURCE_ROW(listOf("Tabula Row Index"));

  override val key = name.lowercase()
}

/**
 * Fields of a Departmental Instructional Report (DIR) row. Each row is one meeting time and
 * instructor of a section, so a section can have several rows.
 */
enum class DirField(override val headers: List<String>) : Field {
  /** Term code, e.g. 1272 for Fall 2026. */
  TERM_CODE(listOf("TERM", "Term")),
  /** Subject as "NAME (CODE)", e.g. "AGRICULTURAL AND APPLIED ECONOMICS (108)". */
  SUBJECT(listOf("SUBJECT", "Subject")),
  /** School or college code, e.g. ALS. */
  ACADEMIC_GROUP_CODE(listOf("ACADEMIC_GROUP_CODE", "COLLEGE", "Acad Group")),
  /** Subject name without the code (older formats only). */
  SUBJECT_SHORT_DESCRIPTION(listOf("SUBJECT_SHORT_DESCRIPTION")),
  /** Session code, e.g. A1 for the regular semester. */
  SESSION(listOf("SESS", "Session")),
  /** Course number (the report calls it the catalog number). */
  COURSE_NUMBER(listOf("CAT", "Category")),
  /** Section type, e.g. LEC, DIS, LAB. */
  COMPONENT(listOf("COMP", "Component")),
  /** Section number, e.g. 001. */
  SECTION(listOf("SECT", "Section")),
  /** Offering number, which tells cross-listed offerings of a course apart. */
  OFFER(listOf("OFFER")),
  /** Meeting time as "HH:MM - HH:MM". */
  TIME(listOf("Time")),
  /** Meeting start time (1124 prints start and end separately). */
  START_TIME(listOf("Start Time")),
  /** Meeting end time (1124 only). */
  END_TIME(listOf("End Time")),
  /** "M" when the section meets Monday. */
  MON(listOf("M")),
  /** "T" when it meets Tuesday. */
  TUE(listOf("T")),
  /** "W" when it meets Wednesday. */
  WED(listOf("W")),
  /** "R" when it meets Thursday. */
  THU(listOf("R")),
  /** "F" when it meets Friday. */
  FRI(listOf("F")),
  /** "S" when it meets Saturday. */
  SAT(listOf("S")),
  /** "N" when it meets Sunday (the column is headed "X"). */
  SUN(listOf("X")),
  /** Building and room codes, e.g. "0114 0184", or ONLINE. */
  FACILITY(listOf("FACILITY_ID", "Facil ID", "FACILITY")),
  /** Combined enrollment across cross-listed sections. */
  COMBINED_ENROLLMENT(listOf("COMB_ENRN", "COMB ENRN", "Comb Enrl")),
  /** Total enrollment in the section. */
  TOTAL_ENROLLMENT(listOf("ENRL_TOT", "ENRL TOT", "Tot Enrl")),
  /** Instructor's employee ID. */
  INSTRUCTOR_ID(listOf("EMPLID", "Emplid")),
  /** Instructor name, as "ROLE / NAME" from 1204 on. */
  INSTRUCTOR(listOf("INSTRUCTOR ROLE/NAME", "Instructor Name", "Instructor role / name")),
  /** PDF page the row came from. */
  SOURCE_PAGE(listOf("PDF_PAGE_NUMBER", "PDF Page Number", "PDF PAGE NUMBER")),
  /** Row index on that page, as Tabula numbered it. */
  SOURCE_ROW(listOf("TABULA_ROW_INDEX", "Tabula Row Index"));

  override val key = name.lowercase()
}

/** The fields a report kind's rows have. */
val ReportCategory.fields: List<Field>
  get() =
    when (this) {
      ReportCategory.PDGR -> GradeField.entries
      ReportCategory.DIR -> DirField.entries
    }
