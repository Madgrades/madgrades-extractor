package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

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
        "STAT 309" to "MATH/STAT 309",
        "STAT 431" to "MATH/STAT 431",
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
      `(MATH 112 and placed out of MATH 113), (MATH 113 and placed out of MATH 112), (MATH 112 and 113), MATH 114, 171, 211, 221, or placement in MATH 221` | `((MATH 112 AND AUDIENCE:placed out of MATH 113) OR (MATH 113 AND AUDIENCE:placed out of MATH 112) OR (MATH 112 AND MATH 113) OR MATH 114 OR MATH 171 OR MATH 211 OR MATH 221 OR PLACEMENT:MATH 221)`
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
      `MATH 221, or concurrent enrollment in MATH 221` | `MATH 221~`
      `MATH 221 or 275 or concurrent enrollment. Concurrent enrollment in PHYSICS 249` | `((MATH 221~ OR MATH 275~) AND CONC[PHYSICS 249])`
      `A grade of BC or better in MATH 221` | `MATH 221[>=BC]`
      `Satisfied Communications A, grade of C in PSYCH 202, and grade of C in (PSYCH 210, STAT 324, STAT 340, or STAT 371)` | `(GENED:COMM-A AND PSYCH 202[>=C] AND (PSYCH 210[>=C] OR STAT 324[>=C] OR STAT 340[>=C] OR STAT 371[>=C]))`
      `Junior standing, grade of C in ANATPHY 335 and grade of C in NUTR SCI 332` | `(STANDING:junior AND ANATPHY 335[>=C] AND NUTR SCI 332[>=C])`
      `Grad/prof standing` | `STANDING:graduate/professional`
      `E C E 320 and 340, graduate/professional standing, or member of Engineering Guest Students` | `((E C E 320 AND E C E 340) OR STANDING:graduate/professional OR PROGRAM:Engineering Guest Students)`
      `Junior standing and (MATH 217 or 221), graduate/professional standing, or declared in Statistics VISP` | `((STANDING:junior AND (MATH 217 OR MATH 221)) OR STANDING:graduate/professional OR PROGRAM:Statistics VISP)`
      `(CHEM 101 and 102, PHYSICS 151, or STAT 381), or graduate standing` | `((CHEM 101 AND CHEM 102) OR PHYSICS 151 OR STAT 381 OR STANDING:graduate)`
      `CHEM 302, 702, declared in Accounting MSB, or the Business Exchange program` | `(CHEM 302 OR CHEM 702 OR PROGRAM:Accounting MSB|the Business Exchange program)`
      `CHEM 561, (ECON 301 or concurrent enrollment), or (STAT 501 or concurrent enrollment)` | `(CHEM 561 OR ECON 301~ OR STAT 501~)`
      `MATH 103, 104, or concurrent enrollment in MATH 103 or 104` | `(MATH 103~ OR MATH 104~)`
      `Concurrent enrollment in MATH 221, 222, or 234` | `CONC[(MATH 221 OR MATH 222 OR MATH 234)]`
      `(MATH 222 or concurrent enrollment in MATH 222) and MATH 234 or concurrent enrollment in MATH 234` | `(MATH 222~ AND MATH 234~)`
      `CHEM 334 or concurrent enrollment (or ECON 334 prior to Fall 2025)` | `(CHEM 334~ OR ECON 334[<Fall 2025])`
      `CHEM 601, 605 (or ECON 605 prior to Fall 2026), 811, and STAT 340` | `(CHEM 601 AND (CHEM 605 OR ECON 605[<Fall 2026]) AND CHEM 811 AND STAT 340)`
      `CHEM 102 or 356 (ECON 102 or 312 prior to Fall 2019)` | `(CHEM 102 OR CHEM 356 OR ECON 102[<Fall 2019] OR ECON 312[<Fall 2019])`
      `MATH 101 or placement into MATH 112; MATH 118 does not fulfill the prerequisite` | `(MATH 101 OR PLACEMENT:MATH 112)`
      `MATH 221 taken prior to Fall 2024 or MATH 222` | `(MATH 221[<Fall 2024] OR MATH 222)`
""",
  )
  fun `reads the tree`(text: String, tree: String) {
    assertThat(r(text)).isEqualTo(tree)
  }

  /**
   * Whole requisites as a Guide edition prints them, one per phrasing the grammar learned from the
   * lines it couldn't fully read, after the edition and course that prints them.
   */
  @ParameterizedTest(name = "{0}")
  @CsvSource(
    delimiter = '|',
    quoteCharacter = '`',
    textBlock =
      """
      `2026-27.2 ECON/FINANCE 300` | `(ECON 101, 111 or A A E 101) and (ACCT I S 100 or 300 or concurrent enrollment) and (GEN BUS 206, 306, ECON 310, MATH 331, STAT/MATH 309, 431, STAT 301, 302, 311, 324, 371 or PSYCH 210 or concur enrollment) or declared undergrad Bus Exchange Program` | `(((ECON 101 OR ECON 111 OR A A E 101) AND (ACCT I S 100~ OR ACCT I S 300~) AND (GEN BUS 206~ OR GEN BUS 306~ OR ECON 310~ OR MATH 331~ OR MATH/STAT 309~ OR MATH/STAT 431~ OR STAT 301~ OR STAT 302~ OR STAT 311~ OR STAT 324~ OR STAT 371~ OR PSYCH 210~)) OR PROGRAM:undergrad Bus Exchange Program)`
      `2026-27.2 HISTORY 336` | `Sophomore standing or 3 credits in HISTORY, ECON, or POLI SCI` | `(STANDING:sophomore OR CREDITS:3 HISTORY, ECON, or POLI SCI)`
      `2026-27.2 ECON/PHILOS 524` | `Sophomore standing and 3 credits of PHILOS or ECON` | `(STANDING:sophomore AND CREDITS:3 PHILOS or ECON)`
      `2026-27.2 JOURN 201` | `Freshman, sophomore, or junior standing only` | `STANDING:freshman|sophomore|junior!`
      `2026-27.2 SOIL SCI 430` | `CHEM 103, 108, 109, 115, or graduate/professional student standing` | `(CHEM 103 OR CHEM 108 OR CHEM 109 OR CHEM 115 OR STANDING:graduate/professional)`
      `2026-27.2 ED PSYCH 744` | `Declared in School Psychology MS, EDS, or PhD` | `PROGRAM:School Psychology MS, EDS, or PhD`
      `2026-27.2 ANTHRO 801` | `Declared in Anthropology MA, MS, PHD, or doctoral minor` | `PROGRAM:Anthropology MA, MS, PHD, or doctoral minor`
      `2026-27.2 ART 176` | `Not open to students declared in Art BS or Art BFA` | `AUDIENCE:Not open to students declared in Art BS or Art BFA`
      `2026-27.2 ENGL 307` | `Junior standing or ENGL 207. Students may not be concurrently enrolled with ENGL 407, 408, 409, 410, 469, 508, or 695` | `((STANDING:junior OR ENGL 207) AND AUDIENCE:Students may not be concurrently enrolled with ENGL 407, 408, 409, 410, 469, 508, or 695)`
      `2026-27.2 GEN BUS 360` | `Satisfied Communications A; no concurrent enrollment with GEN BUS 110 or 120` | `(GENED:COMM-A AND AUDIENCE:no concurrent enrollment with GEN BUS 110 or 120)`
      `2026-27.2 ENGL 100` | `Students required to take the MSN ESLAT cannot enroll until the ESL 118 requirement is satisfied` | `AUDIENCE:Students required to take the MSN ESLAT cannot enroll until the ESL 118 requirement is satisfied`
      `2026-27.2 ANATPHY 337` | `Not open to first-year freshman students` | `AUDIENCE:Not open to first-year freshman students`
      `2026-27.2 M H R 300` | `Open to undergraduates or declared in undergraduate Business Exchange program` | `(AUDIENCE:Open to undergraduates OR PROGRAM:undergraduate Business Exchange program)`
      `2026-27.2 E C E 453` | `(E C E 315 and COMP SCI 300) or graduate/professional standing. Not open to special students or students with credit for E C E 454, 455, or 554.` | `(((E C E 315 AND COMP SCI 300) OR STANDING:graduate/professional) AND AUDIENCE:Not open to special students)`
      `2026-27.2 THEATRE 570` | `THEATRE 270 and THEATRE 370 (or concurrent enrollment in THEATRE 370) or graduate/professional standing` | `((THEATRE 270 AND THEATRE 370~) OR STANDING:graduate/professional)`
      `2026-27.2 CNSR SCI 390` | `Completion of CNSR SCI 275 OR CNSR SCI 111 OR CNSR SCI 321` | `(CNSR SCI 275 OR CNSR SCI 111 OR CNSR SCI 321)`
      `2026-27.2 COMP SCI/E C E 561` | `(MATH 320, 340, 341, 375, or M E/COMP SCI/E C E 532 or concur enroll) and (E C E 331, STAT/MATH 309, 431, STAT 311, 324, 424, MATH 531, or M E 424 prior to Fall 2026), grad/profsnl standing, or decl in Capstone Cert in Computer Sciences for Professionals` | `(((MATH 320~ OR MATH 340~ OR MATH 341~ OR MATH 375~ OR M E 532~) AND (E C E 331 OR MATH/STAT 309 OR MATH/STAT 431 OR STAT 311 OR STAT 324 OR STAT 424 OR MATH 531 OR M E 424[<Fall 2026])) OR STANDING:graduate/professional OR PROGRAM:Capstone Cert in Computer Sciences for Professionals)`
      `2026-27.2 MATH 535` | `(MATH 320, 340, 341, 345, or 375) and (STAT/MATH 309, 431, MATH 531, or STAT 311) and (MATH 322, 341, 375, 421, or 467, or COMP SCI 577), graduate/professional standing, or declared in Mathematics VISP (graduate or undergraduate)` | `(((MATH 320 OR MATH 340 OR MATH 341 OR MATH 345 OR MATH 375) AND (MATH/STAT 309 OR MATH/STAT 431 OR MATH 531 OR STAT 311) AND (MATH 322 OR MATH 341 OR MATH 375 OR MATH 421 OR MATH 467 OR COMP SCI 577)) OR STANDING:graduate/professional OR PROGRAM:Mathematics VISP (graduate or undergraduate))`
      `2026-27.2 DY SCI 378` | `(BIOCHEM 301, 501, BMOLCHEM 314, or concurrent enrollment) and (ZOOLOGY/BIOLOGY 101 and 102), ZOOLOGY/BIOLOGY/BOTANY 151, or (BIOCORE 382, 383, and 384), or graduate/professional standing` | `(((BIOCHEM 301~ OR BIOCHEM 501~ OR BMOLCHEM 314~) AND ((ZOOLOGY 101 AND ZOOLOGY 102) OR ZOOLOGY 151 OR (BIOCORE 382 AND BIOCORE 383 AND BIOCORE 384))) OR STANDING:graduate/professional)`
      `2026-27.2 GENETICS 466` | `(ZOOLOGY/BIOLOGY/BOTANY 151 or BIOCORE 381 or BOTANY/BIOLOGY 130 or ZOOLOGY/BIOLOGY 101 and 102) and (CHEM 104 or CHEM 109 or CHEM 115). Not eligible to enroll if credit earned for GENETICS 467 or 468` | `((ZOOLOGY 151 OR BIOCORE 381 OR BOTANY 130 OR (ZOOLOGY 101 AND ZOOLOGY 102)) AND (CHEM 104 OR CHEM 109 OR CHEM 115))`
      `2025-26.1 ASIALANG 301` | `ASIALANG 202, 212, or 358 (or E ASIAN 202, 214 or 318 prior to Fall 2019) or placement into ASIALANG 301` | `(ASIALANG 202 OR ASIALANG 212 OR ASIALANG 358 OR E ASIAN 202[<Fall 2019] OR E ASIAN 214[<Fall 2019] OR E ASIAN 318[<Fall 2019] OR PLACEMENT:ASIALANG 301)`
      `2026-27.2 FW ECOL 590` | `Declared in Forest Science, junior standing, and FW ECOL 210 (or FW ECOL 658 prior to Fall 2026)` | `(PROGRAM:Forest Science AND STANDING:junior AND (FW ECOL 210 OR FW ECOL 658[<Fall 2026]))`
""",
  )
  fun `reads catalog lines`(source: String, text: String, tree: String) {
    assertWithMessage(source).that(r(text)).isEqualTo(tree)
  }

  @Test
  fun `restrictions naming courses are exclusions`() {
    assertThat(parser.parse("Not open to students who have taken POLI SCI 404").exclusions)
      .containsExactly("POLI SCI 404")
    assertThat(parser.parse("PSYCH 202. Not open to student with credit for PSYCH 160").exclusions)
      .containsExactly("PSYCH 160")
    assertThat(
        parser
          .parse("CHEM 104. Not eligible to enroll if credit earned for GENETICS 467")
          .exclusions
      )
      .containsExactly("GENETICS 467")
  }

  @Test
  fun `a restriction naming no course is kept as printed`() {
    val parsed =
      parser.parse("Not open to students with credit for an ECON course numbered 301 or greater")
    assertThat(parsed.status).isEqualTo(ParseStatus.FULL)
    assertThat(parsed.tree!!.render())
      .isEqualTo(
        "AUDIENCE:Not open to students with credit for an ECON course numbered 301 or greater"
      )
  }

  @Test
  fun `a restriction naming a course the grammar can't read stays unread`() {
    val parsed = parser.parse("Not open to students who have taken Economics 464.")
    assertThat(parsed.status).isEqualTo(ParseStatus.UNPARSED)
    assertThat(parsed.exclusions).isEmpty()
  }

  @Test
  fun `restrictions after a semicolon apply to the whole requisite`() {
    assertThat(r("Junior standing; not open to special students"))
      .isEqualTo("(STANDING:junior AND AUDIENCE:not open to special students)")
  }

  @Test
  fun `a restriction followed by an alternative keeps the alternative`() {
    assertThat(r("Not open to students declared in Art BS, or consent of instructor"))
      .doesNotContain("AND CONSENT")
    val tree = r("ECON 101, no concurrent enrollment in ECON 102, or consent of instructor")
    assertThat(tree).contains("CONSENT:instructor")
    assertThat(tree).doesNotContain("or consent")
  }

  @Test
  fun `not open to undergraduates is not read as open to them`() {
    assertThat(r("Not open to undergraduates")).doesNotContain("AUDIENCE:open")
  }

  @Test
  fun `credits of a course are not credits in a subject`() {
    assertThat(r("3 credits of ECON 301")).doesNotContain("CREDITS")
  }

  @Test
  fun `a pair of courses among alternatives is one alternative`() {
    assertThat(r("(CHEM 103, or ZOOLOGY/BIOLOGY 101 and 102) and CHEM 104"))
      .isEqualTo("((CHEM 103 OR (ZOOLOGY 101 AND ZOOLOGY 102)) AND CHEM 104)")
    assertThat(r("GERMAN 249 and 274 or 284"))
      .isEqualTo("(GERMAN 249 AND (GERMAN 274 OR GERMAN 284))")
  }

  @Test
  fun `credits across subjects list each subject`() {
    assertThat(parser.parse("3 credits in HISTORY, GEOG or ENVIR ST").tree!!.toJson())
      .isEqualTo(
        """{"type":"credits","count":3,"subject":"HISTORY, GEOG or ENVIR ST",""" +
          """"subjects":["HISTORY","GEOG","ENVIR ST"]}"""
      )
    assertThat(parser.parse("6 credits in ECON").tree!!.toJson())
      .isEqualTo("""{"type":"credits","count":6,"subject":"ECON"}""")
  }

  @Test
  fun `a list of credits subjects stops before a course`() {
    assertThat(r("3 credits in ECON or ECON 301")).isEqualTo("(CREDITS:3 ECON OR ECON 301)")
  }

  @Test
  fun `concurrent enrollment restated for another course stays unread`() {
    assertThat(parser.parse("MATH 221 (or concurrent enrollment in MATH 222)").status)
      .isEqualTo(ParseStatus.UNPARSED)
    assertThat(parser.parse("MATH 221 (or concurrent enrollment in calculus)").status)
      .isEqualTo(ParseStatus.UNPARSED)
    assertThat(r("MATH 221 (or concurrent enrollment)")).isEqualTo("MATH 221~")
  }

  @Test
  fun `a term after several subjects' courses is the last one's`() {
    assertThat(r("ECON 101, 111, A A E 101, or 215 prior to Fall 2024"))
      .isEqualTo("(ECON 101 OR ECON 111 OR A A E 101 OR A A E 215[<Fall 2024])")
  }

  /** Readers disagree about these, so the page shows the Guide's own words. */
  @ParameterizedTest
  @ValueSource(
    strings =
      [
        "E C E 203 and (COMP SCI 400 or 367 prior to Fall 2018)",
        "MATH 211 and (ECON 101 and 102) or ECON 111",
        "CHEM 101 or PHYSICS 151 and PHYSICS 152",
        "MATH 112 and 113, 114, or 171",
        "MATH 211, 217 and 221 or CHEM 103",
        "CHEM 311, 324 or concurrent enrollment, graduate standing, or MATH 222",
        "Graduate standing or junior standing and satisfied Quantitative Reasoning (QR) B",
        "Satisfied Quantitative Reasoning (QR) A and CHEM 450, 455, or graduate standing",
        "CHEM 311, (MATH 217 or 221), or graduate standing",
        "MATH 204 or placement into MATH 249, 258, or 262",
        "MATH 204 or placement into MATH 226 or MATH 311",
        "Declared in Mechanical Engineering with senior standing, or CHEM 331",
        "Senior standing; MATH 221",
        "MATH 202; CHEM 310 or 363; or consent of instructor",
        "ECON 303 or equivalent, MATH 211 or equivalent",
        "Grade of C in CHEM 335 and MATH 332",
        "MATH 234, (222 and COMP SCI 240), (222 and 320), or (222 and 340)",
        "Junior standing and ECON 310, or (CHEM 300)",
        "CHEM 103, MATH 221, or concurrent enrollment in MATH 221, and graduate standing",
        "CHEM 103 and MATH 221, 222, or concurrent enrollment",
        "CHEM 103 and MATH 221, 222, or concurrent enrollment in MATH 222",
        "PHYSICS 201, CHEM 103 and 104, or MATH 221",
        "Concurrent enrollment in MATH 221 and CHEM 103",
        "Grade of C or better in MATH 221, 222, and 234",
        "MATH 221 or 222, graduate standing",
        "PHYSICS 201, 207 or 247 and MATH 222",
        "MATH 221; junior standing; and declared in Statistics BS",
        "Placement into MATH 221 or concurrent enrollment",
        "Declared in Kinesiology, and KINES 314 or graduate/professional standing",
        "Sophomore standing, POLI SCI 104 or 140",
        "MATH 221, (PHYSICS 201 or 207), and declared in Statistics or graduate standing, or member " +
          "of Engineering Guest Students",
        "MATH 211 and (ECON 101 and 102) or ECON 111. Not open to graduate students",
        "Declared in Forest Science major with junior or senior standing",
        "MATH 319 or 320, ZOOLOGY 470 or 570, or graduate standing",
        "MATH 221, CHEM 103, and PHYSICS 201 or PHYSICS 207",
        "MATH 221 and 222 or 275 and 276",
        "MATH 221 or MATH 222, CHEM 103, and PHYSICS 201",
        "Grade of C or better in MATH 221, or 222",
        "(PHYSICS 201 and 202) or concurrent enrollment",
      ]
  )
  fun `a grouping printed ambiguously isn't guessed`(text: String) {
    val parsed = parser.parse(text)
    assertThat(parsed.status).isEqualTo(ParseStatus.UNPARSED)
    assertThat(parsed.tree).isEqualTo(Requisite.Unparsed(text, parser.mentions(text)))
  }

  @Test
  fun `a term on one course bars credit for the others`() {
    val parsed =
      parser.parse(
        "MATH 340. Not open to students with credit for CHEM 357 (or CHEM 657 prior to Fall 2026)."
      )
    assertThat(parsed.exclusions).containsExactly("CHEM 357")
    assertThat(parsed.tree!!.render())
      .contains("credit for CHEM 357 (or CHEM 657 prior to Fall 2026)")
  }

  @Test
  fun `a sentence starting with or goes on with the one before`() {
    assertThat(r("MATH 234. Or consent of instructor"))
      .isEqualTo("(MATH 234 OR CONSENT:instructor)")
  }

  @Test
  fun `commas and parentheses inside a program's name don't split it`() {
    fun names(text: String) = (parser.parse(text).tree as Requisite.Program).names
    assertThat(names("Declared in Arabic, Persian, and Turkish Language Institute"))
      .containsExactly("Arabic, Persian, and Turkish Language Institute")
    assertThat(names("Declared in Mathematics VISP (undergraduate or graduate)"))
      .containsExactly("Mathematics VISP (undergraduate or graduate)")
    assertThat(names("Declared in Music: Performance MM, DMA, or Music: Education MM"))
      .containsExactly("Music: Performance MM, DMA", "Music: Education MM")
    assertThat(names("Declared in the Professional or Personal Enrichment Program"))
      .containsExactly("Professional or Personal Enrichment Program")
  }

  @Test
  fun `a bare number after a cross-listed course is found under any of its subjects`() {
    assertThat(r("E C E/COMP SCI 252 or 354"))
      .isEqualTo("(COMP SCI/E C E 252 OR COMP SCI/E C E 354)")
    assertThat(r("CHEM/STAT 200 or 431")).contains("MATH/STAT 431")
  }

  @Test
  fun `credit barred only from before a term is kept as printed`() {
    val parsed =
      parser.parse("MATH 340. Not open to students with credit for CHEM 739 prior to Fall 2024")
    assertThat(parsed.exclusions).isEmpty()
    assertThat(parsed.tree!!.render())
      .isEqualTo(
        "(MATH 340 AND AUDIENCE:Not open to students with credit for CHEM 739 prior to Fall 2024)"
      )
  }

  @Test
  fun `completion of inside an unread phrase stays in its text`() {
    assertThat(parser.parse("Successful completion of all requirements").unparsed)
      .containsExactly("Successful completion of all requirements")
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
      .containsExactly("MATH 221", EdgeKind.REQUIRED)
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
  fun `concurrent enrollment in a requirement that names no course is unparsed`() {
    assertThat(parser.parse("Satisfied Communications A or concurrent enrollment").status)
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
  fun `a program has one id whether its degrees are joined by commas or by or`() {
    val id = "program:music-performance-mm-dma"
    assertThat(RequisiteIds.program("Music: Performance MM or DMA")).isEqualTo(id)
    assertThat(RequisiteIds.program("Music: Performance, MM, DMA")).isEqualTo(id)
    assertThat(RequisiteIds.program("Anthropology MA, MS, PHD, or doctoral minor"))
      .isEqualTo("program:anthropology-ma-ms-phd-doctoral-minor")
    assertThat(RequisiteIds.program("Professional or Personal Enrichment Program"))
      .isEqualTo("program:professional-or-personal-enrichment-program")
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
