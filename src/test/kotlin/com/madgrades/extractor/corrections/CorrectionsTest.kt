package com.madgrades.extractor.corrections

import com.google.common.truth.Truth.assertThat
import com.google.protobuf.TextFormat
import com.madgrades.extractor.clean.Row
import com.madgrades.extractor.extract.report.ReportCategory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CorrectionsTest {

  private fun row(
    term: Int = 1264,
    kind: ReportCategory = ReportCategory.PDGR,
    vararg fields: Pair<String, String>,
  ) = Row(term, kind, fields.toMap(), "test.csv:2")

  private val error = Justification.DataError("wrapped cells")
  private val request = Justification.PersonalRequest("Madgrades/api.madgrades.com#1")

  private val unwrap =
    Rule(id = "unwrap", justification = error, action = Action.Replace(null, Regex("\n"), " "))

  private val splitSections =
    Rule(
      id = "1032-sections",
      justification = Justification.DataError("lecture plus discussion"),
      kind = ReportCategory.PDGR,
      terms = setOf(1032),
      action =
        Action.Assign(
          "section",
          Regex("""(\d{3}) (.+)"""),
          mapOf("section" to "$1", "section_extra" to "$2"),
        ),
    )

  private val removal =
    Rule(
      id = "removal",
      justification = request,
      kind = ReportCategory.DIR,
      conditions = mapOf("instructor_id" to Regex("0*42"), "course_number" to Regex("350")),
      action = Action.Clear(listOf("instructor", "instructor_id")),
    )

  private val wrapped =
    listOf(
      row(fields = arrayOf("course_name" to "Phmceut\nBiotech", "section" to "001")),
      row(fields = arrayOf("course_name" to "Plain", "section" to "002")),
    )

  private fun dir(vararg fields: Pair<String, String>) = row(1272, ReportCategory.DIR, *fields)

  /** A readable summary of a rule, since Regex has no value equality. */
  private fun describe(rule: Rule): String {
    val action =
      when (val a = rule.action) {
        is Action.Replace ->
          "replace ${a.field ?: "*"} /${a.pattern.pattern}/ with '${a.replacement}'"
        is Action.Assign -> "assign ${a.field} /${a.pattern.pattern}/ ${a.assignments}"
        is Action.Clear -> "clear ${a.fields}"
      }
    val where = rule.conditions.map { (f, p) -> "$f=/${p.pattern}/" }
    return "${rule.id} ${rule.justification} kind=${rule.kind} terms=${rule.terms} if=$where $action"
  }

  @Test
  fun `replace edits matching values in every field`() {
    assertThat(Corrections(listOf(unwrap)).apply(ReportCategory.PDGR, 1264, wrapped).first)
      .containsExactly(
        row(fields = arrayOf("course_name" to "Phmceut Biotech", "section" to "001")),
        wrapped[1],
      )
      .inOrder()
  }

  @Test
  fun `replace counts each changed value`() {
    assertThat(Corrections(listOf(unwrap)).apply(ReportCategory.PDGR, 1264, wrapped).second.changes)
      .containsExactly("unwrap", 1)
  }

  @Test
  fun `assign sets fields from the groups of a whole-value match`() {
    assertThat(
        Corrections(listOf(splitSections))
          .apply(
            ReportCategory.PDGR,
            1032,
            listOf(row(1032, fields = arrayOf("section" to "001 301 6"))),
          )
          .first
          .single()
          .fields
      )
      .containsExactly("section", "001", "section_extra", "301 6")
  }

  @Test
  fun `assign leaves values that don't match wholly alone`() {
    val rows = listOf(row(1032, fields = arrayOf("section" to "002")))

    assertThat(Corrections(listOf(splitSections)).apply(ReportCategory.PDGR, 1032, rows).first)
      .isEqualTo(rows)
  }

  @Test
  fun `clear empties fields when every condition matches`() {
    assertThat(
        Corrections(listOf(removal))
          .apply(
            ReportCategory.DIR,
            1272,
            listOf(
              dir(
                "instructor_id" to "0000000042",
                "course_number" to "350",
                "instructor" to "P / SOMEONE",
              )
            ),
          )
          .first
          .single()
          .fields
      )
      .containsExactly("instructor_id", "", "course_number", "350", "instructor", "")
  }

  @Test
  fun `a rule doesn't apply when one condition fails`() {
    val rows =
      listOf(
        dir(
          "instructor_id" to "0000000042",
          "course_number" to "101",
          "instructor" to "P / SOMEONE",
        )
      )

    assertThat(Corrections(listOf(removal)).apply(ReportCategory.DIR, 1272, rows).first)
      .isEqualTo(rows)
  }

  @Test
  fun `a name correction keeps the instructor's role`() {
    val rename =
      Rule(
        id = "rename",
        justification = request,
        conditions = mapOf("instructor_id" to Regex("0*42")),
        action = Action.Replace("instructor", Regex("(?<=^|/ )[^/]*$"), "NEW NAME"),
      )

    assertThat(
        Corrections(listOf(rename))
          .apply(
            ReportCategory.DIR,
            1272,
            listOf(
              dir("instructor_id" to "42", "instructor" to "P / OLD NAME"),
              dir("instructor_id" to "42", "instructor" to "OLD NAME"),
            ),
          )
          .first
          .map { it["instructor"] }
      )
      .containsExactly("P / NEW NAME", "NEW NAME")
      .inOrder()
  }

  @Test
  fun `a rule for another kind or term doesn't run`() {
    assertThat(Corrections(listOf(splitSections)).apply(ReportCategory.PDGR, 1264, wrapped).first)
      .isEqualTo(wrapped)
  }

  @Test
  fun `a data error rule that applies but changes nothing anywhere is stale`() {
    val rules = Corrections(listOf(unwrap))

    assertThat(
        (rules
            .apply(ReportCategory.PDGR, 1262, listOf(row(fields = arrayOf("section" to "x"))))
            .second +
            rules
              .apply(ReportCategory.DIR, 1264, listOf(row(fields = arrayOf("section" to "y"))))
              .second)
          .stale
      )
      .containsExactly("unwrap")
  }

  @Test
  fun `a personal request is never stale`() {
    assertThat(
        Corrections(listOf(removal)).apply(ReportCategory.DIR, 1272, listOf(dir())).second.stale
      )
      .isEmpty()
  }

  @Test
  fun `reports from separate tables add up`() {
    val rules = Corrections(listOf(unwrap))

    assertThat(
        (CorrectionReport.EMPTY +
            rules.apply(ReportCategory.PDGR, 1262, wrapped).second +
            rules.apply(ReportCategory.PDGR, 1264, wrapped).second)
          .changes
      )
      .containsExactly("unwrap", 2)
  }

  @Test
  fun `a rule needs a justification`() {
    assertThrows<IllegalArgumentException> {
      Rule(id = "a", justification = Justification.DataError(" "), action = unwrap.action)
    }
  }

  @Test
  fun `a rule needs an id`() {
    assertThrows<IllegalArgumentException> {
      Rule(id = " ", justification = error, action = unwrap.action)
    }
  }

  @Test
  fun `a rule naming an unknown field is rejected`() {
    assertThat(
        assertThrows<IllegalArgumentException> {
          Rule(id = "a", justification = error, action = Action.Replace("secton", Regex("x"), "y"))
        }
      )
      .hasMessageThat()
      .contains("unknown field secton")
  }

  @Test
  fun `a condition naming an unknown field is rejected`() {
    assertThrows<IllegalArgumentException> {
      Rule(
        id = "a",
        justification = error,
        conditions = mapOf("nope" to Regex("x")),
        action = unwrap.action,
      )
    }
  }

  @Test
  fun `a rule for one kind can't name another kind's field`() {
    assertThrows<IllegalArgumentException> {
      Rule(
        id = "a",
        justification = error,
        kind = ReportCategory.PDGR,
        action = Action.Replace("facility", Regex("x"), ""),
      )
    }
  }

  @Test
  fun `rule ids are unique`() {
    assertThat(assertThrows<IllegalArgumentException> { Corrections(listOf(unwrap, unwrap)) })
      .hasMessageThat()
      .contains("duplicate rule id unwrap")
  }

  @Test
  fun `without drops rules another set already has`() {
    assertThat(
        Corrections(listOf(unwrap, removal)).without(Corrections(listOf(removal))).rules.map {
          it.id
        }
      )
      .containsExactly("unwrap")
  }

  @Test
  fun `parses every kind of rule from textproto in order`() {
    assertThat(
        Corrections.parse(
            """
            rules {
              id: "unwrap"
              data_error { explanation: "wrapped cells" }
              kind: PDGR
              terms: 1032
              replace { every_field {} pattern: "\\n" replacement: " " }
            }
            rules {
              id: "split"
              data_error { explanation: "sections" }
              assign {
                field: "section"
                pattern: "(\\d{3}) (.+)"
                assignments { field: "section" value: "$1" }
              }
            }
            rules {
              id: "removal"
              personal_request { reference: "api#34" }
              conditions { field: "instructor_id" pattern: "0*42" }
              clear { fields: "instructor" }
            }
            """
              .trimIndent()
          )
          .map(::describe)
      )
      .containsExactly(
        "unwrap DataError(explanation=wrapped cells) kind=PDGR terms=[1032] if=[] replace * /\\n/ with ' '",
        "split DataError(explanation=sections) kind=null terms=[] if=[] assign section /(\\d{3}) (.+)/ {section=$1}",
        "removal PersonalRequest(reference=api#34) kind=null terms=[] if=[instructor_id=/0*42/] clear [instructor]",
      )
      .inOrder()
  }

  @Test
  fun `a misspelled textproto field fails to parse`() {
    assertThrows<TextFormat.ParseException> {
      Corrections.parse(
        """rules { id: "x" data_error { explanation: "y" } replace { field: "section" patern: "a" } }"""
      )
    }
  }

  @Test
  fun `a rule without a justification fails to parse`() {
    assertThat(
        assertThrows<IllegalArgumentException> {
          Corrections.parse("""rules { id: "x" clear { fields: "section" } }""")
        }
      )
      .hasMessageThat()
      .contains("needs a justification")
  }

  @Test
  fun `a rule without an action fails to parse`() {
    assertThat(
        assertThrows<IllegalArgumentException> {
          Corrections.parse("""rules { id: "x" data_error { explanation: "y" } }""")
        }
      )
      .hasMessageThat()
      .contains("needs replace, assign or clear")
  }

  @Test
  fun `a replace without a target fails to parse`() {
    assertThat(
        assertThrows<IllegalArgumentException> {
          Corrections.parse(
            """rules { id: "x" data_error { explanation: "y" } replace { pattern: "a" } }"""
          )
        }
      )
      .hasMessageThat()
      .contains("replace needs a target")
  }

  @Test
  fun `the built-in personal requests match by instructor id, never by name`() {
    assertThat(
        BuiltInCorrections.personalRequests.rules
          .filterNot { "instructor_id" in it.conditions }
          .map { it.id }
      )
      .isEmpty()
  }

  @Test
  fun `the built-in personal requests apply to raw rows`() {
    val headers =
      listOf(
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
        "TABULA_ROW_INDEX",
      )
    val row: MutableList<String?> =
      mutableListOf(
        "1272",
        "L&S",
        "X (1)",
        "A1",
        "101",
        "LEC",
        "001",
        "1",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "1",
        "0003220968",
        "P / SOMEONE",
        "1",
        "1",
      )

    BuiltInCorrections.applyToRaw(ReportCategory.DIR, 1272, headers, listOf(row))

    assertThat(row.subList(19, 21)).containsExactly("", "").inOrder()
  }

  @Test
  fun `the built-in data error rules are all suggested fixes`() {
    assertThat(BuiltInCorrections.dataErrors.rules.filter { it.isPersonalRequest }).isEmpty()
  }
}
