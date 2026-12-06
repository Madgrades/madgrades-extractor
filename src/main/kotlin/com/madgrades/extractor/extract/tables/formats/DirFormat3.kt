package com.madgrades.extractor.extract.tables.formats

import com.madgrades.extractor.extract.tables.DirPatterns
import com.madgrades.extractor.extract.tables.SharedPatterns
import com.madgrades.extractor.extract.pdf.ExtractedPdf
import com.madgrades.extractor.extract.pdf.ExtractedPdfPage
import com.madgrades.extractor.extract.tables.AbnormalRowLogger
import com.madgrades.extractor.extract.tables.PdfFormat
import com.madgrades.extractor.extract.tables.TableUtils
import com.madgrades.extractor.extract.tables.TabularOutcome
import java.util.Arrays
import java.util.Collections
import java.util.regex.Pattern

/**
 * Tabularizes Department Instructional Report (DIR) PDFs that use the third supported DIR layout.
 *
 * <p>This format is used for DIR reports that do not match the term-code ranges associated with
 * {@link DirFormat1} or {@link DirFormat2}. During tabularization, college and subject metadata are
 * extracted from each page, non-data rows such as report headers and footers are filtered out, and
 * the remaining table rows are annotated with the report term code and source PDF page number.
 *
 * <p>Rows that do not match known report structure are retained in the output but may be reported
 * through {@link AbnormalRowLogger} when abnormal-row logging is enabled.
 */
object DirFormat3 : PdfFormat {

  val INTERNAL_HEADERS: List<String> =
      Collections.unmodifiableList(
          Arrays.asList(
              "term",
              "college",
              "subject",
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
              63.0f, 90.0f, 126.0f, 158.0f, 194.0f, 252.0f, 270.0f, 288.0f, 306.0f, 324.0f, 342.0f,
              360.0f, 378.0f, 450.0f, 486.0f, 518.0f, 581.0f))

  // Page-wide data patterns
  private val COLLEGE_PATTERN: Pattern = Pattern.compile("COLLEGE: *([A-Z\\p{S}\\p{P}]+)")
  private val SUBJECT_PATTERN: Pattern = Pattern.compile("SUBJECT: *(.*\\(\\d{3}\\))")

  private val SKIPPED_PATTERN: Pattern =
      Pattern.compile(
          "^(?:" +
              "^.*" +
              DirPatterns.DIR_REGEX +
              ".*$|" +
              "^.*" +
              SharedPatterns.UNIVERSITY_REGEX +
              ".*$|" +
              "^.*" +
              DirPatterns.OFFICE_OF_THE_REGISTRAR_REGEX +
              ".*$|" +
              "^" +
              DirPatterns.RUN_DATE_REGEX +
              "$|" +
              "^" +
              DirPatterns.TERM_REGEX +
              "$|" +
              "^" +
              DirPatterns.ACAD_GROUP_OR_COLLEGE_REGEX +
              "$|" +
              "^" +
              DirPatterns.SUBJECT_REGEX +
              "$|" +
              "^COMBENRL$|" + // headers
              "^SESSCATCOMPSECTOFFERTimeMTWRFSXFACILITYEMPLIDInstructorrole/name$|" + // headers
              "^ENRNTOT$|" + // headers
              "^" +
              SharedPatterns.PAGE_REGEX +
              "$|" +
              ")$",
          Pattern.CASE_INSENSITIVE)

  private val VALID_ROW_PATTERN: Pattern =
      Pattern.compile(
          "^" +
              DirPatterns.SESSION_REGEX +
              DirPatterns.CATEGORY_REGEX +
              DirPatterns.COMPONENT_REGEX +
              SharedPatterns.SECTION_REGEX +
              DirPatterns.OFFER_REGEX +
              "(?:" +
              DirPatterns.TIME_REGEX +
              ")?" +
              "(?:" +
              DirPatterns.DAYS_OF_WEEK_REGEX +
              ")?" +
              "(?:" +
              DirPatterns.FACILITY_ID_REGEX +
              ")?" +
              "(?:" +
              DirPatterns.COMBINED_ENROLLMENT_REGEX +
              ")?" +
              DirPatterns.TOTAL_ENROLLMENT_REGEX +
              "(?:" +
              DirPatterns.EMPLOYEE_ID_REGEX +
              ")?" +
              "(?:" +
              DirPatterns.INSTRUCTOR_REGEX +
              ")?" +
              "$")

  private val ROW_DATA_START_INDEX = INTERNAL_HEADERS.indexOf("session")
  private val ROW_DATA_END_INDEX = INTERNAL_HEADERS.indexOf("employeeId")

  /**
   * Converts an extracted DIR PDF into normalized tabular output.
   *
   * <p>The resulting rows are prefixed with report metadata, filtered to remove known non-data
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

    // Instructor names are sometimes long enough to wrap to another line
    TableUtils.mergeSandwichedWrapped(
      includedRows,
      INTERNAL_HEADERS.indexOf("instructor"),
      INTERNAL_HEADERS.indexOf("session"),
      INTERNAL_HEADERS.indexOf("instructor") + 1,
    )

    // Very rarely, (there is only one occurrence of this as of writing this) when
    // an instructors name wraps to another line AND spills over to the next page,
    // the wrapping method looks different
    TableUtils.mergeInlineWrapped(
      includedRows,
      INTERNAL_HEADERS.indexOf("instructor"),
      INTERNAL_HEADERS.indexOf("session"),
      INTERNAL_HEADERS.indexOf("instructor") + 1,
    )

    warnAboutAbnormals(includedRows, termCode)

    return TabularOutcome(includedRows, excludedRows)
  }

  /**
   * Processes each extracted page and appends tabularized rows to the included rows set.
   *
   * <p>College and subject information are extracted from page text and attached to each retained
   * row. Rows matching known headers, footers, report metadata, or other non-data content are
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

      val college = TableUtils.findFirstMatch(COLLEGE_PATTERN, pageText)
      val subject = TableUtils.findFirstMatch(SUBJECT_PATTERN, pageText)

      val pageData = page.tabularData
      for (rowIdx in pageData.indices) {
        val row: MutableList<String?> = ArrayList(pageData[rowIdx])
        val rowString = TableUtils.collapseRowToString(row)

        row.add(0, subject)
        row.add(0, college)
        row.add(0, termCode.toString())
        row.add((pageIdx + 1).toString())
        row.add(rowIdx.toString())

        if (
          SKIPPED_PATTERN.matcher(rowString).matches() ||
            (college != null && rowString == TableUtils.removeWhitespace(college)) ||
            (subject != null && rowString == TableUtils.removeWhitespace(subject))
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
   * <p>Validation is performed after metadata columns have been added, but only the original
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
}
