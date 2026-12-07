package com.madgrades.extractor.corrections

import com.madgrades.extractor.clean.ColumnMap
import com.madgrades.extractor.clean.Row
import com.madgrades.extractor.extract.report.ReportCategory

/**
 * The corrections that ship with the extractor, from `corrections.textproto` in its resources.
 *
 * Personal requests always apply, to raw output and to clean, so a person's request is honored
 * however the tool is run. Data error rules are the suggested fixes: clean applies them unless told
 * not to.
 */
object BuiltInCorrections {
  private const val RESOURCE = "/madgrades/extractor/corrections.textproto"

  val all: Corrections by lazy {
    val text =
      requireNotNull(BuiltInCorrections::class.java.getResourceAsStream(RESOURCE)) {
          "missing $RESOURCE"
        }
        .use { String(it.readBytes(), Charsets.UTF_8) }
    Corrections(Corrections.parse(text))
  }

  val personalRequests: Corrections by lazy {
    Corrections(all.rules.filter { it.isPersonalRequest })
  }

  val dataErrors: Corrections by lazy { Corrections(all.rules.filterNot { it.isPersonalRequest }) }

  /**
   * Applies the personal requests to raw extractor rows in place. Rows are matched to fields
   * through the schema by [headers]; cells a rule doesn't change are left exactly as they were.
   */
  fun applyToRaw(
    kind: ReportCategory,
    term: Int,
    headers: List<String>,
    rows: List<MutableList<String?>>,
  ) {
    val fields = ColumnMap.SCHEMA.fieldsFor(kind, headers, "$term-$kind")
    val asRows = rows.map { cells ->
      Row(term, kind, fields.zip(cells.map { it ?: "" }).toMap(), "$term-$kind")
    }
    val (corrected, _) = personalRequests.apply(kind, term, asRows)
    for ((cells, row) in rows.zip(corrected)) {
      fields.forEachIndexed { i, field ->
        if (row[field] != (cells[i] ?: "")) cells[i] = row[field]
      }
    }
  }
}
