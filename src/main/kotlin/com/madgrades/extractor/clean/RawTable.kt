package com.madgrades.extractor.clean

import com.madgrades.extractor.extract.report.ReportCategory
import java.nio.file.Files
import java.nio.file.Path
import org.apache.commons.csv.CSVFormat

/**
 * One raw CSV written by the extractor, exactly as written: its headers and rows, plus the term and
 * report kind from its file name (`1264-PDGR.csv`).
 */
data class RawTable(
  val file: String,
  val term: Int,
  val kind: ReportCategory,
  val headers: List<String>,
  val rows: List<List<String>>,
) {
  companion object {
    private val NAME = Regex("""(\d{3,4})-(PDGR|DIR)\.csv""")

    /** Whether a file is an extractor result (not an `-excluded` file or anything else). */
    fun isResultFile(path: Path): Boolean = NAME.matches(path.fileName.toString())

    fun read(path: Path): RawTable {
      val file = path.fileName.toString()
      val match = requireNotNull(NAME.matchEntire(file)) { "not an extractor result file: $file" }
      val records =
        Files.newBufferedReader(path).use { reader ->
          CSVFormat.DEFAULT.parse(reader).records.map { it.toList() }
        }
      require(records.isNotEmpty()) { "$file has no header row" }
      return RawTable(
        file = file,
        term = match.groupValues[1].toInt(),
        kind = ReportCategory.valueOf(match.groupValues[2]),
        headers = records.first(),
        rows = records.drop(1),
      )
    }
  }
}

/**
 * One extractor row with its columns renamed to canonical field names, so corrections and
 * normalization never depend on a report format's header spelling.
 *
 * @property fields canonical field name to raw cell value, in the report's column order
 * @property source the CSV file and line, for tracing a value back to its PDF line
 */
data class Row(
  val term: Int,
  val kind: ReportCategory,
  val fields: Map<String, String>,
  val source: String,
) {
  /** The value of a field, or an empty string when this report format doesn't have it. */
  operator fun get(field: String): String = fields[field] ?: ""

  operator fun get(field: Field): String = get(field.key)

  /** A copy with some fields replaced or added. */
  fun with(changes: Map<String, String>): Row = copy(fields = fields + changes)
}
