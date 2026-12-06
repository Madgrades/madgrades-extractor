package com.madgrades.extractor.report

import com.madgrades.extractor.tabularization.PdfFormat
import com.madgrades.extractor.tabularization.pdfformats.DirFormat1
import com.madgrades.extractor.tabularization.pdfformats.DirFormat2
import com.madgrades.extractor.tabularization.pdfformats.DirFormat3
import com.madgrades.extractor.tabularization.pdfformats.PdgrFormat1
import java.io.File
import java.io.IOException
import java.util.Arrays
import java.util.Collections
import java.util.Locale
import java.util.regex.Pattern
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper

/**
 * Represents a recognized report PDF and its associated metadata.
 *
 * <p>A report consists of a term code, report category, PDF format, and the output files that
 * should be generated when the report is processed.
 */
class Report {

  private val TERM_CODE: Int

  private val REPORT_CATEGORY: ReportCategory

  private val HEADERS: List<String>

  private val PDF_FORMAT: PdfFormat

  /**
   * Creates a report with the specified term code and category.
   *
   * @param termCode the report term code
   * @param reportCategory the report category
   */
  constructor(termCode: Int, reportCategory: ReportCategory) {
    this.TERM_CODE = termCode
    this.REPORT_CATEGORY = reportCategory

    if (reportCategory == ReportCategory.PDGR) {
      this.PDF_FORMAT = PdgrFormat1
      when (termCode) {
        1204 -> { // "S/SD" and "U/UD" instead of just "S" and "U"
          this.HEADERS =
              Collections.unmodifiableList(
                  Arrays.asList(
                      "Term Code",
                      "Academic Group Code",
                      "Subject Short Description",
                      "Subject Code",
                      "Subject Abbreviation",
                      "Course Name",
                      "Course Number",
                      "Section",
                      "# Grades",
                      "Ave GPA",
                      "A",
                      "AB",
                      "B",
                      "BC",
                      "C",
                      "D",
                      "F",
                      "S/SD",
                      "U/UD",
                      "CR",
                      "N",
                      "P",
                      "I",
                      "NW",
                      "NR",
                      "Other",
                      "PDF Page Number",
                      "Tabula Row Index"))
        }
        1032 -> { // "NW" is just "N"
          this.HEADERS =
              Collections.unmodifiableList(
                  Arrays.asList(
                      "Term Code",
                      "Academic Group Code",
                      "Subject Short Description",
                      "Subject Code",
                      "Subject Abbreviation",
                      "Course Name",
                      "Course Number",
                      "Section",
                      "# Grades",
                      "Ave GPA",
                      "A",
                      "AB",
                      "B",
                      "BC",
                      "C",
                      "D",
                      "F",
                      "S/SD",
                      "U/UD",
                      "CR",
                      "N",
                      "P",
                      "I",
                      "N",
                      "NR",
                      "Other",
                      "PDF Page Number",
                      "Tabula Row Index"))
        }
        else -> {
          this.HEADERS =
              Collections.unmodifiableList(
                  Arrays.asList(
                      "Term Code",
                      "Academic Group Code",
                      "Subject Short Description",
                      "Subject Code",
                      "Subject Abbreviation",
                      "Course Name",
                      "Course Number",
                      "Section",
                      "# Grades",
                      "Ave GPA",
                      "A",
                      "AB",
                      "B",
                      "BC",
                      "C",
                      "D",
                      "F",
                      "S",
                      "U",
                      "CR",
                      "N",
                      "P",
                      "I",
                      "NW",
                      "NR",
                      "Other",
                      "PDF Page Number",
                      "Tabula Row Index"))
        }
      }
    } else {
      if ((termCode >= 1066 && termCode <= 1122) || (termCode >= 1126 && termCode <= 1202)) {
        this.PDF_FORMAT = DirFormat1
        when (termCode) {
          1166,
          1172,
          1174,
          1186,
          1192,
          1194 -> { // "Facil ID" instead of "FACILITY_ID"
            this.HEADERS =
                Collections.unmodifiableList(
                    Arrays.asList(
                        "TERM",
                        "SUBJECT",
                        "ACADEMIC_GROUP_CODE",
                        "SUBJECT_SHORT_DESCRIPTION",
                        "SESS",
                        "CAT",
                        "COMP",
                        "SECT",
                        "OFFER",
                        "Time",
                        "M",
                        "T",
                        "W",
                        "R",
                        "F",
                        "S",
                        "X",
                        "Facil ID",
                        "COMB_ENRN",
                        "ENRL_TOT",
                        "EMPLID",
                        "INSTRUCTOR ROLE/NAME",
                        "PDF_PAGE_NUMBER",
                        "TABULA_ROW_INDEX"))
          }
          else -> {
            this.HEADERS =
                Collections.unmodifiableList(
                    Arrays.asList(
                        "TERM",
                        "SUBJECT",
                        "ACADEMIC_GROUP_CODE",
                        "SUBJECT_SHORT_DESCRIPTION",
                        "SESS",
                        "CAT",
                        "COMP",
                        "SECT",
                        "OFFER",
                        "Time",
                        "M",
                        "T",
                        "W",
                        "R",
                        "F",
                        "S",
                        "X",
                        "FACILITY_ID",
                        "COMB_ENRN",
                        "ENRL_TOT",
                        "EMPLID",
                        "INSTRUCTOR ROLE/NAME",
                        "PDF_PAGE_NUMBER",
                        "TABULA_ROW_INDEX"))
          }
        }
      } else if (termCode == 1124) {
        this.PDF_FORMAT = DirFormat2
        this.HEADERS =
            Collections.unmodifiableList(
                Arrays.asList(
                    "Term",
                    "Acad Group",
                    "Subject",
                    "Session",
                    "Category",
                    "Section",
                    "Component",
                    "Start Time",
                    "End Time",
                    "M",
                    "T",
                    "W",
                    "R",
                    "F",
                    "S",
                    "X",
                    "Facil ID",
                    "Comb Enrl",
                    "Tot Enrl",
                    "Emplid",
                    "Instructor Name",
                    "PDF Page Number",
                    "Tabula Row Index"))
      } else {
        this.PDF_FORMAT = DirFormat3
        this.HEADERS =
            Collections.unmodifiableList(
                Arrays.asList(
                    "TERM",
                    "COLLEGE",
                    "SUBJECT",
                    "SESS",
                    "CAT",
                    "COMP",
                    "SECT",
                    "OFFER",
                    "Time",
                    "M",
                    "T",
                    "W",
                    "R",
                    "F",
                    "S",
                    "X",
                    "FACILITY",
                    "COMB ENRN",
                    "ENRL TOT",
                    "EMPLID",
                    "Instructor role / name",
                    "PDF PAGE NUMBER",
                    "TABULA_ROW_INDEX"))
      }
    }
  }

  companion object {
    /*
     * Pattern used to find a PDF Report's Term Code.
     */
    private val TERM_CODE_PATTERN = Pattern.compile("TERM *: *(\\d+)", Pattern.CASE_INSENSITIVE)

    /**
     * Creates a report by inspecting a PDF file.
     *
     * <p>The first page is analyzed to determine the report's term code and category.
     *
     * @param pdfFile the PDF file to inspect
     * @return the identified report
     * @throws IllegalArgumentException if the report type or term code cannot be determined from the
     *     PDF contents
     * @throws IOException if the PDF cannot be read
     */
@Throws(IOException::class)
    fun fromPdf(pdfFile: File): Report {
      PDDocument.load(pdfFile).use { document ->
        val stripper = PDFTextStripper()
        stripper.startPage = 1
        stripper.endPage = 1
        stripper.sortByPosition = true

        val firstPageText = stripper.getText(document)

        val idMatcher = TERM_CODE_PATTERN.matcher(firstPageText)

        val termCode: Int
        if (idMatcher.find()) {
          termCode = Integer.parseInt(idMatcher.group(1))
        } else {
          throw IllegalArgumentException(
            "Could not determine term code for PDF: " + pdfFile.getAbsolutePath()
          )
        }
        if (firstPageText.lowercase(Locale.getDefault()).contains("percentage distribution of grades")) {
          return Report(termCode, ReportCategory.PDGR)
        }
        if (firstPageText.lowercase(Locale.getDefault()).contains("department instructional report")) {
          return Report(termCode, ReportCategory.DIR)
        }
        throw IllegalArgumentException("Unknown report type in PDF: " + pdfFile.getAbsolutePath())
      }
    }
  }

  /**
   * Returns the report's term code.
   *
   * @return the term code
   */

  val termCode: Int
    get() = TERM_CODE

  /**
   * Returns the report category.
   *
   * @return the report category
   */

  val category: ReportCategory
    get() = REPORT_CATEGORY

  /**
   * Returns the headers associated with this report.
   *
   * @return the headers
   */

  val headers: List<String>
    get() = this.HEADERS

  /**
   * Returns the PDF format associated with this report.
   *
   * @return the PDF format
   */

  val pdfFormat: PdfFormat
    get() = PDF_FORMAT

  /**
   * Returns the file to which included rows should be written.
   *
   * @return the included output file
   */

  val resultsFileName: String
    get() = TERM_CODE.toString() + "-" + REPORT_CATEGORY.toString().uppercase(Locale.getDefault()) + ".csv"

  /**
   * Returns the file to which excluded rows should be written.
   *
   * @return the excluded rows output file
   */

  val excludedFileName: String
    get() =
      TERM_CODE.toString() +
        "-" +
        REPORT_CATEGORY.toString().uppercase(Locale.getDefault()) +
        "-excluded.csv"
}
