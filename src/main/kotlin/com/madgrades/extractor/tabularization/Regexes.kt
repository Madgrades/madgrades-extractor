package com.madgrades.extractor.tabularization

import java.util.regex.Pattern

object Regexes {

  // ------ Shared ------
  // --- Blacklist ---
  const val UNIVERSITY_REGEX = "UniversityofWisconsin-?Madison"
  const val PAGE_REGEX = "PAGE(?:NUMBER)?:?\\d+OF\\d+"

  // --- Whitelist ---
  const val SECTION_REGEX = "[A-Z\\d]{1,3}"

  // ------ DIR ------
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
  const val FACILITIY_ID_REGEX = "(?:\\d{4}-?[A-Z\\d]{4,5}|ONLINE|OFFCAMPUS?)"
  const val COMBINED_ENROLLMENT_REGEX = "\\d+"
  const val TOTAL_ENROLLMENT_REGEX = "\\d+"
  const val EMPLOYEE_ID_REGEX = "\\d{10}"
  const val INSTRUCTOR_REGEX = ".*"

  // ------ Grades ------
  // --- Blacklist ---
  const val INSTITUTIONAL_REPORTING_REGEX = "InstitutionalReporting"
  const val PERCENTAGE_DISTRIBUTION_OF_GRADES_REGEX =
      "PercentageDistributionofGradesOfficeoftheRegistrar"
  const val NON_CROSS_LISTED_TITLE_REGEX = "\\(Non-CrossListed\\)"
  const val SECTION_TOTAL_REGEX = "SectionTotal[\\d\\.#!\\?A-Za-z]+"
  const val PLEASE_NOTE_REGEX = "\\*+Pleasenote:.*"
  const val DEPT_TOTAL_REGEX =
      ".*Dept\\.Total\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  const val SUMMARY_BY_LEVEL_REGEX = "SummarybyLevel"
  const val FRESHMEN_REGEX = "Freshmen\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val SOPHOMORE_REGEX = "Sophomore\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val JUNIOR_REGEX = "Junior\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val SENIOR_REGEX = "Senior\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val UNDERGRADUATES_REGEX =
      "Undergraduates\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val SPECIAL_REGEX = "Special\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val GRADUATE_REGEX = "Graduate\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val PROF_YR_1_REGEX = "ProfYr1\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val PROF_YR_2_REGEX = "ProfYr2\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val PROF_YR_3_REGEX = "ProfYr3\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val PROF_YR_4_REGEX = "ProfYr4\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val PROFESSIONALS_REGEX =
      "Professionals\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*|"
  const val COLLEGE_TOTAL_REGEX =
      ".*CollegeTotal\\d+(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  const val SUMMARY_BY_COLLEGE_SCHOOL_REGEX = "SummarybyCollege/School"
  const val GRAND_TOTAL_REGEX = "GrandTotal(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  const val UNIVERSITY_TOTAL_REGEX =
      "UniversityTotal\\d+(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  const val SABSTDYABRD_REGEX = "SABSTDYABRD" // 1124 page 375

  /**
   * Finds the first match of a precompiled pattern and returns the first captured group.
   *
   * <p>The supplied pattern must contain at least one capturing group. If a match is found, the
   * contents of group {@code 1} are trimmed and returned. If no match is found, {@code null} is
   * returned.
   *
   * @param pattern the precompiled pattern containing a capturing group
   * @param content the text to search
   * @return the trimmed contents of the first captured group, or {@code null} if no match is found
   */
  fun findFirstMatch(pattern: Pattern, content: String): String? {
    val subjectMatcher = pattern.matcher(content)
    return if (subjectMatcher.find()) subjectMatcher.group(1).javaTrim() else null
  }
}
