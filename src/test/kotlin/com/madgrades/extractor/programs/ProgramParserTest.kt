package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ProgramParserTest {
  private fun parse(vararg lines: Pair<String, List<TableLine>>): Programs {
    val headings = mutableListOf(HeadingLine(1, 10, 1, "Economics, BA"))
    val tables = mutableListOf<TableLine>()
    var line = 2
    lines.forEachIndexed { table, (heading, rows) ->
      headings += HeadingLine(line++, 10, 1, heading)
      rows.forEachIndexed { row, it ->
        tables += it.copy(line = line++, table = table + 1, row = row + 1)
      }
    }
    return ProgramParser.parse(
      RawPrograms(
        listOf(ProgramTocLine(1, 15, "Economics, BA ........ 10")),
        headings,
        tables,
      )
    )
  }

  private fun row(code: String, title: String = "", credits: String = "") =
    TableLine(0, 0, 0, 10, 1, code, title, credits)

  @Test
  fun `reads a credits cell beside a label over many courses as credits from them`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to
          listOf(
            row("Electives", "", "6"),
            row("ECON 330", "Money and Banking"),
            row("ECON 355", "Agricultural Economics"),
            row("ECON 360", "Labor Economics"),
            row("ECON 370", "Public Finance"),
            row("Required Courses", "", "8"),
            row("ECON 301", "Intermediate Microeconomics"),
            row("ECON 302", "Intermediate Macroeconomics"),
            row("Option B:", "", "3"),
            row("ECON 410", "Econometrics"),
            row("ECON 460", "Economic Forecasting"),
          )
      )
    assertThat(programs.groups.map { it.label to it.rule })
      .containsExactly(
        "Electives" to GroupRule.Credits(6),
        // Two courses for eight credits could both be needed.
        "Required Courses" to null,
        "Option B:" to null,
      )
      .inOrder()
  }

  @Test
  fun `reads one course row under a required heading as required`() {
    val programs =
      parse(
        "REQUIREMENTS FOR THE MAJOR" to
          listOf(
            row("Required Course:"),
            row("ECON 400", "Capstone Seminar", "3"),
            row("Piano"),
            row("MUSPERF 101", "Piano Lessons", "2"),
          )
      )
    assertThat(programs.groups.map { it.label to it.rule })
      .containsExactly("Required Course:" to GroupRule.All, "Piano" to null)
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
            row("I SY E 570"),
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
        RawPrograms(toc.map { ProgramTocLine(1, 0, it) }, emptyList(), emptyList())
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
            HeadingLine(1, 10, 1, "Economics, BA"),
            HeadingLine(2, 10, 1, "REQUIREMENTS"),
            HeadingLine(3, 10, 1, "REQUIREMENTS FOR THE MAJOR"),
          ),
          listOf(
            row("ECON 301", "Intermediate Microeconomics", "4").copy(line = 4, table = 1, row = 1)
          ),
        )
      )
    // Headings on consecutive lines are one block, the program's name and its first section here.
    assertThat(programs.groups.map { it.section })
      .containsExactly("Economics, BA REQUIREMENTS FOR THE MAJOR")
  }
}
