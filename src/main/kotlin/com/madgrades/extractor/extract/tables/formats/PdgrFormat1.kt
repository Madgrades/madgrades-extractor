package com.madgrades.extractor.extract.tables.formats

import com.madgrades.extractor.extract.tables.SharedPatterns
import com.madgrades.extractor.extract.pdf.ExtractedPdf
import com.madgrades.extractor.extract.pdf.ExtractedPdfPage
import com.madgrades.extractor.extract.tables.AbnormalRowLogger
import com.madgrades.extractor.extract.tables.PdfFormat
import com.madgrades.extractor.extract.tables.TableUtils
import com.madgrades.extractor.extract.tables.TabularOutcome
import com.madgrades.extractor.extract.tables.javaTrim
import java.util.Arrays
import java.util.Collections
import java.util.regex.Pattern

/**
 * Tabularizes Percentage Distribution of Grades report PDFs.
 *
 * <p>This format is used for all supported grades reports. During tabularization, page-wide data is
 * extracted from each page, non-data rows such as report headers, footers, summaries, and totals
 * are filtered out, and the remaining table rows are annotated with the report term code and source
 * PDF page number.
 *
 * <p>Additional post-processing is performed to remove ambiguous summary rows, populate wrapped
 * course-name values, and discard course total rows that are not part of the final output dataset.
 *
 * <p>Rows that do not match known report structure are retained in the output but may be reported
 * through {@link AbnormalRowLogger} when abnormal-row logging is enabled.
 */
object PdgrFormat1 : PdfFormat {

  // Patterns for the collapsed text of grade report lines.
  // --- Blacklist ---
  private const val INSTITUTIONAL_REPORTING_REGEX = "InstitutionalReporting"
  private const val PERCENTAGE_DISTRIBUTION_OF_GRADES_REGEX =
      "PercentageDistributionofGradesOfficeoftheRegistrar"
  private const val NON_CROSS_LISTED_TITLE_REGEX = "\\(Non-CrossListed\\)"
  private const val SECTION_TOTAL_REGEX = "SectionTotal[\\d\\.#!\\?A-Za-z]+"
  private const val PLEASE_NOTE_REGEX = "\\*+Pleasenote:.*"
  private const val DEPT_TOTAL_REGEX =
      ".*Dept\\.Total\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val SUMMARY_BY_LEVEL_REGEX = "SummarybyLevel"
  private const val FRESHMEN_REGEX = "Freshmen\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val SOPHOMORE_REGEX = "Sophomore\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val JUNIOR_REGEX = "Junior\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val SENIOR_REGEX = "Senior\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val UNDERGRADUATES_REGEX =
      "Undergraduates\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val SPECIAL_REGEX = "Special\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val GRADUATE_REGEX = "Graduate\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val PROF_YR_1_REGEX = "ProfYr1\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val PROF_YR_2_REGEX = "ProfYr2\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val PROF_YR_3_REGEX = "ProfYr3\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val PROF_YR_4_REGEX = "ProfYr4\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val PROFESSIONALS_REGEX =
      "Professionals\\d+(?:\\*\\*\\*)?[\\d\\.#!\\?A-Za-z]*"
  private const val COLLEGE_TOTAL_REGEX =
      ".*CollegeTotal\\d+(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  private const val SUMMARY_BY_COLLEGE_SCHOOL_REGEX = "SummarybyCollege/School"
  private const val GRAND_TOTAL_REGEX = "GrandTotal(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  private const val UNIVERSITY_TOTAL_REGEX =
      "UniversityTotal\\d+(?:\\*\\*\\*|)[\\d\\.#!\\?A-Za-z]*"
  private const val SABSTDYABRD_REGEX = "SABSTDYABRD" // 1124 page 375

  val INTERNAL_HEADERS: List<String> =
      Collections.unmodifiableList(
          Arrays.asList(
              "termCode",
              "academicGroupCode",
              "subjectShortDescription",
              "subjectCode",
              "subjectAbbreviation",
              "courseName",
              "courseNumber",
              "section",
              "numGrades",
              "aveGpa",
              "a",
              "ab",
              "b",
              "bc",
              "c",
              "d",
              "f",
              "s",
              "u",
              "cr",
              "n",
              "p",
              "i",
              "nw",
              "nr",
              "other",
              "pdfPageNumber",
              "tabulaRowIndex"))

  val COLUMNS: List<Float> =
      Collections.unmodifiableList(
          Arrays.asList(
              201.0f, 217.0f, 253.0f, 280.0f, 305.0f, 332.0f, 358.0f, 384.0f, 407.0f, 433.0f,
              457.0f, 482.0f, 508.0f, 532.0f, 559.0f, 584.0f, 608.0f, 633.0f, 659.0f, 680.0f))

  // Start page-wide data patterns
  private val ACADEMIC_GROUP_CODE_PATTERN: Pattern =
      Pattern.compile(
          "University +of +Wisconsin +-? +Madison.*\n" +
              "(?:\\(Non-Cross +Listed\\)\n)?" +
              "(.+)\n" +
              ".*(?:Section|College +Total)")

  private val SUBJECT_SHORT_DESCRIPTION_PATTERN: Pattern =
      Pattern.compile(
          "University +of +Wisconsin +-? +Madison.*\n" +
              "(?:\\(Non-Cross +Listed\\)\n)?" +
              ".*\n" +
              "(.+) *Section")

  // for these two patterns: note that the Grades GPA can before the line with the
  // subject data (most of the time) or at the end of this line (1032)
  private val SUBJECT_CODE_PATTERN: Pattern =
      Pattern.compile(
          "University +of +Wisconsin +-? +Madison.*\n" +
              "(?:\\(Non-Cross +Listed\\)\n)?" +
              ".*\n" +
              ".*Section.*\n" +
              "(?:Grades +GPA\n)?" +
              "(\\d+|SAB)")

  private val SUBJECT_ABBREVIATION_PATTERN: Pattern =
      Pattern.compile(
          "University +of +Wisconsin +-? +Madison.*\n" +
              "(?:\\(Non-Cross +Listed\\)\n)?" +
              ".*\n" +
              ".*Section.*\n" +
              "(?:Grades +GPA *\n" +
              ")?(?:\\d+|SAB) +([^\n]+?)(?: +Grades +GPA)? *\n")
  // End page-wide data patterns

  private val SKIPPED_PATTERN: Pattern =
      Pattern.compile(
          "(?:" +
              "^.*" +
              PERCENTAGE_DISTRIBUTION_OF_GRADES_REGEX +
              "$.*|" +
              "^.*" +
              SharedPatterns.UNIVERSITY_REGEX +
              ".*$|" +
              "^.*" +
              INSTITUTIONAL_REPORTING_REGEX +
              ".*$|" +
              "^" +
              NON_CROSS_LISTED_TITLE_REGEX +
              "$|" +
              "^.*" +
              "AveAABBBCCDFS(?:/SD)?U(?:/UD)?CRNPINW?NROther|" +
              "$|" + // headers
              ".*GradesGPA|" + // headers
              "GPA|" + // headers
              "^" +
              SECTION_TOTAL_REGEX +
              "$|" +
              "^.*" +
              SharedPatterns.PAGE_REGEX +
              ".*$|" +
              "^" +
              PLEASE_NOTE_REGEX +
              "$|" +
              "\\*\\*\\*S/SDandU/UD:InSpring2020twonewlettergradeswerecreated:SD\\(Satisfactory-Disruption\\)andUD\\(Unsatisfactory-Disruption\\)\\.Thesenewgradesarecombinedwith“S”and\"U”onthisreport|" +
              "report\\.\\.|" + // the wrapped end of a particular note
              "^" +
              DEPT_TOTAL_REGEX +
              "$|" +
              "^.*" +
              SUMMARY_BY_LEVEL_REGEX +
              ".*$|" +
              "^" +
              FRESHMEN_REGEX +
              "$|" +
              "^" +
              SOPHOMORE_REGEX +
              "$|" +
              "^" +
              JUNIOR_REGEX +
              "$|" +
              "^" +
              SENIOR_REGEX +
              "$|" +
              "^" +
              UNDERGRADUATES_REGEX +
              "$|" +
              "^" +
              SPECIAL_REGEX +
              "$|" +
              "^" +
              GRADUATE_REGEX +
              "$|" +
              "^" +
              PROF_YR_1_REGEX +
              "$|" +
              "^" +
              PROF_YR_2_REGEX +
              "$|" +
              "^" +
              PROF_YR_3_REGEX +
              "$|" +
              "^" +
              PROF_YR_4_REGEX +
              "$|" +
              "^" +
              PROFESSIONALS_REGEX +
              "$|" +
              "^" +
              COLLEGE_TOTAL_REGEX +
              "$|" +
              "^.*" +
              SUMMARY_BY_COLLEGE_SCHOOL_REGEX +
              ".*$|" +
              "^" +
              GRAND_TOTAL_REGEX +
              "$|" +
              "^" +
              UNIVERSITY_TOTAL_REGEX +
              "$|" +
              "^" +
              SABSTDYABRD_REGEX +
              "$|" +
              ")",
          Pattern.CASE_INSENSITIVE)

  private val VALID_ROW_PATTERN: Pattern =
      Pattern.compile(
          "^" +
              ".+" + // Course Name
              "\\d{3}" + // Course Number
              SharedPatterns.SECTION_REGEX +
              "\\d+" + // # Grades
              "\\**" + // Optional stars when row doesn't have much data
              "(?:\\d|\\.|#Num!)+" + // Actual data
              "$")

  private val ROW_DATA_START_INDEX = INTERNAL_HEADERS.indexOf("courseName")
  private val ROW_DATA_END_INDEX = INTERNAL_HEADERS.indexOf("other")

  /**
   * Converts an extracted grades report PDF into normalized tabular output.
   *
   * <p>The resulting rows are prefixed with page-wide data, filtered to remove known non-data
   * content, and validated against the expected structure for this report format. Additional
   * cleanup is performed to remove ambiguous summary rows, populate missing course names, and
   * discard course total rows.
   *
   * @param extractedPdf the extracted PDF contents
   * @param termCode the report term code
   * @return the tabularized included and exlcuded rows
   */
  override fun tabularize(extractedPdf: ExtractedPdf, termCode: Int): TabularOutcome {
    val includedRows: MutableList<MutableList<String?>> = ArrayList()
    val excludedRows: MutableList<MutableList<String?>> = ArrayList()

    tabularizePages(extractedPdf, termCode, includedRows, excludedRows)

    // There are invalid lines that are indistinguishable from valid lines in the
    // summary sections sometimes. Even above the Freshmen line, but they have no
    // "class" name (e.g. freshmen, sophomore, etc.)
    removeAmbiguousSummaryLines(includedRows, excludedRows)

    // Course names sometimes are two lines long:
    // * Phmceut\nBiotech&Phmacogenomics
    // * Adv Microwave Measurmnt-\nCommun
    // * SW Prac w/ LGBTQIA2S+\nInd&Comm
    TableUtils.mergeInlineWrapped(
      includedRows,
      INTERNAL_HEADERS.indexOf("courseName"),
      INTERNAL_HEADERS.indexOf("courseName"),
      INTERNAL_HEADERS.indexOf("other") + 1,
    )

    // Often only the "Course Total" row has the Course Name, so we cascade those up
    // as long as the Subject Code matches
    TableUtils.cascadeUp(
      includedRows,
      INTERNAL_HEADERS.indexOf("courseName"),
      INTERNAL_HEADERS.indexOf("subjectCode"),
    )

    // Then we remove those Course Total lines because they don't have any other
    // useful info
    removeCourseTotals(includedRows, excludedRows)

    sortSkippedRows(excludedRows)

    warnAboutAbnormals(includedRows, termCode)

    return TabularOutcome(includedRows, excludedRows)
  }

  /**
   * Processes each extracted page and appends tabularized rows to the included rows set.
   *
   * <p>Page-wide data are extracted from page text and attached to each retained row. Rows matching
   * known headers, footers, report page-wide data, summaries, totals, or other non-data content are
   * written to {@code excludedRows} instead of the final output.
   *
   * @param extractedPdf the extracted PDF contents
   * @param termCode the report term code
   * @param includedRows the destination for accepted output rows
   * @param excludedRows the destination for filtered rows
   */
  private fun tabularizePages(
    extractedPdf: ExtractedPdf,
    termCode: Int,
    includedRows: MutableList<MutableList<String?>>,
    excludedRows: MutableList<MutableList<String?>>,
  ) {
    val pages = extractedPdf.pages
    for (pageIdx in pages.indices) {
      val page = pages[pageIdx]
      val pageText = page.fullPageText

      val academicGroupCode = TableUtils.findFirstMatch(ACADEMIC_GROUP_CODE_PATTERN, pageText)
      val subjectShortDescription =
        TableUtils.findFirstMatch(SUBJECT_SHORT_DESCRIPTION_PATTERN, pageText)
      val subjectCode = TableUtils.findFirstMatch(SUBJECT_CODE_PATTERN, pageText)
      val subjectAbbreviation = TableUtils.findFirstMatch(SUBJECT_ABBREVIATION_PATTERN, pageText)

      val pageData = page.tabularData
      for (rowIdx in pageData.indices) {
        val row: MutableList<String?> = ArrayList(pageData[rowIdx])
        val rowString = TableUtils.collapseRowToString(row)

        row.add(0, subjectAbbreviation)
        row.add(0, subjectCode)
        row.add(0, subjectShortDescription)
        row.add(0, academicGroupCode)
        row.add(0, termCode.toString())
        row.add((pageIdx + 1).toString())
        row.add(rowIdx.toString())

        if (
          SKIPPED_PATTERN.matcher(rowString).matches() ||
            (academicGroupCode != null &&
              rowString == TableUtils.removeWhitespace(academicGroupCode)) ||
            rowString == TableUtils.removeWhitespace(subjectCode + subjectAbbreviation)
        ) {
          excludedRows.add(row)
        } else {
          includedRows.add(row)
        }
      }
    }
  }

  /**
   * Removes summary rows that cannot be reliably distinguished from course data during initial
   * extraction.
   *
   * <p>A row is considered an ambiguous summary row when it appears at a subject boundary and does
   * not contain course-identifying fields. Removed rows are appended to {@code excludedRows}.
   *
   * @param includedRows the tabularized output rows
   * @param excludedRows the destination for removed rows
   */
  private fun removeAmbiguousSummaryLines(
    includedRows: MutableList<MutableList<String?>>,
    excludedRows: MutableList<MutableList<String?>>,
  ) {
    var topRowIdx = includedRows.size - 2
    while (topRowIdx >= 0) {
      val topRow = includedRows[topRowIdx]
      val bottomRow = includedRows[topRowIdx + 1]
      var topRowSubjectCode = topRow[INTERNAL_HEADERS.indexOf("subjectCode")]
      var bottomRowSubjectCode = bottomRow[INTERNAL_HEADERS.indexOf("subjectCode")]
      if (topRowSubjectCode == null) {
        topRowSubjectCode = ""
      }
      if (bottomRowSubjectCode == null) {
        bottomRowSubjectCode = ""
      }
      if (topRowSubjectCode != bottomRowSubjectCode) {
        val rowBeginning =
          topRow[INTERNAL_HEADERS.indexOf("courseName")] +
            topRow[INTERNAL_HEADERS.indexOf("courseNumber")] +
            topRow[INTERNAL_HEADERS.indexOf("section")]
        if (rowBeginning.javaTrim().isEmpty()) {
          includedRows.removeAt(topRowIdx)
          excludedRows.add(topRow)
        }
      }
      topRowIdx--
    }

    val lastRow = includedRows[includedRows.size - 1]
    val courseAndSection =
      lastRow[INTERNAL_HEADERS.indexOf("courseNumber")] +
        lastRow[INTERNAL_HEADERS.indexOf("section")]
    if (courseAndSection.javaTrim().isEmpty()) {
      includedRows.removeAt(includedRows.size - 1)
      excludedRows.add(lastRow)
    }
  }

  /**
   * Removes course total rows from the tabularized included rows.
   *
   * <p>Rows containing a course-level total are not part of the final dataset and are moved to
   * {@code excludedRows}.
   *
   * @param includedRows the tabularized output rows
   * @param excludedRows the destination for removed rows
   */
  private fun removeCourseTotals(
    includedRows: MutableList<MutableList<String?>>,
    excludedRows: MutableList<MutableList<String?>>,
  ) {
    for (i in includedRows.size - 1 downTo 0) {
      val row = includedRows[i]
      val rowString = TableUtils.collapseRowToString(row)
      if (rowString.contains("CourseTotal")) {
        includedRows.removeAt(i)
        excludedRows.add(row)
      }
    }
  }

  /**
   * Sorts excluded rows by their original location in the source PDF.
   *
   * <p>During extraction, each row is annotated with its PDF page number and Tabula row index. Rows
   * may be added to {@code excludedRows} at different stages of tabularization, which can disrupt
   * their original ordering. This method restores the original document order by sorting rows first
   * by page number and then by row index.
   *
   * @param excludedRows the excluded rows to sort in-place
   */
  private fun sortSkippedRows(excludedRows: MutableList<MutableList<String?>>) {
    val pageNumberIdx = INTERNAL_HEADERS.indexOf("pdfPageNumber")
    val rowIndexIdx = INTERNAL_HEADERS.indexOf("tabulaRowIndex")

    excludedRows.sortWith { a, b ->
      val pageComparison =
        Integer.compare(Integer.parseInt(a[pageNumberIdx]), Integer.parseInt(b[pageNumberIdx]))

      if (pageComparison != 0) {
        return@sortWith pageComparison
      }

      Integer.compare(Integer.parseInt(a[rowIndexIdx]), Integer.parseInt(b[rowIndexIdx]))
    }
  }

  /**
   * Checks output rows against the expected grades-report row structure and logs warnings for rows
   * that do not match.
   *
   * <p>Validation is performed after page-wide data columns have been added, but only the original
   * extracted row content is considered when matching against the format's validation pattern.
   *
   * @param includedRows the tabularized output rows
   * @param termCode the report term code used in warning messages
   */
  private fun warnAboutAbnormals(includedRows: List<MutableList<String?>>, termCode: Int) {
    for (row in includedRows) {
      val rowDataOnly = row.subList(ROW_DATA_START_INDEX, ROW_DATA_END_INDEX + 1)
      val rowString = TableUtils.collapseRowToString(rowDataOnly)
      val pageNumberOfRow = Integer.parseInt(row[INTERNAL_HEADERS.indexOf("pdfPageNumber")])

      if (!VALID_ROW_PATTERN.matcher(rowString).matches()) {
        AbnormalRowLogger.warn(
          "Abnormal row on page " +
            (pageNumberOfRow) +
            " included in " +
            termCode +
            "'s Grades: " +
            rowString
        )
      }
    }
  }

  /**
   * Returns the column boundaries used by Tabula when extracting tables from PDFs that follow this
   * report format.
   *
   * @return the extraction column boundaries
   */
  override val columns: List<Float>
    get() = COLUMNS
}
