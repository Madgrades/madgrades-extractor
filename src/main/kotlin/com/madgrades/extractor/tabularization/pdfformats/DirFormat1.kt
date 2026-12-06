package com.madgrades.extractor.tabularization.pdfformats

import com.madgrades.extractor.extraction.ExtractedPdf
import com.madgrades.extractor.extraction.ExtractedPdfPage
import com.madgrades.extractor.output.AbnormalRowLogger
import com.madgrades.extractor.tabularization.PdfFormat
import com.madgrades.extractor.tabularization.Regexes
import com.madgrades.extractor.tabularization.TableUtils
import com.madgrades.extractor.tabularization.TabularOutcome
import java.util.Arrays
import java.util.Collections
import java.util.regex.Pattern

/**
 * Tabularizes Department Instructional Report (DIR) PDFs that use the earliest supported DIR
 * layout.
 *
 * <p>This format is used for reports with term codes:
 *
 * <ul>
 *   <li>1066 through 1122
 *   <li>1126 through 1202
 * </ul>
 *
 * During tabularization, page-wide data is extracted from each page, non-data rows such as report
 * headers and footers are filtered out, and the remaining table rows are annotated with the report
 * term code, subject, and source PDF page number.
 *
 * <p>Rows that do not match known report structure are retained in the output but may be reported
 * through {@link AbnormalRowLogger} when abnormal-row logging is enabled.
 */
object DirFormat1 : PdfFormat {

  val INTERNAL_HEADERS: List<String> =
      Collections.unmodifiableList(
          Arrays.asList(
              "term",
              "subject",
              "academicGroupCode",
              "subjectShortDescription",
              "session",
              "category",
              "component",
              "section",
              "offer",
              "time",
              "m",
              "t",
              "w",
              "r",
              "f",
              "s",
              "x",
              "facilityId",
              "combinedEnrollment",
              "totalEnrollment",
              "employeeId",
              "instructor",
              "pdfPageNumber",
              "tabulaRowIndex"))

  val COLUMNS: List<Float> =
      Collections.unmodifiableList(
          Arrays.asList(
              52.0f, 76.0f, 105.0f, 129.0f, 149.0f, 212.0f, 227.0f, 239.0f, 251.0f, 263.0f, 275.0f,
              287.0f, 300.0f, 365.0f, 430.0f, 485.0f, 549.0f))

  private const val HEADERS_REGEX =
      "(?:FACILITY_ID|Facil\\s+ID)\\s+COMB_ENRL\\s+ENRL_TOT\\s+EMPLID\\s+INSTRUCTOR\\s+ROLE/NAME"

  // Start page-wide data patterns
  private val SUBJECT_PATTERN: Pattern = Pattern.compile("SUBJECT: *(.*\\(\\d{3}\\))")

  // NOTE: Academic Group Code and Subject Short Description are invisible in the
  // PDFs
  private val ACADEMIC_GROUP_CODE_PATTERN: Pattern =
      Pattern.compile(HEADERS_REGEX + "\n" + "([^\\d\n]*)\n" + "[^\\d\n]*\n")

  private val SUBJECT_SHORT_DESCRIPTION_PATTERN: Pattern =
      Pattern.compile(HEADERS_REGEX + "\n" + "(?:[^\\d\n]*\n)?" + "([^\\d\n]*)\n")
  // End page-wide data patterns

  private val SKIPPED_PATTERN: Pattern =
      Pattern.compile(
          "(?:" +
              "^.*" +
              Regexes.DIR_REGEX +
              ".*$|" +
              "^.*" +
              Regexes.UNIVERSITY_REGEX +
              ".*$|" +
              "^.*" +
              Regexes.OFFICE_OF_THE_REGISTRAR_REGEX +
              ".*$|" +
              "^" +
              Regexes.RUN_DATE_REGEX +
              "$|" +
              "^" +
              Regexes.SUBJECT_REGEX +
              "$|" +
              "^" +
              Regexes.TERM_REGEX +
              "$|" +
              "^(?:FACILITY_ID|FacilID)COMB_ENRLENRL_TOTEMPLIDINSTRUCTORROLE/NAME$|" + // headers
              "^" +
              Regexes.PAGE_REGEX +
              "$|" +
              "^" +
              Regexes.RUN_TIME_REGEX +
              "$|" +
              ")",
          Pattern.CASE_INSENSITIVE)

  private val VALID_ROW_PATTERN: Pattern =
      Pattern.compile(
          "^" +
              Regexes.SESSION_REGEX +
              Regexes.CATEGORY_REGEX +
              Regexes.COMPONENT_REGEX +
              Regexes.SECTION_REGEX +
              Regexes.OFFER_REGEX +
              "(?:" +
              Regexes.TIME_REGEX +
              ")?" +
              "(?:" +
              Regexes.DAYS_OF_WEEK_REGEX +
              ")?" +
              "(?:" +
              Regexes.FACILITIY_ID_REGEX +
              ")?" +
              "(?:" +
              Regexes.COMBINED_ENROLLMENT_REGEX +
              ")?" +
              Regexes.TOTAL_ENROLLMENT_REGEX +
              "(?:" +
              Regexes.EMPLOYEE_ID_REGEX +
              ")?" +
              "(?:" +
              Regexes.INSTRUCTOR_REGEX +
              ")?" +
              "$")

  private val ROW_DATA_START_INDEX = INTERNAL_HEADERS.indexOf("session")
  private val ROW_DATA_END_INDEX = INTERNAL_HEADERS.indexOf("employeeId")

  /**
   * Converts an extracted DIR PDF into normalized tabular output.
   *
   * <p>The resulting rows are prefixed with page-wide data, filtered to remove known non-data
   * content, and validated against the expected structure for this report format.
   *
   * @param extractedPdf the extracted PDF contents
   * @param termCode the report term code
   * @return the tabularized included and excluded rows
   */
  override fun tabularize(extractedPdf: ExtractedPdf, termCode: Int): TabularOutcome {
    val includedRows: MutableList<MutableList<String?>> = ArrayList()
    val excludedRows: MutableList<MutableList<String?>> = ArrayList()

    tabularizePages(extractedPdf, termCode, includedRows, excludedRows)

    TableUtils.cascadeDown(includedRows, INTERNAL_HEADERS.indexOf("academicGroupCode"))
    TableUtils.cascadeDown(includedRows, INTERNAL_HEADERS.indexOf("subjectShortDescription"))

    warnAboutAbnormals(includedRows, termCode)

    return TabularOutcome(includedRows, excludedRows)
  }

  /**
   * Processes each extracted page and appends tabularized rows to the included row set.
   *
   * <p>Subject information is extracted from page text and attached to each retained row. Rows
   * matching known headers, footers, page-wide data, or other non-data content are written to
   * {@code excludedRows} instead of the final output.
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

      val subject = Regexes.findFirstMatch(SUBJECT_PATTERN, pageText)
      val academicGroupCode = Regexes.findFirstMatch(ACADEMIC_GROUP_CODE_PATTERN, pageText)
      val subjectShortDescription =
        Regexes.findFirstMatch(SUBJECT_SHORT_DESCRIPTION_PATTERN, pageText)

      val pageData = page.tabularData
      for (rowIdx in pageData.indices) {
        val row: MutableList<String?> = ArrayList(pageData[rowIdx])
        val rowString = TableUtils.collapseRowToString(row)

        row.add(0, subjectShortDescription)
        row.add(0, academicGroupCode)
        row.add(0, subject)
        row.add(0, termCode.toString())
        row.add((pageIdx + 1).toString())
        row.add(rowIdx.toString())

        if (
          SKIPPED_PATTERN.matcher(rowString).matches() ||
            (academicGroupCode != null &&
              rowString == TableUtils.removeWhitespace(academicGroupCode)) ||
            (subjectShortDescription != null &&
              rowString == TableUtils.removeWhitespace(subjectShortDescription)) ||
            // Tabula doesn't correctly separate the overlapping Academic Group Code and
            // Subject Short Description
            (academicGroupCode != null &&
              subjectShortDescription != null &&
              sortCharacters(rowString) ==
                sortCharacters(
                  TableUtils.removeWhitespace(academicGroupCode + subjectShortDescription)
                ))
        ) {
          excludedRows.add(row)
        } else {
          includedRows.add(row)
        }
      }
    }
  }

  /**
   * Checks output rows against the expected DIR row structure and logs warnings for rows that do
   * not match.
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
            "'s DIR: " +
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

  /**
   * Returns a canonical representation of a string by sorting its characters in ascending order.
   *
   * <p>This is useful for comparing strings while ignoring character order. For example, {@code
   * "CBA"} and {@code "ABC"} produce the same sorted-character representation.
   *
   * @param value the string whose characters should be sorted
   * @return a string containing the sorted characters of the input
   */
  private fun sortCharacters(value: String): String {
    val chars = value.toCharArray()
    Arrays.sort(chars)
    return String(chars)
  }
}
