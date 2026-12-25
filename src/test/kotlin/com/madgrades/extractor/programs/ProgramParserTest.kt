package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ProgramParserTest {
  private fun parse(vararg sections: Pair<String, List<TableLine>>) =
    read(*sections.map { (heading, rows) -> Section(heading, rows) }.toTypedArray())

  /** A table under a [heading] set [size] points, with the paragraphs [asks] between them. */
  private data class Section(
    val heading: String,
    val rows: List<TableLine>,
    val asks: List<String> = emptyList(),
    val size: Int = 14,
  )

  private fun read(vararg sections: Section): Programs {
    val headings = mutableListOf(HeadingLine(1, 10, 1, 18, "Economics, BA"))
    val prose = mutableListOf<ProseLine>()
    val tables = mutableListOf<TableLine>()
    var line = 3
    sections.forEachIndexed { table, section ->
      headings += HeadingLine(line++, 10, 1, section.size, section.heading)
      section.asks.forEach { prose += ProseLine(line++, 10, 1, true, it) }
      section.rows.forEachIndexed { row, it ->
        tables += it.copy(line = line++, table = table + 1, row = row + 1)
      }
      line++
    }
    return ProgramParser.parse(
      RawPrograms(
        listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
        headings,
        prose,
        tables,
      )
    )
  }

  /** A line that starts a row. */
  private fun row(code: String, title: String = "", credits: String = "", indent: Int = 0) =
    TableLine(0, 0, 0, 10, 1, indent, false, true, code, title, credits)

  /** A line that goes on with the row above. */
  private fun wrapped(code: String, title: String = "") = row(code, title).copy(start = false)

  /** Each group's label and rule, with the courses of its items. */
  private fun Programs.lists() = groups.map { group ->
    Triple(
      group.label,
      group.rule,
      items.filter { it.group == group.group }.map { it.courses.joinToString(" & ") },
    )
  }

  @Test
  fun `ends a choice at a course set further left`() {
    val programs =
      parse(
        "ELECTIVES" to
          listOf(
            row("Select one of the following:", credits = "3"),
            row("ECON 330", "Money and Banking", indent = 11),
            row("ECON 390", "Topics", indent = 11),
            row("ECON 400", "Econometrics", "4"),
          )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple(
          "Select one of the following:",
          GroupRule.Courses(1),
          listOf("ECON 330", "ECON 390"),
        ),
        Triple("", null, listOf("ECON 400")),
      )
      .inOrder()
  }

  @Test
  fun `keeps a course set too far left in the middle of a list`() {
    val programs =
      parse(
        "ELECTIVES" to
          listOf(
            row("Complete 24 credits from the following:", credits = "24"),
            row("BOTANY 300", "Plant Anatomy", indent = 11),
            row("BOTANY 460", "General Ecology", "4"),
            row("BOTANY 500", "Plant Physiology", indent = 11),
          )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple(
          "Complete 24 credits from the following:",
          GroupRule.Credits(24),
          listOf("BOTANY 300", "BOTANY 460", "BOTANY 500"),
        )
      )
  }

  @Test
  fun `takes a rule from the paragraph above a table`() {
    val programs =
      read(
        Section(
          "ELECTIVES",
          listOf(row("ECON 330", "Money and Banking", "3"), row("ECON 390", "Topics", "3")),
          asks = listOf("Complete one course from:"),
        )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple("Complete one course from:", GroupRule.Courses(1), listOf("ECON 330", "ECON 390"))
      )
  }

  @Test
  fun `a paragraph that picks between sequences gives the courses of one no rule`() {
    val programs =
      read(
        Section(
          "Sequence 1",
          listOf(row("BOTANY 130", "General Botany", "5"), row("ZOOLOGY 101", "Animals", "3")),
          asks = listOf("Complete one of the following sequences:"),
        )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null)
  }

  @Test
  fun `a paragraph above several lists gives the first no rule`() {
    val programs =
      read(
        Section(
          "MAJOR REQUIREMENTS",
          listOf(
            row("ECON 301", "Intermediate Microeconomics", "4"),
            row("Complete one of the following:", credits = "3"),
            row("ECON 330", "Money and Banking", indent = 11),
            row("ECON 390", "Topics", indent = 11),
          ),
          asks = listOf("Complete a minimum of 43 credits."),
        )
      )
    assertThat(programs.groups.map { it.rule })
      .containsExactly(null, GroupRule.Courses(1))
      .inOrder()
  }

  @Test
  fun `courses whose credits add up to the total are all required`() {
    val rows =
      listOf(
        row("ECON 301", "Intermediate Microeconomics", "4"),
        row("ECON 302", "Intermediate Macroeconomics", "4"),
      )
    val total = row("Total Credits", credits = "8")
    assertThat(parse("CORE" to rows + total).groups.map { it.rule }).containsExactly(GroupRule.All)
    assertThat(parse("CORE" to rows).groups.map { it.rule }).containsExactly(null)
    val choice = listOf(row("Choose from the following courses:")) + rows + total
    assertThat(parse("CORE" to choice).groups.map { it.rule }).containsExactly(null)
  }

  @Test
  fun `one sequence of several isn't required for adding up to its total`() {
    val programs =
      read(
        Section(
          "INTRODUCTORY BIOLOGY",
          listOf(
            row("BOTANY 130", "General Botany", "5"),
            row("ZOOLOGY 101", "Animals", "3"),
            row("Total Credits", credits = "8"),
          ),
          asks = listOf("Complete one of the following sequences:"),
        )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null)
  }

  @Test
  fun `a rule its courses can't meet covers more than them`() {
    val courses =
      listOf(
        row("MATH 221", "Calculus 1", "5", indent = 11),
        row("MATH 222", "Calculus 2", "4", indent = 11),
      )
    fun rule(label: String) =
      parse("MINOR" to listOf(row(label)) + courses).groups.map { it.rule }.single()
    assertThat(rule("Complete 28 credits:")).isNull()
    assertThat(rule("Complete three courses:")).isNull()
    assertThat(rule("Complete 9 credits:")).isEqualTo(GroupRule.Credits(9))
  }

  @Test
  fun `a choice that goes on to any course of a subject states no rule`() {
    val programs =
      parse(
        "ELECTIVES" to
          listOf(
            row("Complete one of the following:"),
            row("DANCE 211", "Technique", "2", indent = 11),
            row("Any THEATRE course", indent = 11),
          )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null, null)
  }

  @Test
  fun `a footnote that names a course isn't one`() {
    val programs =
      parse(
        "ELECTIVES" to
          listOf(
            row("Complete one of the following:"),
            row("GEOSCI 430", "Structural Geology", "3", indent = 11),
            row("GEOSCI 430", "(https://guide.wisc.edu/?P=GEOSCI%20430) may be taken"),
          )
      )
    assertThat(programs.items).hasSize(1)
  }

  @Test
  fun `any course in a range with credits of its own is a requirement by itself`() {
    val programs =
      parse(
        "MINOR" to
          listOf(
            row("Complete any Political Science course numbered 100-199 (one course)", "", "3"),
            row("POLI SCI 205", "American Politics", "3"),
          )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null, null)
    assertThat(programs.items.single().group).isEqualTo(2)
  }

  @Test
  fun `a note that lets courses below count too leaves the list above no rule`() {
    val programs =
      parse(
        "DEPTH" to
          listOf(
            row("Complete one course from the following:"),
            row("AN SCI 515", "Meat", "3", indent = 11),
            row("Up to 3 credits from courses listed below can go toward the required credits:"),
            row("AN SCI 399", "Problems", "1-3", indent = 11),
          )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null, null)
  }

  @Test
  fun `an unsure paragraph beside a sure one leaves the table no rule`() {
    val programs =
      read(
        Section(
          "LABORATORY COURSE",
          listOf(row("MCDB 505", "Laboratory", "2"), row("MCDB 506", "Laboratory", "2")),
          asks =
            listOf(
              "Complete 2 credits minimum:",
              "Students who complete at least 4 credits of Independent Study fulfill both:",
            ),
        )
      )
    assertThat(programs.groups.map { it.rule }).containsExactly(null)
  }

  private fun table(vararg codes: String) = codes.map { row(it, "Title", "3") }

  @Test
  fun `one course from each area is one from each heading's table`() {
    val programs =
      read(
        Section(
          "RELATED AREAS",
          emptyList(),
          listOf("15 credits and one course from each of the following areas:"),
        ),
        Section("Psychology", table("PSYCH 202", "HDFS 262"), size = 12),
        Section("Statistics", table("STAT 301", "STAT 371"), size = 12),
        Section("Biology (6 credits)", table("BIOLOGY 101", "BIOLOGY 102"), size = 12),
        Section("Research Methods", table("SOC 357", "SOC 358"), size = 12),
        Section("ELECTIVES", table("ECON 301", "ECON 302")),
      )
    assertThat(programs.groups.associate { it.section to it.rule })
      .containsExactly(
        "RELATED AREAS",
        null,
        "Psychology",
        GroupRule.Courses(1),
        "Statistics",
        GroupRule.Courses(1),
        "Biology (6 credits)",
        null,
        "Research Methods",
        null,
        "ELECTIVES",
        null,
      )
  }

  @Test
  fun `a choice above a heading is about its table when it's the only one`() {
    val ask = listOf("Select one course from the following:")
    val history = Section("HISTORY COURSES", table("HISTORY 101", "HISTORY 102"), size = 12)
    val one = read(Section("EUROPEAN HISTORY", emptyList(), ask), history)
    assertThat(one.groups.map { it.rule }).containsExactly(null, GroupRule.Courses(1)).inOrder()

    val asian = Section("ASIAN COURSES", table("ASIAN 101", "ASIAN 102"), size = 12)
    val two = read(Section("NON-WESTERN HISTORY", emptyList(), ask), history, asian)
    assertThat(two.groups.map { it.rule }).containsExactly(null, null, null)

    val credits = read(Section("EUROPEAN HISTORY (4 CREDITS)", emptyList(), ask), history)
    assertThat(credits.groups.map { it.rule }).containsExactly(null, null)

    val abroad = Section("Study Abroad", emptyList(), listOf("Take a program abroad."), 12)
    val options = read(Section("LANGUAGE", emptyList(), ask), history, abroad)
    assertThat(options.groups.map { it.rule }).containsExactly(null, null)
  }

  @Test
  fun `one from each area states no rule beside another instruction`() {
    val asks =
      listOf("Courses from two of the three areas are required.", "Take one course from each area:")
    val programs =
      read(
        Section("AREAS", emptyList(), asks),
        Section("Psychology", table("PSYCH 202", "HDFS 262"), size = 12),
        Section("Statistics", table("STAT 301", "STAT 371"), size = 12),
      )
    assertThat(programs.groups.map { it.rule }.toSet()).containsExactly(null)
  }

  @Test
  fun `a course marked required is all only when it's one course`() {
    fun rule(vararg codes: String) =
      parse("REQUIREMENTS" to listOf(row("Core Course (Required)")) + table(*codes))
        .groups
        .single()
        .rule
    assertThat(rule("STAT 301")).isEqualTo(GroupRule.All)
    assertThat(rule("STAT 301", "STAT 371")).isNull()
  }

  @Test
  fun `a bare or joins the courses around it`() {
    val programs =
      parse(
        "CORE" to
          listOf(
            row("CBE 320", "Transport Phenomena", "4"),
            row("or"),
            row("M E 363", "Fluid Dynamics"),
          )
      )
    assertThat(programs.items.map { Triple(it.item, it.alternative, it.courses) })
      .containsExactly(Triple(1, 1, listOf("CBE 320")), Triple(1, 2, listOf("M E 363")))
      .inOrder()
  }

  @Test
  fun `leaves out advice, honors and college-wide tables`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to listOf(row("ECON 301", "Intermediate Microeconomics", "4")),
        "PREPARATION FOR PHD PROGRAMS IN ECONOMICS" to listOf(row("MATH 521", "Analysis I", "3")),
        "HONORS IN THE MAJOR REQUIREMENTS" to listOf(row("ECON 580", "Honors Seminar", "3")),
        "CALS First-Year Seminars" to listOf(row("INTER-AG 155", "Seminar", "1")),
        "Recommended Electives" to listOf(row("ECON 390", "Topics", "3")),
      )
    assertThat(programs.items.map { it.courses }).containsExactly(listOf("ECON 301"))
  }

  @Test
  fun `reads an alternative whose code wraps after a slash`() {
    val programs =
      parse(
        "FOUNDATIONAL DATA SCIENCE COURSES" to
          listOf(
            row("Data Ethics: choose one from the following"),
            row("L I S 461", "Data and Algorithms: Ethics and", "3-4"),
            row("or E C E/", "Ethics of Data for Engineers"),
            wrapped("I SY E 570"),
          )
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly("Data Ethics: choose one from the following")
    assertThat(programs.items.map { it.item to it.courses })
      .containsExactly(1 to listOf("L I S 461"), 1 to listOf("E C E/I SY E 570"))
      .inOrder()
  }

  @Test
  fun `joins a note under a label that states a rule to that label`() {
    val programs =
      parse(
        "Linear Algebra" to
          listOf(
            row("Choose one from the following:", "", "3"),
            row("Only one linear algebra course may count towards the data science major"),
            row("MATH 340", "Elementary Matrix and Linear Algebra"),
            row("MATH 341", "Linear Algebra"),
          )
      )
    assertThat(programs.groups.map { it.label to it.rule })
      .containsExactly(
        "Choose one from the following: Only one linear algebra course may count towards the " +
          "data science major" to GroupRule.Courses(1)
      )
  }

  @Test
  fun `a heading with no table is read in its place`() {
    val programs =
      read(
        Section("REQUIREMENTS FOR THE MAJOR", emptyList(), size = 16),
        Section("CORE", listOf(row("ECON 301", "Microeconomics", "4")), size = 12),
        Section(
          "ELECTIVES",
          emptyList(),
          asks = listOf("Additional ECON courses to attain 30 credits in the major."),
          size = 12,
        ),
        Section("CAPSTONE", listOf(row("ECON 580", "Honors Tutorial", "3")), size = 12),
      )
    assertThat(programs.groups.map { Triple(it.section, it.label, it.rule) })
      .containsExactly(
        Triple("CORE", "", null),
        Triple("ELECTIVES", "Additional ECON courses to attain 30 credits in the major.", null),
        Triple("CAPSTONE", "", null),
      )
      .inOrder()
  }

  @Test
  fun `leaves out a heading with no table that asks for no courses`() {
    fun words(heading: String, vararg asks: String) =
      Section(heading, emptyList(), asks = asks.toList(), size = 12)
    val programs =
      read(
        Section("REQUIREMENTS FOR THE MAJOR", emptyList(), size = 16),
        Section("CORE", listOf(row("ECON 301", "Microeconomics", "4")), size = 12),
        words(
          "DISTINCTION",
          "Students may earn distinction in the major by completing 15 credits.",
        ),
        words("FACULTY ENGAGEMENT", "Take 6 credits while on the UW-Madison campus."),
        words("MATH", "We strongly recommend that all students complete MATH 112."),
        words("NOTES", "Up to 3 credits can count twice."),
        words("CONCENTRATIONS", "Students may wish to select a sequence of related courses."),
        words("LIBERAL STUDIES", "Complete one course with the Social Science designation."),
        words("ABOUT", "Economics is the study of choice."),
        Section("RESIDENCE", emptyList(), asks = listOf("Take 15 credits on campus."), size = 16),
      )
    assertThat(programs.groups.map { it.section }).containsExactly("CORE")
  }

  @Test
  fun `tells a list with no table in one label, and a course as a course`() {
    fun words(heading: String, vararg asks: String) =
      Section(heading, emptyList(), asks = asks.toList(), size = 12)
    val programs =
      read(
        // No table is in this section, but it's named for requirements.
        Section("RELATED COURSE REQUIREMENTS", emptyList(), size = 16),
        words("PSYCHOLOGY", "Complete 12 credits to include PSYCH 405."),
        Section("REQUIREMENTS FOR THE MAJOR", emptyList(), size = 16),
        Section("CORE", listOf(row("ECON 301", "Microeconomics", "4")), size = 12),
        words(
          "SEQUENCE",
          "Majors must complete both:",
          "• Students are encouraged to take HISTORY 201 early.",
          "• HISTORY 600",
        ),
        words("CLASS REQUIREMENT", "BOTANY/ENVIR ST/F&W ECOL/ZOOLOGY 516 Conservation Biology"),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly(
        "PSYCHOLOGY" to "Complete 12 credits to include PSYCH 405.",
        "CORE" to "",
        "SEQUENCE" to
          "Majors must complete both: • Students are encouraged to take HISTORY 201 early. " +
            "• HISTORY 600",
        "CLASS REQUIREMENT" to "",
      )
      .inOrder()
    val course = programs.items.last()
    assertThat(course.group).isEqualTo(4)
    assertThat(course.courses).containsExactly("BOTANY/ENVIR ST/F&W ECOL/ZOOLOGY 516")
    assertThat(course.title).isEqualTo("Conservation Biology")
  }

  @Test
  fun `a line that names a table's list is its label`() {
    val programs =
      read(
        Section(
          "Historical Studies",
          listOf(row("HISTORY 101", "American History", "3")),
          asks = listOf("Complete three requirements.", "United States History Courses"),
        )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple("Complete three requirements.", null, emptyList<String>()),
        Triple("United States History Courses", null, listOf("HISTORY 101")),
      )
      .inOrder()
  }

  @Test
  fun `a title right above a table names its list`() {
    val names =
      listOf(
        "Ethics, Computing & Society",
        "Area 1: Ecology/Evolution/Genetics",
        "Sequence 1",
      )
    for (name in names) {
      val asks = listOf("Complete one course from each category.", name)
      val programs =
        read(Section("Breadth", listOf(row("L I S 201", "The Information Society", "3")), asks))
      assertThat(programs.lists())
        .containsExactly(
          Triple("Complete one course from each category.", null, emptyList<String>()),
          Triple(name, null, listOf("L I S 201")),
        )
        .inOrder()
    }
  }

  @Test
  fun `a sentence right above a table doesn't name its list`() {
    for (text in
      listOf(
        "Methodology course options",
        "May be taken early",
        "Total Credits",
        "See an advisor.",
        "Not Recommended",
      )) {
      val programs =
        read(Section("Breadth", listOf(row("L I S 201", "Society", "3")), listOf(text)))
      assertThat(programs.lists()).containsExactly(Triple("", null, listOf("L I S 201")))
    }
  }

  @Test
  fun `courses asked for without a number are told`() {
    val ask = "Complete Third and Fourth Semester language courses:"
    val rows =
      listOf(row("East Asian languages").copy(bold = true), row("ASIALANG 201", "Chinese", "8"))
    assertThat(read(Section("Language", rows, listOf(ask))).lists())
      .containsExactly(
        Triple(ask, null, emptyList<String>()),
        Triple("East Asian languages", null, listOf("ASIALANG 201")),
      )
      .inOrder()
  }

  @Test
  fun `a footnote that names a course is not one of its table's`() {
    val programs =
      read(
        Section(
          "Electives",
          listOf(
            row("GEOSCI 430", "Sedimentology", "3"),
            row("GEOSCI 430 (https://guide.wisc.edu)", "may count once", indent = 8),
            row("CNSR SCI 251 Financial", "Services Symposium may be", indent = 8),
          ),
        )
      )
    assertThat(programs.lists()).containsExactly(Triple("", null, listOf("GEOSCI 430")))
  }

  @Test
  fun `credits in a subject's courses are one of a list's choices`() {
    val programs =
      read(
        Section(
          "Student Option",
          listOf(
            row("Complete one of the following:"),
            row("3 additional SPANISH", "credits numbered 300 or above", indent = 11),
            row("LITTRANS 245", "Literature in Translation", indent = 11),
            row("PORTUG 301", "Intensive Portuguese", indent = 11),
          ),
        )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple(
          "Complete one of the following: 3 additional SPANISH credits numbered 300 or above",
          null,
          listOf("LITTRANS 245", "PORTUG 301"),
        )
      )
  }

  @Test
  fun `credits can be printed with the word`() {
    assertThat(Credits.parse("9-11 credits")).isEqualTo(Credits(9.0, 11.0))
    assertThat(Credits.parse("1 credit")).isEqualTo(Credits(1.0, 1.0))
    assertThat(Credits.parse("credits")).isNull()
  }

  @Test
  fun `a row that runs on below its table is read whole`() {
    val table = listOf(row("NAV SCI 101", "Naval Science", "3"), row("Add NAV SCI 575 if taking"))
    val lines = table.mapIndexed { i, it -> it.copy(line = 3 + i, table = 1, row = i + 1) }
    val programs =
      ProgramParser.parse(
        RawPrograms(
          listOf(ProgramTocLine(1, 15, "Naval Science, BNS ........ 10")),
          listOf(HeadingLine(1, 10, 1, 18, "Naval Science, BNS")),
          listOf(ProseLine(5, 10, 1, true, "a 9th semester.")),
          lines,
        )
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly("", "Add NAV SCI 575 if taking a 9th semester.")
      .inOrder()
  }

  @Test
  fun `a list is required when the lists beside it leave its credits to the total`() {
    val rows =
      listOf(
        row("Core"),
        row("ECON 301", "Microeconomics", "4"),
        row("ECON 302", "Macroeconomics", "4"),
        row("Complete one of the following:", credits = "3"),
        row("STAT 301", "Statistics", indent = 11),
        row("STAT 371", "Statistics", indent = 11),
      )
    fun rules(total: String) =
      parse("MAJOR" to rows + row("Total Credits", credits = total)).groups.map { it.rule }
    // The total is the last.
    assertThat(rules("11")).containsExactly(GroupRule.All, GroupRule.Courses(1), null).inOrder()
    assertThat(rules("7")).containsExactly(null, GroupRule.Courses(1), null).inOrder()
  }

  @Test
  fun `credits that add up don't make a list required when its words leave a choice`() {
    val rows =
      listOf(
        row("ECON 301", "Microeconomics", "3"),
        row("ECON 302", "Macroeconomics", "3"),
        row("ECON 310", "Statistics", "3"),
        row("Total Credits", credits = "9"),
      )
    fun rule(label: String) = parse("MAJOR" to listOf(row(label)) + rows).groups.first().rule
    assertThat(rule("Core")).isEqualTo(GroupRule.All)
    assertThat(rule("Complete two:")).isNull()
    assertThat(rule("At least 6 credits:")).isNull()
    val orHigher =
      listOf(
        row("Math"),
        row("MATH 112", "College Algebra", "3"),
        row("Or higher (not MATH 141) unless exempt through placement exam"),
        row("Total Credits", credits = "3"),
      )
    assertThat(parse("MAJOR" to orHigher).groups.map { it.rule }).containsExactly(null, null)
  }

  @Test
  fun `words over a table of recommended courses are told without them`() {
    val programs =
      read(
        Section("REQUIREMENTS", listOf(row("ECON 301", "Microeconomics", "4")), size = 16),
        Section("Science Electives", emptyList(), asks = listOf("Complete 12 credits."), size = 12),
        Section("Recommended Electives", listOf(row("CHEM 341", "Chemistry", "3")), size = 10),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly("REQUIREMENTS" to "", "Science Electives" to "Complete 12 credits.")
      .inOrder()
    assertThat(programs.items.flatMap { it.courses }).hasSize(1)
  }

  @Test
  fun `a text that names no credits or courses is a requirement only when short`() {
    fun labels(text: String) =
      read(
          Section("REQUIREMENTS", listOf(row("ECON 301", "Microeconomics", "4")), size = 16),
          Section("Exam", emptyList(), asks = listOf(text), size = 12),
        )
        .groups
        .map { it.label }
        .drop(1)
    val exam = "All students must take the Fundamentals of Engineering exam."
    assertThat(labels(exam)).containsExactly(exam)
    val long = exam + " The state asks for it.".repeat(12)
    assertThat(labels(long)).isEmpty()
    assertThat(labels("$long Take 3 credits.")).hasSize(1)
    val grade = "Students must earn a grade of C."
    assertThat(labels(grade)).containsExactly(grade)
  }

  @Test
  fun `a part's words come after those of the headings around it`() {
    val programs =
      read(
        Section(
          "REQUIREMENTS",
          emptyList(),
          asks = listOf("A minimum of 13 credits is required."),
          size = 16,
        ),
        Section("AREAS", emptyList(), asks = listOf("Complete two areas."), size = 12),
        Section("Applied", emptyList(), asks = listOf("Any ECON course."), size = 10),
        Section("Theory", listOf(row("ECON 301", "Microeconomics", "4")), size = 10),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly(
        "REQUIREMENTS" to "A minimum of 13 credits is required.",
        "AREAS" to "Complete two areas.",
        "AREAS: Applied" to "Any ECON course.",
        "Theory" to "",
      )
      .inOrder()
  }

  @Test
  fun `words of a heading printed again are told apart too`() {
    fun courses() =
      Section("COURSES", emptyList(), asks = listOf("Minimum of 13 credits required."), size = 12)
    val programs =
      read(
        Section("PLANT OPTION", emptyList(), size = 16),
        courses(),
        Section("A. Ecology", listOf(row("BOTANY 460", "Ecology", "4")), size = 10),
        Section("ANIMAL OPTION", emptyList(), size = 16),
        courses(),
        Section("B. Zoology", listOf(row("ZOOLOGY 101", "Animals", "3")), size = 10),
      )
    assertThat(programs.groups.map { it.section })
      .containsExactly(
        "PLANT OPTION: COURSES",
        "A. Ecology",
        "ANIMAL OPTION: COURSES",
        "B. Zoology",
      )
      .inOrder()
  }

  @Test
  fun `a range with exceptions isn't one`() {
    val programs =
      parse(
        "ELECTIVES" to
          listOf(
            row("GEOSCI courses numbered 300-692, except GEOSCI 331"),
            row("COMP SCI courses numbered 500 or above (not including independent study)"),
            row("ECON courses numbered 400 or above"),
          )
      )
    assertThat(programs.ranges.map { it.subject }).containsExactly("ECON")
  }

  @Test
  fun `a university heading doesn't name a program's section`() {
    fun table(code: String) = listOf(row(code, "Design", "4"))
    val programs =
      read(
        Section("REQUIREMENTS", emptyList(), size = 16),
        Section("UNIVERSITY GENERAL EDUCATION REQUIREMENTS", emptyList(), size = 12),
        Section("DESIGN", table("CIV ENGR 578"), size = 10),
        Section("STRUCTURES OPTION", emptyList(), size = 12),
        Section("DESIGN", table("CIV ENGR 579"), size = 10),
      )
    assertThat(programs.groups.map { it.section })
      .containsExactly("DESIGN", "STRUCTURES OPTION: DESIGN")
      .inOrder()
  }

  @Test
  fun `tells headings printed again by the heading above them`() {
    fun table(code: String) = listOf(row(code, "First Semester", "4"))
    val programs =
      read(
        Section("REGIONS OF EMPHASIS", emptyList(), size = 16),
        Section("AFRICA", emptyList(), size = 12),
        Section("Language Courses (complete one)", table("AFRICAN 321"), size = 10),
        Section("EAST ASIA", emptyList(), size = 12),
        Section("Language Courses (complete one)", table("ASIALANG 103"), size = 10),
        Section("Business Courses", table("INTL BUS 200"), size = 10),
      )
    assertThat(programs.groups.map { it.section to it.rule })
      .containsExactly(
        "AFRICA: Language Courses (complete one)" to GroupRule.Courses(1),
        "EAST ASIA: Language Courses (complete one)" to GroupRule.Courses(1),
        "Business Courses" to null,
      )
      .inOrder()
  }

  @Test
  fun `a placement or score printed among a label's courses is one of its choices`() {
    val programs =
      parse(
        "SCIENCE CORE" to
          listOf(
            row("Select one of the following:", credits = "5"),
            row("AP or IB Biology score", "of 4 or above", indent = 11),
            row("BIOLOGY 101", "Animal Biology", indent = 11),
            row("BIOLOGY 151", "Introductory Biology", indent = 11),
          )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple(
          "Select one of the following: AP or IB Biology score of 4 or above",
          null,
          listOf("BIOLOGY 101", "BIOLOGY 151"),
        )
      )
  }

  @Test
  fun `an entry with a degree is an option only of a major with that degree`() {
    val toc =
      listOf(
        "Music, BA .......... 1286",
        "Music: Performance .......... 1297",
        "Music: Performance, BM .......... 1325",
        "Music: Performance: Piano, BM .......... 1339",
      )
    val programs =
      ProgramParser.parse(
        RawPrograms(toc.map { ProgramTocLine(1, 0, it) }, emptyList(), emptyList(), emptyList())
      )
    assertThat(programs.programs.map { listOf(it.name, it.kind, it.degree, it.parent, it.option) })
      .containsExactly(
        listOf("Music, BA", "major", "BA", "", ""),
        listOf("Music: Performance", "option", "BA", "Music", "Performance"),
        listOf("Music: Performance, BM", "major", "BM", "Music", "Performance"),
        listOf("Music: Performance: Piano, BM", "option", "BM", "Music: Performance", "Piano"),
      )
      .inOrder()
  }

  @Test
  fun `names the school each program is listed under`() {
    val toc =
      listOf(
        "College of Agricultural and Life Sciences .......... 43",
        "Individual Major, BS .......... 66",
        "College of Letters & Science .......... 431",
        "School of Journalism and Mass Communication .......... 1454",
        "Journalism, BA .......... 1460",
        "College of Letters & Science Honors in the Liberal Arts .......... 1217",
        "Individual Major, BS .......... 1221",
        "School of Human Ecology .......... 2007",
        "Individual Major, BS .......... 2064",
      )
    val programs =
      ProgramParser.parse(
        RawPrograms(toc.map { ProgramTocLine(1, 0, it) }, emptyList(), emptyList(), emptyList())
      )
    assertThat(programs.programs.map { it.name to it.school })
      .containsExactly(
        "Individual Major, BS" to "College of Agricultural and Life Sciences",
        "Journalism, BA" to "College of Letters & Science",
        "Individual Major, BS" to "College of Letters & Science",
        "Individual Major, BS" to "School of Human Ecology",
      )
      .inOrder()
  }

  @Test
  fun `reads an alternative printed with a capital OR`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to
          listOf(
            row("ECON 301", "Intermediate Microeconomics", "4"),
            row("OR ECON 311", "Intermediate Microeconomic Theory"),
          )
      )
    assertThat(programs.items.map { Triple(it.item, it.alternative, it.courses) })
      .containsExactly(Triple(1, 1, listOf("ECON 301")), Triple(1, 2, listOf("ECON 311")))
      .inOrder()
  }

  @Test
  fun `reads no course from a number that goes on past its cell`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to
          listOf(
            row("ECON 301", "Intermediate Microeconomics", "4"),
            row("ART HIST 100", "-699 courses count toward the major"),
            row("Earn a 3", ".000 GPA in the major"),
          )
      )
    assertThat(programs.items.flatMap { it.courses }).containsExactly("ECON 301")
  }

  @Test
  fun `moves a number's last digit set into the title back to the code`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to
          listOf(row("COM ARTS 10", "I0ntroduction to Speech Composition", "3"))
      )
    assertThat(programs.items.map { it.courses to it.title })
      .containsExactly(listOf("COM ARTS 100") to "Introduction to Speech Composition")
  }

  @Test
  fun `reads a section tab and its heading as one section`() {
    val programs =
      ProgramParser.parse(
        RawPrograms(
          listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
          listOf(
            HeadingLine(1, 10, 1, 18, "Economics, BA"),
            HeadingLine(2, 10, 1, 14, "REQUIREMENTS"),
            HeadingLine(3, 10, 1, 14, "REQUIREMENTS FOR THE MAJOR"),
          ),
          emptyList(),
          listOf(
            row("ECON 301", "Intermediate Microeconomics", "4").copy(line = 4, table = 1, row = 1)
          ),
        )
      )
    assertThat(programs.groups.map { it.section }).containsExactly("REQUIREMENTS FOR THE MAJOR")
  }

  @Test
  fun `tells a table's total unless it's what its one list takes`() {
    val core = listOf(row("Core"), row("ECON 301", "Microeconomics", "4"))
    val total = row("Total Credits", credits = "64-70")
    fun groups(rows: List<TableLine>) = parse("MAJOR" to rows).groups.map { it.label to it.credits }
    assertThat(groups(core + listOf(row("Electives", credits = "60-66"), total)))
      .containsExactly(
        "Core" to null,
        "Electives" to Credits(60.0, 66.0),
        "Total Credits" to Credits(64.0, 70.0),
      )
      .inOrder()
    assertThat(groups(core + total))
      .containsExactly("Core" to null, "Total Credits" to Credits(64.0, 70.0))
      .inOrder()
    assertThat(groups(listOf(row("Option 1")) + core + row("Total Credits", credits = "4")))
      .containsExactly("Option 1" to null, "Core" to null)
      .inOrder()
  }

  @Test
  fun `tells the grades and residence a program asks for`() {
    val programs =
      read(
        Section("MAJOR", listOf(row("ECON 301", "Microeconomics", "4"))),
        Section(
          "RESIDENCE AND QUALITY OF WORK",
          emptyList(),
          asks =
            listOf(
              "• 2.000 GPA in all ECON courses",
              "• 2 2.000 GPA on 15 credits",
              "ECON courses numbered 300 or above are upper level.",
            ),
          size = 16,
        ),
        Section("GPA AND OTHER GRADUATION REQUIREMENTS", emptyList(), size = 16),
        Section("GRADUATION REQUIREMENTS", emptyList(), asks = listOf("• 2.75 GPA"), size = 12),
        Section("CALS GRADUATION REQUIREMENTS", emptyList(), asks = listOf("• 2.0 GPA"), size = 12),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly(
        "MAJOR" to "",
        "RESIDENCE AND QUALITY OF WORK" to
          "• 2.000 GPA in all ECON courses • 2.000 GPA on 15 credits " +
            "ECON courses numbered 300 or above are upper level.",
        "GRADUATION REQUIREMENTS" to "• 2.75 GPA",
      )
      .inOrder()
    assertThat(programs.ranges).isEmpty()
  }

  @Test
  fun `tells each named row, footnote and total of a section's words apart`() {
    fun line(line: Int, text: String, name: String = "") = ProseLine(line, 10, 1, true, text, name)
    val programs =
      ProgramParser.parse(
        RawPrograms(
          listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
          listOf(
            HeadingLine(1, 10, 1, 18, "Economics, BA"),
            HeadingLine(2, 10, 1, 16, "REQUIREMENTS FOR THE MAJOR"),
            HeadingLine(3, 10, 1, 12, "ELECTIVES"),
          ),
          listOf(
            line(4, "Complete 6 credits.", "Literature"),
            line(5, "Complete 3 credits:", "Fine Arts"),
            line(6, "• Any ART course"),
            // The mark after an item, on a line of its own, isn't the next item's.
            line(8, "• Any MUSIC course for"),
            line(10, "majors"),
            line(11, "Total Credits: 9"),
            line(13, "Up to 3 credits of ECON 699 may be used."),
          ),
          emptyList(),
        )
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly(
        "Literature: Complete 6 credits.",
        "Fine Arts: Complete 3 credits: • Any ART course • Any MUSIC course for majors",
        "Total Credits",
        "Up to 3 credits of ECON 699 may be used.",
      )
      .inOrder()
  }

  @Test
  fun `a numbered list goes on with an item that names no number`() {
    val programs =
      read(
        Section(
          "REQUIREMENTS FOR THE MAJOR",
          emptyList(),
          asks = listOf("1. One gateway course", "2. The Core Seminar", "4. The end"),
          size = 16,
        ),
        Section("GATEWAY", listOf(row("ECON 101", "Microeconomics", "4")), size = 12),
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly("1. One gateway course 2. The Core Seminar", "")
      .inOrder()
  }

  @Test
  fun `a label that sends to the list below is that of the next table`() {
    val upper = row("And Option A", "Upper-Level Biology", indent = 20).copy(bold = true)
    val words =
      "At least 6 credits are required (more may be required). Select from the list below."
    val biology =
      listOf(
        row("Complete one of the following:"),
        row("BIOLOGY 151", "Introductory Biology", indent = 11),
        row("BIOLOGY 101", "Animal Biology", indent = 11),
        upper,
        wrapped(words),
      )
    val programs =
      ProgramParser.parse(
        RawPrograms(
          listOf(ProgramTocLine(1, 15, "Biochemistry, BS ........ 10")),
          listOf(
            HeadingLine(1, 10, 1, 18, "Biochemistry, BS"),
            HeadingLine(2, 10, 1, 14, "Option A"),
          ),
          emptyList(),
          biology.mapIndexed { i, it -> it.copy(line = 3 + i, table = 1, row = i + 1) } +
            row("AGROECOL 370", "Grassland Ecology", "3").copy(line = 9, table = 2, row = 1),
        )
      )
    assertThat(programs.lists())
      .containsExactly(
        Triple(
          "Complete one of the following:",
          GroupRule.Courses(1),
          listOf("BIOLOGY 151", "BIOLOGY 101"),
        ),
        Triple("And Option A Upper-Level Biology $words", null, listOf("AGROECOL 370")),
      )
      .inOrder()
  }

  /** A program with a table, its footnotes [notes] after it, and the marks [marks]. */
  private fun noted(rows: List<TableLine>, notes: List<ProseLine>, marks: List<MarkLine>) =
    ProgramParser.parse(
      RawPrograms(
        listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
        listOf(
          HeadingLine(1, 10, 1, 18, "Economics, BA"),
          HeadingLine(2, 10, 1, 14, "MATHEMATICS"),
          HeadingLine(40, 10, 1, 14, "RESIDENCE AND QUALITY OF WORK"),
          HeadingLine(50, 10, 1, 14, "HONORS IN THE MAJOR"),
          HeadingLine(60, 10, 1, 14, "FOOTNOTES"),
        ),
        listOf(
          ProseLine(42, 10, 1, true, "• 2.000 GPA on 15 upper-level credits"),
          ProseLine(51, 10, 1, true, "Complete a thesis."),
        ) + notes,
        rows.mapIndexed { i, it -> it.copy(line = 11 + 2 * i, table = 1, row = i + 1) },
        marks,
      )
    )

  @Test
  fun `tells a footnote with the rows it marks`() {
    fun mark(line: Int, text: String, start: Boolean = false) = MarkLine(line, 10, 1, start, text)
    val programs =
      noted(
        listOf(
          row("MATH 221", "Calculus 1"),
          row("MATH 222", "Calculus 2"),
          row("One elective in economics:"),
          row("ECON 330", "Money and Banking", indent = 11),
        ),
        listOf(
          ProseLine(62, 10, 1, true, "A grade of C or higher is required."),
          ProseLine(64, 10, 1, true, "Courses with the Advanced designation are upper-level."),
          ProseLine(66, 10, 1, true, "We recommend a course in statistics."),
          ProseLine(68, 10, 1, true, "May not include ECON 101."),
          ProseLine(70, 10, 1, true, "No row has this mark."),
        ),
        listOf(
          mark(10, "1"),
          mark(12, "1, 3"),
          mark(14, "4"),
          mark(41, "2"),
          mark(61, "1", start = true),
          mark(63, "2", start = true),
          mark(65, "3", start = true),
          mark(67, "4", start = true),
          mark(69, "5", start = true),
        ),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly(
        "MATHEMATICS" to "",
        "MATHEMATICS" to "One elective in economics:",
        "MATHEMATICS" to "MATH 221, MATH 222: A grade of C or higher is required.",
        "MATHEMATICS" to "One elective in economics: May not include ECON 101.",
        "RESIDENCE AND QUALITY OF WORK" to "• 2.000 GPA on 15 upper-level credits",
        "RESIDENCE AND QUALITY OF WORK" to "Courses with the Advanced designation are upper-level.",
      )
      .inOrder()
  }

  /** Two lists with one footnote on a row of each, and any headings [between] them. */
  private fun sharedNote(vararg between: HeadingLine) =
    ProgramParser.parse(
      RawPrograms(
        listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
        listOf(
          HeadingLine(1, 10, 1, 18, "Economics, BA"),
          HeadingLine(2, 10, 1, 14, "REQUIREMENTS FOR THE MAJOR"),
          HeadingLine(3, 10, 1, 12, "Theory"),
          *between,
          HeadingLine(7, 10, 1, 12, "Policy"),
          HeadingLine(20, 10, 1, 14, "FOOTNOTES"),
        ),
        listOf(ProseLine(22, 10, 1, true, "This course meets only one area.")),
        listOf(
          row("ECON 301", "Microeconomics").copy(line = 5, table = 1, row = 1),
          row("ECON 330", "Money and Banking").copy(line = 9, table = 2, row = 1),
        ),
        listOf(
          MarkLine(4, 10, 1, false, "1"),
          MarkLine(8, 10, 1, false, "1"),
          MarkLine(21, 10, 1, true, "1"),
        ),
      )
    )

  @Test
  fun `tells a footnote on rows of several lists under the heading around them`() {
    assertThat(sharedNote().groups.map { it.section to it.label })
      .containsExactly(
        "REQUIREMENTS FOR THE MAJOR" to "ECON 301, ECON 330: This course meets only one area.",
        "Theory" to "",
        "Policy" to "",
      )
      .inOrder()
  }

  @Test
  fun `tells a footnote on rows with no heading in common after the first of them`() {
    val programs = sharedNote(HeadingLine(6, 10, 1, 18, "CURRICULUM"))
    assertThat(programs.groups.map { it.section to it.label })
      .containsExactly(
        "Theory" to "",
        "Theory" to "ECON 301, ECON 330: This course meets only one area.",
        "Policy" to "",
      )
      .inOrder()
  }

  @Test
  fun `names a part with the lettered heading it's under`() {
    val courses = listOf(row("ECON 101", "Microeconomics"))
    val programs =
      read(
        Section("B. INDEPENDENT STUDY", courses, size = 12),
        Section("C. UPPER-LEVEL COURSES", emptyList(), size = 12),
        Section("Part 1. Engineering", courses, size = 10),
        Section("Part 2. Science", courses, size = 10),
      )
    assertThat(programs.groups.map { it.section })
      .containsExactly(
        "B. INDEPENDENT STUDY",
        "C. UPPER-LEVEL COURSES: Part 1. Engineering",
        "C. UPPER-LEVEL COURSES: Part 2. Science",
      )
      .inOrder()
  }

  @Test
  fun `a footnote is about the marks since the last one of its number`() {
    val programs =
      noted(
        listOf(row("MATH 221", "Calculus 1"), row("MATH 222", "Calculus 2")),
        listOf(
          ProseLine(21, 10, 1, true, "Only offered in the fall."),
          ProseLine(62, 10, 1, true, "These credits count once."),
        ),
        listOf(
          MarkLine(10, 10, 1, false, "1"),
          MarkLine(20, 10, 1, true, "1"),
          MarkLine(41, 10, 1, false, "1"),
          MarkLine(61, 10, 1, true, "1"),
        ),
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly(
        "",
        "MATH 221: Only offered in the fall.",
        "• 2.000 GPA on 15 upper-level credits",
        "2.000 GPA on 15 upper-level credits: These credits count once.",
      )
      .inOrder()
  }

  @Test
  fun `a footnote on a sentence is told with its words when it points at them`() {
    fun mark(line: Int, text: String, start: Boolean = false) = MarkLine(line, 10, 1, start, text)
    val programs =
      noted(
        listOf(row("MATH 221", "Calculus 1"), row("any course from ECON 204-699")),
        listOf(
          ProseLine(62, 10, 1, true, "This includes only courses in the tables above."),
          ProseLine(64, 10, 1, true, "excluding ECON 207."),
          ProseLine(66, 10, 1, true, "A maximum of 3 credits of MATH 221 may count."),
        ),
        listOf(
          mark(10, "3"),
          MarkLine(14, 10, 1, false, "2", of = 13),
          mark(41, "1, 2, 3"),
          mark(61, "1", start = true),
          mark(63, "2", start = true),
          mark(65, "3", start = true),
        ),
      )
    assertThat(programs.groups.map { it.section to it.label })
      .containsAtLeast(
        "MATHEMATICS" to "any course from ECON 204-699: excluding ECON 207.",
        "MATHEMATICS" to "A maximum of 3 credits of MATH 221 may count.",
        "RESIDENCE AND QUALITY OF WORK" to
          "2.000 GPA on 15 upper-level credits: This includes only courses in the tables above.",
      )
  }

  @Test
  fun `tells what a heading asks before the rules under it`() {
    val programs =
      read(
        Section(
          "REQUIREMENTS",
          emptyList(),
          asks =
            listOf(
              "Courses may not double count.",
              "Complete 15 credits from these options:",
              "• Additional ECON courses may count for both.",
            ),
        ),
        Section("Breadth", listOf(row("ECON 101", "Microeconomics", "4")), size = 12),
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly(
        "Complete 15 credits from these options: • Additional ECON courses may count for both.",
        "Courses may not double count.",
        "",
      )
      .inOrder()
  }

  @Test
  fun `courses after a label about the lists above are not its own`() {
    val programs =
      read(
        Section(
          "Honors in Research Focus Area",
          listOf(
            row("Choose 5 courses in at least 2 of the areas listed above", credits = "15"),
            row("I SY E 468", "Research", "1"),
            row("I SY E 489", "Honors in Research", "3"),
            row("Total Credits", credits = "19"),
          ),
        )
      )
    assertThat(programs.groups.map { it.label to it.rule })
      .containsExactly(
        "Choose 5 courses in at least 2 of the areas listed above" to null,
        "" to GroupRule.All,
        "Total Credits" to null,
      )
      .inOrder()
  }

  @Test
  fun `a footnote on more than the courses kept doesn't name only them`() {
    fun mark(line: Int, text: String, start: Boolean = false) = MarkLine(line, 10, 1, start, text)
    val programs =
      noted(
        listOf(row("MATH 221", "Calculus 1"), row("MATH 222", "Calculus 2")),
        listOf(
          ProseLine(62, 10, 1, true, "At most four courses may count:"),
          ProseLine(63, 10, 1, false, "1. two in mathematics"),
          ProseLine(64, 10, 1, true, "2. two in economics"),
          ProseLine(66, 10, 1, true, "Can only meet one requirement."),
        ),
        listOf(
          // On a line of a section with no table, whose words aren't kept.
          mark(4, "1, 2"),
          mark(10, "1"),
          mark(12, "2"),
          mark(61, "1", start = true),
          mark(65, "2", start = true),
        ),
      )
    assertThat(programs.groups.map { it.label })
      .containsAtLeast(
        "At most four courses may count: 1. two in mathematics 2. two in economics",
        "MATH 222: Can only meet one requirement.",
      )
  }

  @Test
  fun `tells the rules printed beside what the tables ask`() {
    val courses = listOf(row("ECON 101", "Microeconomics", "4"))
    val programs =
      read(
        Section(
          "CORE",
          courses,
          asks =
            listOf(
              "Core courses are required with grades of C or better.",
              "Economics is the study of choices.",
              "Limits:",
              "• Courses may not double count.",
              "• Study abroad courses do not count.",
              "We recommend that students only study in the library.",
            ),
        ),
        Section("Limits", emptyList(), asks = listOf("Students must earn a 2.000 GPA."), size = 12),
        Section("HONORS", courses, asks = listOf("Students must have a 3.5 GPA.")),
      )
    assertThat(programs.groups.map { it.label })
      .containsExactly(
        "Core courses are required with grades of C or better.",
        "Limits: • Courses may not double count. • Study abroad courses do not count.",
        "",
        "Students must earn a 2.000 GPA.",
      )
      .inOrder()
  }

  @Test
  fun `tells the headings of a second set of lists by its name`() {
    fun list(name: String) = Section(name, listOf(row("ECON 101", "Microeconomics")), size = 10)
    val programs =
      read(
        Section("APPROACHES", emptyList(), asks = listOf("1 course from each area:"), size = 12),
        list("Humanities"),
        list("Social Science"),
        Section("ISSUE AREAS", emptyList(), size = 12),
        list("Global"),
        list("Sexuality"),
        Section("CAPSTONE", emptyList(), size = 12),
        list("Thesis"),
      )
    assertThat(programs.groups.map { it.section })
      .containsExactly(
        "APPROACHES",
        "Humanities",
        "Social Science",
        "ISSUE AREAS: Global",
        "ISSUE AREAS: Sexuality",
        "Thesis",
      )
      .inOrder()
  }

  @Test
  fun `keeps the last course of a list with no label, set further left`() {
    val programs =
      parse(
        "Modern" to
          listOf(
            row("ART HIST 308", "Art of China", indent = 11),
            row("ART HIST 468", "Frank Lloyd Wright", indent = 11),
            row("ART HIST 480", "Global Modernisms", "3"),
          )
      )
    assertThat(programs.lists().map { it.third })
      .containsExactly(listOf("ART HIST 308", "ART HIST 468", "ART HIST 480"))
  }

  @Test
  fun `a list's bold name is told apart from the words under it`() {
    val programs =
      parse(
        "Option A" to
          listOf(
            row("And Option A", "Upper-Level Biology", indent = 20).copy(bold = true),
            wrapped("At least 6 credits", "are required.").copy(indent = 40),
            row("AN SCI 361", "Animal Genetics", indent = 40),
          )
      )
    assertThat(programs.lists().map { it.first to it.third })
      .containsExactly(
        "And Option A Upper-Level Biology" to emptyList<String>(),
        "At least 6 credits are required." to listOf("AN SCI 361"),
      )
      .inOrder()
  }
}
