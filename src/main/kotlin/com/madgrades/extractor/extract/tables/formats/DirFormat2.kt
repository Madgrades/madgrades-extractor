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
 * Tabularizes Department Instructional Report (DIR) PDFs that use the second supported DIR layout.
 *
 * <p>This format is used for reports with term code 1124. During tabularization, academic group and
 * subject metadata are extracted from each page, non-data rows such as report headers and footers
 * are filtered out, and the remaining table rows are annotated with the report term code and source
 * PDF page number.
 *
 * <p>Because subject and academic group values are not repeated on every data row in this format,
 * those values are cascaded downward after extraction to populate blank cells.
 *
 * <p>Rows that do not match known report structure are retained in the output but may be reported
 * through {@link AbnormalRowLogger} when abnormal-row logging is enabled.
 */
object DirFormat2 : PdfFormat {

  val INTERNAL_HEADERS: List<String> =
      Collections.unmodifiableList(
          Arrays.asList(
              "term",
              "academicGroup",
              "subject",
              "session",
              "category",
              "section",
              "component",
              "startTime",
              "endTime",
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
              57.0f, 80.0f, 99.0f, 123.0f, 177.0f, 250.0f, 286.0f, 305.0f, 324.0f, 340.0f, 357.0f,
              373.0f, 389.0f, 437.0f, 488.0f, 526.0f, 578.0f))

  // Page-wide data patterns
  private val ACAD_GROUP_PATTERN: Pattern =
      Pattern.compile("Acad Group: *([A-Z\\p{S}\\p{P}]+)\n")
  private val SUBJECT_PATTERN: Pattern = Pattern.compile("Subject: *(.*\\( *\\d{3} *\\))")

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
              "^.*" +
              DirPatterns.U_TACS_REGEX +
              ".*$|" +
              "^FacilIDCombEnrlTotEnrlEmplidInstructorName$|" + // headers
              "^" +
              DirPatterns.ACAD_GROUP_OR_COLLEGE_REGEX +
              "$|" +
              "^" +
              DirPatterns.SUBJECT_REGEX +
              "$|" +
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
              SharedPatterns.SECTION_REGEX +
              DirPatterns.COMPONENT_REGEX +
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
   * content, and validated against the expected structure for this report format. Academic group
   * and subject values are cascaded downward to fill rows where those values are omitted by the
   * source report.
   *
   * @param extractedPdf the extracted PDF contents
   * @param termCode the report term code
   * @return the tabularized included and excluded rows
   */
  override fun tabularize(extractedPdf: ExtractedPdf, termCode: Int): TabularOutcome {
    val includedRows: MutableList<MutableList<String?>> = ArrayList()
    val excludedRows: MutableList<MutableList<String?>> = ArrayList()

    tabularizePages(extractedPdf, termCode, includedRows, excludedRows)

    // Academic Group Code and Subject are not on every page in this format of DIR
    TableUtils.cascadeDown(includedRows, INTERNAL_HEADERS.indexOf("academicGroup"))
    TableUtils.cascadeDown(includedRows, INTERNAL_HEADERS.indexOf("subject"))

    warnAboutAbnormals(includedRows, termCode)

    return TabularOutcome(includedRows, excludedRows)
  }

  /**
   * Processes each extracted page and appends tabularized rows to the included rows set.
   *
   * <p>Academic group and subject information are extracted from page text and attached to each
   * retained row. Rows matching known headers, footers, report metadata, or other non-data content
   * are written to {@code excludedRows} instead of the final output.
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

      val acadGroup = TableUtils.findFirstMatch(ACAD_GROUP_PATTERN, pageText)
      val subject = TableUtils.findFirstMatch(SUBJECT_PATTERN, pageText)

      val pageData = page.tabularData
      for (rowIdx in pageData.indices) {
        val row: MutableList<String?> = ArrayList(pageData[rowIdx])
        val rowString = TableUtils.collapseRowToString(row)

        row.add(0, subject)
        row.add(0, acadGroup)
        row.add(0, termCode.toString())
        row.add((pageIdx + 1).toString())
        row.add(rowIdx.toString())

        if (SKIPPED_PATTERN.matcher(rowString).matches()) {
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
