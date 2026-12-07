package com.madgrades.extractor.corrections

import com.google.protobuf.TextFormat
import com.madgrades.extractor.clean.Row
import com.madgrades.extractor.clean.fields
import com.madgrades.extractor.corrections.config.Corrections as CorrectionsProto
import com.madgrades.extractor.corrections.config.ReportKind
import com.madgrades.extractor.corrections.config.Rule as RuleProto
import com.madgrades.extractor.extract.report.ReportCategory

/** Why a rule changes the data. Mirrors the `justification` oneof in corrections.proto. */
sealed interface Justification {
  /** The report or extraction got something wrong; the rule restores what's true. */
  data class DataError(val explanation: String) : Justification

  /**
   * Someone asked for their data to be changed or removed; the data was accurate. These rules ship
   * with the extractor and always apply. [reference] says where the request was made.
   */
  data class PersonalRequest(val reference: String) : Justification
}

/** What a rule does. Mirrors the `action` oneof in corrections.proto. */
sealed interface Action {
  /** Replaces every match of [pattern] in one field ([field]) or, when null, in every field. */
  data class Replace(val field: String?, val pattern: Regex, val replacement: String) : Action

  /** When [field]'s whole value matches [pattern], assigns fields, expanding `$1`-style groups. */
  data class Assign(val field: String, val pattern: Regex, val assignments: Map<String, String>) :
    Action

  /** Empties [fields]. */
  data class Clear(val fields: List<String>) : Action
}

/**
 * One correction: where it applies, what it does, and why.
 *
 * @property kind report kind it applies to, or null for both
 * @property terms terms it applies to; empty for all
 * @property conditions fields whose whole value must match for the rule to apply
 */
data class Rule(
  val id: String,
  val justification: Justification,
  val kind: ReportCategory? = null,
  val terms: kotlin.collections.Set<Int> = emptySet(),
  val conditions: Map<String, Regex> = emptyMap(),
  val action: Action,
) {
  init {
    require(id.isNotBlank()) { "a rule needs an id" }
    val text =
      when (justification) {
        is Justification.DataError -> justification.explanation
        is Justification.PersonalRequest -> justification.reference
      }
    require(text.isNotBlank()) { "rule $id needs a justification" }
    val known =
      (kind?.let(::listOf) ?: ReportCategory.entries)
        .flatMap { k -> k.fields.map { it.key } }
        .toSet()
    val named =
      conditions.keys +
        when (action) {
          is Action.Replace -> listOfNotNull(action.field)
          is Action.Assign -> listOf(action.field) + action.assignments.keys
          is Action.Clear -> action.fields
        }
    for (field in named) {
      require(field in known) { "rule $id: unknown field $field (see Schema.kt)" }
    }
  }

  val isPersonalRequest: Boolean
    get() = justification is Justification.PersonalRequest

  fun appliesTo(kind: ReportCategory, term: Int): Boolean =
    (this.kind == null || this.kind == kind) && (terms.isEmpty() || term in terms)

  /** This rule applied to one row: the row, changed or not, and how many values changed. */
  internal fun applyTo(row: Row): Pair<Row, Int> {
    if (!conditions.all { (field, pattern) -> pattern.matches(row[field]) }) return row to 0
    return when (action) {
      is Action.Assign -> {
        val m = action.pattern.matchEntire(row[action.field])
        val values = m?.let {
          action.assignments.mapValues { (_, template) -> expand(template, it) }
        }
        if (values != null && values.any { (k, v) -> row[k] != v }) row.with(values) to 1
        else row to 0
      }
      is Action.Replace ->
        changed(row, (action.field?.let(::setOf) ?: row.fields.keys)) {
          action.pattern.replace(row[it], action.replacement)
        }
      is Action.Clear -> changed(row, action.fields.toSet()) { "" }
    }
  }

  private fun changed(row: Row, fields: Set<String>, value: (String) -> String): Pair<Row, Int> {
    val changes = fields.associateWith(value).filter { (k, v) -> v != row[k] }
    return row.with(changes) to changes.size
  }

  private fun expand(template: String, m: MatchResult): String =
    GROUP_REF.replace(template) { ref -> m.groupValues[ref.groupValues[1].toInt()] }

  private companion object {
    val GROUP_REF = Regex("""\$(\d)""")
  }
}

/**
 * How the rules played out: per-rule change counts and which data error rules applied to at least
 * one report. Reports from separate tables add up with [plus].
 */
data class CorrectionReport(
  val changes: Map<String, Int>,
  val inScope: kotlin.collections.Set<String>,
) {
  operator fun plus(other: CorrectionReport) =
    CorrectionReport(
      (changes.keys + other.changes.keys).associateWith {
        (changes[it] ?: 0) + (other.changes[it] ?: 0)
      },
      inScope + other.inScope,
    )

  /**
   * Data error rules that applied to at least one report but changed nothing: stale and should go.
   * Personal requests are never stale: most reports don't mention the person at all.
   */
  val stale: List<String>
    get() = changes.filter { (id, n) -> id in inScope && n == 0 }.keys.toList()

  companion object {
    val EMPTY = CorrectionReport(emptyMap(), emptySet())
  }
}

/**
 * Correction rules, in order. Applying them is a pure function: rows in, corrected rows and a
 * [CorrectionReport] out.
 */
class Corrections(val rules: List<Rule>) {
  init {
    rules
      .groupingBy { it.id }
      .eachCount()
      .filterValues { it > 1 }
      .keys
      .firstOrNull()
      ?.let { throw IllegalArgumentException("duplicate rule id $it") }
  }

  operator fun plus(other: Corrections) = Corrections(rules + other.rules)

  /**
   * These rules minus any with the same id in [other], so the two can be added without clashing.
   */
  fun without(other: Corrections) =
    Corrections(rules.filter { r -> other.rules.none { it.id == r.id } })

  fun apply(kind: ReportCategory, term: Int, rows: List<Row>): Pair<List<Row>, CorrectionReport> {
    var current = rows
    val changes = rules.associate { it.id to 0 }.toMutableMap()
    val inScope = mutableSetOf<String>()
    for (rule in rules.filter { it.appliesTo(kind, term) }) {
      if (!rule.isPersonalRequest) inScope += rule.id
      val results = current.map(rule::applyTo)
      current = results.map { it.first }
      changes[rule.id] = results.sumOf { it.second }
    }
    return current to CorrectionReport(changes, inScope)
  }

  companion object {
    /** Parses textproto rules. Unknown fields are parse errors. */
    internal fun parse(text: String): List<Rule> {
      val builder = CorrectionsProto.newBuilder()
      TextFormat.getParser().merge(text, builder)
      return builder.rulesList.map(::fromProto)
    }

    internal fun fromProto(rule: RuleProto): Rule =
      Rule(
        id = rule.id,
        justification =
          when (rule.justificationCase) {
            RuleProto.JustificationCase.DATA_ERROR ->
              Justification.DataError(rule.dataError.explanation)
            RuleProto.JustificationCase.PERSONAL_REQUEST ->
              Justification.PersonalRequest(rule.personalRequest.reference)
            else -> throw IllegalArgumentException("rule ${rule.id} needs a justification")
          },
        kind =
          when (rule.kind) {
            ReportKind.PDGR -> ReportCategory.PDGR
            ReportKind.DIR -> ReportCategory.DIR
            else -> null
          },
        terms = rule.termsList.toSet(),
        conditions = rule.conditionsList.associate { it.field to Regex(it.pattern) },
        action =
          when (rule.actionCase) {
            RuleProto.ActionCase.REPLACE ->
              with(rule.replace) {
                require(hasField() || hasEveryField()) {
                  "rule ${rule.id}: replace needs a target"
                }
                Action.Replace(if (hasField()) field else null, Regex(pattern), replacement)
              }
            RuleProto.ActionCase.ASSIGN ->
              with(rule.assign) {
                Action.Assign(
                  field,
                  Regex(pattern),
                  assignmentsList.associate { it.field to it.value },
                )
              }
            RuleProto.ActionCase.CLEAR -> Action.Clear(rule.clear.fieldsList)
            else -> throw IllegalArgumentException("rule ${rule.id} needs replace, assign or clear")
          },
      )
  }
}
