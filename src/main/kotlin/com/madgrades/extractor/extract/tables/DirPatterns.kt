package com.madgrades.extractor.extract.tables

/** Patterns for the collapsed text of DIR report lines, shared by the three DIR formats. */
object DirPatterns {

  // --- Blacklist ---
  const val DIR_REGEX = "DEPARTMENTINSTRUCTIONALREPORT"
  const val RUN_DATE_REGEX = "(?:RUNDATE)?:?\\d{1,2}/\\d{1,2}/\\d+"
  const val OFFICE_OF_THE_REGISTRAR_REGEX = "OfficeoftheRegistrar"
  const val ACAD_GROUP_OR_COLLEGE_REGEX = "(?:AcadGroup|COLLEGE):?\\D+"
  const val SUBJECT_REGEX = "SUBJECT:?\\D+\\(\\d+\\)"
  const val TERM_REGEX = "TERM:?\\d+"
  const val U_TACS_REGEX = "U_TACS_001U"
  const val RUN_TIME_REGEX = "(?:RUNTIME)?:?\\d{1,2}:\\d{2}:\\d{2}(?:A|P)M"

  // --- Whitelist ---
  const val SESSION_REGEX = "[A-Z\\d]{2,3}"
  const val CATEGORY_REGEX = "\\d{1,3}"
  const val COMPONENT_REGEX = "[A-Z]{3}"
  const val OFFER_REGEX = "\\d+"
  const val TIME_REGEX = "(?:\\d{1,2}:\\d{2})-?(?:\\d{1,2}:\\d{2})?"
  const val DAYS_OF_WEEK_REGEX = "M?T?W?R?F?S?N?"
  const val FACILITY_ID_REGEX = "(?:\\d{4}-?[A-Z\\d]{4,5}|ONLINE|OFFCAMPUS?)"
  const val COMBINED_ENROLLMENT_REGEX = "\\d+"
  const val TOTAL_ENROLLMENT_REGEX = "\\d+"
  const val EMPLOYEE_ID_REGEX = "\\d{10}"
  const val INSTRUCTOR_REGEX = ".*"
}
