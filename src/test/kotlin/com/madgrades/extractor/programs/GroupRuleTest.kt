package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class GroupRuleTest {
  @Test
  fun `a list with no label states no rule`() {
    assertThat(GroupRule.read("")).isNull()
  }

  @Test
  fun `reads courses called required`() {
    assertThat(GroupRule.read("Required courses:")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Other Required Foundation Courses")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Required Courses (4 courses)")).isEqualTo(GroupRule.Courses(4))
  }

  @Test
  fun `a cap isn't a number asked for`() {
    assertThat(GroupRule.read("You may take only one Shakespeare course:")).isNull()
  }

  @Test
  fun `a count of each of several lists says nothing of one`() {
    assertThat(GroupRule.read("Complete one course from each area:")).isNull()
  }

  @Test
  fun `a count that courses outside the list can meet states no rule`() {
    assertThat(
        GroupRule.read(
          "Complete at least two courses. Students may complete either a Senior Thesis sequence " +
            "or additional courses from the Theme requirements."
        )
      )
      .isNull()
  }

  @Test
  fun `words that make a number count something else state no rule`() {
    for (label in
      listOf(
        "Select two of following courses OR one from below and one from the elective options:",
        "Complete 3 of the following OR 2 of the following and 1 elective:",
        "Select 9 credits of other elective coursework either from the list below or courses above.",
        "Two additional courses, chosen from courses numbered 400-679 (above) or these:",
        "Complete a minimum of 28 credits. A minimum cumulative grade point average of 2.75 is required.",
        "Electives to reach required six courses for at least 18 credits in MATH",
        "Additional credits to complete 24 credits.",
        "Complete 27 credits of Spanish courses, to include the requirements below:",
        "Five courses, at least 12 credits, in computer sciences, including:",
        "Complete all four of the following modules. Most students complete one or two each year.",
        "Students typically take three or four elective courses.",
        "Select a minimum of 27 advanced-level credits in German, to include the following:",
        "Students who complete at least 4 credits of MOL BIOL 699 fulfill both requirements",
        "Complete the following requirements:",
        "Complete one to three courses from:",
        "Complete the following three courses and one elective:",
        "Complete one course from three of the four areas:",
        "All of the following courses satisfy the requirement:",
        "It is recommended that students complete one of the following:",
        "Do not take both:",
        "Complete 2.0 GPA",
        "Required elective courses",
        "Complete one biology course, two chemistry courses:",
        "Select one of the following or HISTORY 201:",
        "Choose one focus area:",
        "Complete two of the following. Other courses may be substituted with advisor approval.",
        "Complete 6 credits from courses such as:",
        "Select one of the following. Any 500-level course also counts.",
        "Complete 9 elective credits. This list is not exhaustive:",
        "Complete one biology course plus two chemistry courses:",
        "Complete the following plus one additional course:",
        "Select one from Group 1, two from Group 2:",
        "Complete 15 credits, 9 of which must come from the following:",
        "All of the following are approved electives:",
        "Complete all of the following with one exception:",
        "No required courses",
        "Choose one track:",
        "Complete two areas from:",
        "Students cannot complete one of the following:",
        "Take one credit of the following three times:",
      )) assertThat(GroupRule.read(label)).isNull()
  }

  @Test
  fun `a count keeps its rule beside words that change nothing`() {
    assertThat(GroupRule.read("Select minimum of 3 credits")).isEqualTo(GroupRule.Credits(3))
    assertThat(GroupRule.read("AND one of the following advanced electives:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("First Semester Physics (complete one of the following):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(
        GroupRule.read("Complete one of the following (or may be satisfied by placement exam):")
      )
      .isEqualTo(GroupRule.Courses(1))
    assertThat(
        GroupRule.read("Complete 12 elective credits, to include at least one 500 level course.")
      )
      .isEqualTo(GroupRule.Credits(12))
    assertThat(GroupRule.read("Complete at least one course and three credits:"))
      .isEqualTo(GroupRule.Courses(1))
  }

  @Test
  fun `counts that disagree state no rule`() {
    assertThat(GroupRule.read("Complete one course from Set A and complete two from Set B:"))
      .isNull()
  }

  @Test
  fun `reads a label asking for every course`() {
    assertThat(GroupRule.read("Complete the following:")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Complete ALL of the following:")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Complete all of the following options:")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Data Modeling: complete both")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Complete both courses:")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Complete both of the following options")).isNull()
  }

  @Test
  fun `reads a label asking for a number of courses`() {
    assertThat(GroupRule.read("Complete one of the following:")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Complete two:")).isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("Microeconomic Theory (complete one):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("One of the following:")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Complete at least one from the following:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Complete up to two courses from the list below")).isNull()
    assertThat(GroupRule.read("Two Core ECON courses:")).isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("Intermediate Courses (complete 3 courses from the options below):"))
      .isEqualTo(GroupRule.Courses(3))
  }

  @Test
  fun `reads a label asking for credits`() {
    assertThat(GroupRule.read("Select 9 credits from the following:"))
      .isEqualTo(GroupRule.Credits(9))
    assertThat(GroupRule.read("Complete at least 6 credits from:")).isEqualTo(GroupRule.Credits(6))
    assertThat(GroupRule.read("Electives (choose 3-6 credits from the following):"))
      .isEqualTo(GroupRule.Credits(3))
    assertThat(
        GroupRule.read("Complete 14 additional credits of plant science (PLANTSCI) courses.")
      )
      .isEqualTo(GroupRule.Credits(14))
  }

  @Test
  fun `credits from zero state no rule`() {
    assertThat(GroupRule.read("Select 0-4 credits in the following:")).isNull()
  }

  @Test
  fun `a label that names no rule has none`() {
    assertThat(GroupRule.read("Capstone")).isNull()
    assertThat(GroupRule.read("Option A:")).isNull()
    assertThat(GroupRule.read("3-4")).isNull()
  }

  @Test
  fun `a number starting a label is a footnote or a course number, not a count`() {
    assertThat(GroupRule.read("201 Survey Course in Entomology")).isNull()
    assertThat(GroupRule.read("4 The following study abroad courses fulfill the requirement"))
      .isNull()
  }

  @Test
  fun `reads a name with its rule in brackets, whatever numbers the name holds`() {
    assertThat(GroupRule.read("Engr Comm 1 (choose one)")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Part 3 (2 courses)")).isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("300-level ART HIST (three required)"))
      .isEqualTo(GroupRule.Courses(3))
    assertThat(GroupRule.read("Capstone Course (required)")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Electives (required)")).isNull()
    assertThat(GroupRule.read("Option 5 (must be taken concurrently)")).isNull()
    assertThat(GroupRule.read("Two courses (one required)")).isNull()
    assertThat(GroupRule.read("Science (choose one or two)")).isNull()
    assertThat(GroupRule.read("Science (complete one unless waived)")).isNull()
    assertThat(GroupRule.read("Breadth (choose two of three areas)")).isNull()
    assertThat(GroupRule.read("Breadth (choose two categories)")).isNull()
  }

  @Test
  fun `reads headings and labels over courses that are all required`() {
    assertThat(GroupRule.read("MACHINE LEARNING AND DATA SCIENCE REQUIRED COURSES"))
      .isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("REQUIRED STUDIO COURSES - GRAPHIC DESIGN OPTION"))
      .isEqualTo(GroupRule.All)
    // Biomedical Engineering prints one under each area, of which a student picks one.
    assertThat(GroupRule.read("Required Area Elective")).isNull()
    assertThat(GroupRule.read("REQUIRED COURSES - SELECT AN OPTION")).isNull()
    assertThat(GroupRule.read("Courses in place of required courses")).isNull()
    assertThat(GroupRule.read("Complete these elective courses:")).isNull()
    assertThat(GroupRule.read("Complete these lecture courses:")).isEqualTo(GroupRule.All)
  }

  @Test
  fun `reads one course that must come from a list, and additional courses from it`() {
    assertThat(
        GroupRule.read(
          "An economics course must be taken as part of the liberal studies electives and " +
            "selected from the following list:"
        )
      )
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Select ONE of the following four courses:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Select two additional courses from the following:"))
      .isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("Select two courses. Additional courses from the list may count"))
      .isNull()
    assertThat(GroupRule.widens("One other course may be approved by the advisor.")).isTrue()
    assertThat(GroupRule.read("A studio course must be taken twice from the following list:"))
      .isNull()
  }

  @Test
  fun `one from each list is only what a whole sentence says`() {
    assertThat(GroupRule.oneFromEach("Choose one course from each area:")).isTrue()
    assertThat(
        GroupRule.oneFromEach(
          "Of the nine required ART HIST courses, at least one course from each area:"
        )
      )
      .isTrue()
    assertThat(GroupRule.oneFromEach("Choose two areas and complete one course from each area:"))
      .isFalse()
    assertThat(GroupRule.oneFromEach("No more than one course from each of the following areas:"))
      .isFalse()
    assertThat(GroupRule.oneFromEach("Complete one course and 3 credits from each area:")).isFalse()
  }

  @Test
  fun `near misses of the wordings above state no rule`() {
    assertThat(GroupRule.oneFromEach("Complete one course from each area (choose two areas):"))
      .isFalse()
    assertThat(
        GroupRule.read(
          "An economics and a statistics course must be taken from the following list:"
        )
      )
      .isNull()
    assertThat(GroupRule.read("Select one of the following two course sequences:")).isNull()
    assertThat(GroupRule.read("REQUIRED COURSES - ONE OPTION")).isNull()
    assertThat(GroupRule.qualifies("Biology (6 credits)")).isTrue()
    assertThat(GroupRule.qualifies("Area 3 (optional)")).isTrue()
    assertThat(GroupRule.qualifies("Early Modern (Circa 1400–Circa 1800)")).isFalse()
  }
}
