package com.madgrades.extractor.clean

import com.madgrades.extractor.extract.report.ReportCategory
/**
 * Renames a raw extractor table's columns to [Field] keys, using each field's report headers from
 * the schema ([GradeField], [DirField]).
 */
class ColumnMap(private val fieldByHeader: Map<ReportCategory, Map<String, String>>) {

  /** Renames a raw table's columns to field keys. */
  fun apply(table: RawTable): List<Row> {
    val fields = fieldsFor(table.kind, table.headers, table.file)

    return table.rows.mapIndexed { i, cells ->
      val line = i + 2 // 1-based, after the header row
      require(cells.size == fields.size) {
        "${table.file} line $line has ${cells.size} cells, expected ${fields.size}"
      }
      Row(table.term, table.kind, fields.zip(cells).toMap(), "${table.file}:$line")
    }
  }

  /** The field key of each header, in order. [file] names the source in error messages. */
  fun fieldsFor(kind: ReportCategory, headers: List<String>, file: String): List<String> {
    val byHeader = requireNotNull(fieldByHeader[kind]) { "no headers known for $kind" }
    val seen = mutableMapOf<String, Int>()
    val fields =
      headers.map { header ->
        val occurrence = seen.merge(header, 1, Int::plus)!!
        val key = if (occurrence == 1) header else "$header (${ordinal(occurrence)})"
        requireNotNull(byHeader[key]) {
          "$file: header \"$key\" isn't in the $kind schema (Schema.kt)"
        }
      }
    fields
      .groupingBy { it }
      .eachCount()
      .filterValues { it > 1 }
      .keys
      .firstOrNull()
      ?.let { throw IllegalArgumentException("$file: two headers map to field $it") }
    return fields
  }

  companion object {
    /** The column map the schema defines. */
    val SCHEMA = ColumnMap(ReportCategory.entries.associateWith { kind -> headersOf(kind.fields) })

    internal fun headersOf(fields: List<Field>): Map<String, String> {
      val byHeader = mutableMapOf<String, String>()
      for (field in fields) {
        for (header in field.headers) {
          val previous = byHeader.put(header, field.key)
          require(previous == null) {
            "header \"$header\" belongs to both $previous and ${field.key}"
          }
        }
      }
      return byHeader
    }

    private fun ordinal(n: Int): String =
      n.toString() +
        when {
          n % 100 in 11..13 -> "th"
          n % 10 == 1 -> "st"
          n % 10 == 2 -> "nd"
          n % 10 == 3 -> "rd"
          else -> "th"
        }
  }
}
