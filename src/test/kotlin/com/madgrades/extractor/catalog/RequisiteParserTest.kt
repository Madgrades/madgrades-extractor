package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The requisite grammar, on phrasings written the way UW's catalog writes them. */
class RequisiteParserTest {
  private val parser =
    RequisiteParser(
      setOf("COMP SCI", "MATH", "STAT", "CHEM", "PHYSICS", "ECON", "E C E", "A A E"),
      mapOf(
        "COMP SCI 252" to "COMP SCI/E C E 252",
        "E C E 252" to "COMP SCI/E C E 252",
        "COMP SCI 354" to "COMP SCI/E C E 354",
        "E C E 354" to "COMP SCI/E C E 354",
      ),
    )

  private fun r(text: String) = parser.parse(text).tree!!.render()

  @ParameterizedTest
  @CsvSource(
    delimiter = '|',
    quoteCharacter = '`',
    textBlock =
      """
      `MATH 222` | `MATH 222`
      `COMP SCI 300 and (MATH 240 or 340)` | `(COMP SCI 300 AND (MATH 240 OR MATH 340))`
      `MATH 211, 217, 221, or 275` | `(MATH 211 OR MATH 217 OR MATH 221 OR MATH 275)`
      `MATH 112, 114 or 171` | `(MATH 112 OR MATH 114 OR MATH 171)`
      `E C E/COMP SCI 252 and (COMP SCI 300, 302, or 310)` | `(COMP SCI/E C E 252 AND (COMP SCI 300 OR COMP SCI 302 OR COMP SCI 310))`
      `COMP SCI/E C E 354 and 400 or graduate/professional standing` | `((COMP SCI/E C E 354 AND COMP SCI 400) OR STANDING:graduate/professional)`
      `COMP SCI 300 or 302 and (MATH 240 or 340)` | `((COMP SCI 300 OR COMP SCI 302) AND (MATH 240 OR MATH 340))`
      `CHEM 103 or 108, and MATH 112, 114, or 171` | `((CHEM 103 OR CHEM 108) AND (MATH 112 OR MATH 114 OR MATH 171))`
      `(MATH 112 and 113), MATH 114, 171, or placement into MATH 221` | `((MATH 112 AND MATH 113) OR MATH 114 OR MATH 171 OR PLACEMENT:MATH 221)`
      `(ECON 101, 111, or A A E 215) and (MATH 211 or 221)` | `((ECON 101 OR ECON 111 OR A A E 215) AND (MATH 211 OR MATH 221))`
      `Graduate/professional standing` | `STANDING:graduate/professional`
      `Junior or senior standing only` | `STANDING:junior|senior!`
      `Consent of instructor` | `CONSENT:instructor`
      `Graduate/professional standing and consent of instructor` | `(STANDING:graduate/professional AND CONSENT:instructor)`
      `Satisfied Quantitative Reasoning (QR) A requirement` | `GENED:QR-A`
      `Satisfied Communication A` | `GENED:COMM-A`
      `STAT 340 and declared in the Data Science BS` | `(STAT 340 AND PROGRAM:Data Science BS)`
      `MATH 113, 114 or 217 or placement into 221` | `(MATH 113 OR MATH 114 OR MATH 217 OR PLACEMENT:MATH 221)`
      `ECON 301 and 6 credits in ECON` | `(ECON 301 AND CREDITS:6 ECON)`
      `COMP SCI 400 or graduate/ professional standing` | `(COMP SCI 400 OR STANDING:graduate/professional)`
      `A A E 101 (215 prior to Fall 2024), ECON 101, or 111` | `(A A E 101 OR A A E 215[<Fall 2024] OR ECON 101 OR ECON 111)`
      `Declared in Music: Education BM, Music: Performance BM, or Music BA` | `PROGRAM:Music: Education BM|Music: Performance BM|Music BA`
      `MATH 320 or member of the Pre-Masters Mathematics (Visiting International) Program` | `(MATH 320 OR PROGRAM:Pre-Masters Mathematics (Visiting International) Program)`
      `Senior standing and (declared in Agricultural & Applied Economics, B.S. or Agricultural Business Management, B.S.)` | `(STANDING:senior AND PROGRAM:Agricultural & Applied Economics, B.S.|Agricultural Business Management, B.S.)`
      `[ECON 310 or (STAT 240 and 340)], and one of: (ECON 301 or 311)` | `((ECON 310 OR (STAT 240 AND STAT 340)) AND (ECON 301 OR ECON 311))`
      `PHYSICS 201, 207, or (PHYSICS 103 and MATH 217 or 221)` | `(PHYSICS 201 OR PHYSICS 207 OR (PHYSICS 103 AND (MATH 217 OR MATH 221)))`
      `Junior standing or 3 Credits in PHILOS` | `(STANDING:junior OR CREDITS:3 PHILOS)`
      `MATH 234 or concurrent enrollment` | `MATH 234~`
      `MATH 221, or concurrent enrollment in MATH 221` | `(MATH 221 OR CONC[MATH 221])`
      `MATH 221 or 275 or concurrent enrollment. Concurrent enrollment in PHYSICS 249` | `((MATH 221~ OR MATH 275~) AND CONC[PHYSICS 249])`
      `A grade of BC or better in MATH 221` | `MATH 221[>=BC]`
      `Satisfied Communications A, grade of C in PSYCH 202, and grade of C in (PSYCH 210, STAT 324, STAT 340, or STAT 371)` | `(GENED:COMM-A AND PSYCH 202[>=C] AND (PSYCH 210[>=C] OR STAT 324[>=C] OR STAT 340[>=C] OR STAT 371[>=C]))`
      `Junior standing, grade of C in ANATPHY 335 and grade of C in NUTR SCI 332` | `(STANDING:junior AND ANATPHY 335[>=C] AND NUTR SCI 332[>=C])`
      `Grad/prof standing` | `STANDING:graduate/professional`
      `MATH 221 taken prior to Fall 2024 or MATH 222` | `(MATH 221[<Fall 2024] OR MATH 222)`
""",
  )
  fun `reads the tree`(text: String, tree: String) {
    assertThat(r(text)).isEqualTo(tree)
  }

  @Test
  fun `none is its own status`() {
    assertThat(parser.parse("None").status).isEqualTo(ParseStatus.NONE)
    assertThat(parser.parse(null).status).isEqualTo(ParseStatus.NONE)
  }

  @Test
  fun `audience restriction reads fully`() {
    val parsed = parser.parse("ACT SCI 303. Not open to graduate students")
    assertThat(parsed.tree!!.render())
      .isEqualTo("(ACT SCI 303 AND AUDIENCE:Not open to graduate students)")
    assertThat(parsed.status).isEqualTo(ParseStatus.FULL)
  }

  @Test
  fun `concurrent enrollment option marks the course`() {
    assertThat(parser.parse("MATH 234 or concurrent enrollment").tree!!.edges())
      .containsExactly("MATH 234", EdgeKind.REQUIRED)
    assertThat(parser.parse("Concurrent enrollment in PHYSICS 249").tree!!.edges())
      .containsExactly("PHYSICS 249", EdgeKind.CONCURRENT)
  }

  @Test
  fun `concurrent option belongs to the course just before it`() {
    assertThat(r("(MATH 211 or MATH 221) and STAT 240 or concurrent enrollment"))
      .isEqualTo("((MATH 211 OR MATH 221) AND STAT 240~)")
  }

  @Test
  fun `prior completion wins over concurrent for the same course`() {
    assertThat(parser.parse("MATH 221, or concurrent enrollment in MATH 221").tree!!.edges())
      .containsExactly("MATH 221", EdgeKind.ONE_OF)
  }

  @Test
  fun `exclusions are not requisites`() {
    val parsed = parser.parse("MATH 222. Not open to students with credit for MATH 320 or 375")
    assertThat(parsed.tree!!.render()).isEqualTo("MATH 222")
    assertThat(parsed.exclusions).containsExactly("MATH 320", "MATH 375").inOrder()
    assertThat(parsed.status).isEqualTo(ParseStatus.FULL)

    val only = parser.parse("Not open to students with credit for STAT 301, 302, or 371")
    assertThat(only.tree).isNull()
    assertThat(only.exclusions).containsExactly("STAT 301", "STAT 302", "STAT 371").inOrder()
  }

  @Test
  fun `does not fulfill sentence is dropped`() {
    assertThat(r("MATH 217 or 221. MATH 211 or 213 does not fulfill the requisite."))
      .isEqualTo("(MATH 217 OR MATH 221)")
  }

  @Test
  fun `partial keeps the unread text and makes no edges from it`() {
    val parsed =
      parser.parse(
        "Graduate/professional standing and knowledge of undergraduate algorithms comparable to COMP SCI 577"
      )
    assertThat(parsed.status).isEqualTo(ParseStatus.PARTIAL)
    assertThat(parsed.unparsed)
      .containsExactly("knowledge of undergraduate algorithms comparable to COMP SCI 577")
    assertThat(parsed.tree!!.edges()).isEmpty()
  }

  @Test
  fun `unreadable text is unparsed`() {
    assertThat(parser.parse("Introductory course in statistics").status)
      .isEqualTo(ParseStatus.UNPARSED)
  }

  @Test
  fun `edge kinds`() {
    val tree = parser.parse("STAT 240 and (MATH 222 or 276) and COMP SCI 220, 300, or 302").tree!!
    assertThat(tree.edges())
      .containsExactly(
        "STAT 240",
        EdgeKind.REQUIRED,
        "MATH 222",
        EdgeKind.ONE_OF,
        "MATH 276",
        EdgeKind.ONE_OF,
        "COMP SCI 220",
        EdgeKind.ONE_OF,
        "COMP SCI 300",
        EdgeKind.ONE_OF,
        "COMP SCI 302",
        EdgeKind.ONE_OF,
      )
  }

  @Test
  fun `a listing with a stray leading slash never resolves to a blank subject`() {
    val parser = RequisiteParser(setOf("CHICLA", "FOLKLORE", "AMER IND", ""), emptyMap())
    val parsed = parser.parse("CHICLA 201 or /FOLKLORE/AMER IND/CHICLA 102")
    for (course in parsed.tree!!.walk().filterIsInstance<Requisite.Course>()) {
      assertThat(course.code).matches("[A-Z].*")
    }
  }

  @Test
  fun `subjects printed without spaces resolve`() {
    assertThat(r("AAE 215 or ECON 101")).isEqualTo("(A A E 215 OR ECON 101)")
  }

  @Test
  fun `json round trips the tree shape`() {
    val json =
      parser.parse("A grade of BC or better in MATH 221 or concurrent enrollment").tree!!.toJson()
    assertThat(json).contains("\"type\":\"course\"")
    assertThat(json).contains("\"min_grade\":\"BC\"")
  }

  @Test
  fun `parts other than courses carry stable ids`() {
    val json =
      parser
        .parse(
          "Grad/professional standing, consent of instructor, placement into MATH 221, or declared in the Data Science BS"
        )
        .tree!!
        .toJson()
    assertThat(json).contains("\"ids\":[\"standing:graduate-professional\"]")
    assertThat(json).contains("\"id\":\"consent:instructor\"")
    assertThat(json).contains("\"ids\":[\"placement:math-221\"]")
    assertThat(json).contains("\"ids\":[\"program:data-science-bs\"]")
  }

  @Test
  fun `an abbreviated program name takes the id of its longest spelling`() {
    val spellings =
      RequisiteIds.longestSpellings(
        listOf(
          "Capstone Cert in Computer Science for Prof",
          "Capstone Certificate in Computer Sciences for Professionals",
          "Law JD",
        )
      )
    assertThat(spellings["Capstone Cert in Computer Science for Prof"])
      .isEqualTo("Capstone Certificate in Computer Sciences for Professionals")
    assertThat(spellings["Law JD"]).isEqualTo("Law JD")
  }
}
