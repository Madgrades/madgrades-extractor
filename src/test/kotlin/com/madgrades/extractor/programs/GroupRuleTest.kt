package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class GroupRuleTest {
  @Test
  fun `courses listed with no label are all required`() {
    assertThat(GroupRule.read("")).isEqualTo(GroupRule.All)
  }

  @Test
  fun `courses listed with no label follow a rule their heading states`() {
    assertThat(GroupRule.read("", "Foundation Course (complete one of the following):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("", "BASIC COMPUTER SCIENCES")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Capstone", "Electives (complete two)")).isNull()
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
  fun `reads a number of courses stated after a name`() {
    assertThat(GroupRule.read("Human Geography (1 course)")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Organic Chemistry (3 courses)")).isEqualTo(GroupRule.Courses(3))
    assertThat(GroupRule.read("Ecology (1 course required):")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Perspectives (Two courses):")).isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("Physics (One course from the following):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("General Chemistry (One of the following):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Intermediate Courses (three courses, from options below):"))
      .isEqualTo(GroupRule.Courses(3))
    assertThat(GroupRule.read("First Introductory Course (complete only one):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Atomic & Quantum Physics (complete either):"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Introductory Psychology—one course:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Advanced Reporting - one course:")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("3 courses required")).isEqualTo(GroupRule.Courses(3))
    assertThat(GroupRule.read("1 course from the following:")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Plus two from:")).isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("AND one of the following advanced biochemistry electives:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("At least one of the following courses:"))
      .isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Complete any two of the following core ILS courses:"))
      .isEqualTo(GroupRule.Courses(2))
    assertThat(GroupRule.read("Complete a minimum of three of the following:"))
      .isEqualTo(GroupRule.Courses(3))
    assertThat(GroupRule.read("Required 1 course")).isEqualTo(GroupRule.Courses(1))
    assertThat(GroupRule.read("Choose either the Fashion Sequence or the Textiles")).isNull()
    assertThat(GroupRule.read("Statistics (3)")).isNull()
  }

  @Test
  fun `reads every course asked for in parentheses or by count`() {
    assertThat(GroupRule.read("Core Courses (complete all)")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Keyboard Skills (complete both courses):")).isEqualTo(GroupRule.All)
    assertThat(GroupRule.read("Required Neurobiology Courses -complete all three"))
      .isEqualTo(GroupRule.All)
  }

  @Test
  fun `reads credits asked for without a verb before them`() {
    assertThat(GroupRule.read("18 credits, chosen from:")).isEqualTo(GroupRule.Credits(18))
    assertThat(GroupRule.read("9 credits from MATH 307–699")).isEqualTo(GroupRule.Credits(9))
    assertThat(GroupRule.read("1. Directed Study—3 credits from:")).isEqualTo(GroupRule.Credits(3))
    assertThat(GroupRule.read("Two credits minimum required.")).isEqualTo(GroupRule.Credits(2))
    assertThat(GroupRule.read("Learning (Minimum of 3 credits)")).isEqualTo(GroupRule.Credits(3))
    assertThat(GroupRule.read("Select a minimum of 6 additional MARKETNG credits"))
      .isEqualTo(GroupRule.Credits(6))
    assertThat(GroupRule.read("Complete 5 elective credits (see list below)"))
      .isEqualTo(GroupRule.Credits(5))
    assertThat(GroupRule.read("Complete four courses for at least 12 credits from:"))
      .isEqualTo(GroupRule.Courses(4))
    assertThat(GroupRule.read("Complete at least one course and three credits:"))
      .isEqualTo(GroupRule.Courses(1))
  }

  @Test
  fun `credits that cap a group or total the program state no rule`() {
    assertThat(GroupRule.read("Up to 3 credits from courses listed below can go toward the major"))
      .isNull()
    assertThat(
        GroupRule.read(
          "Students will complete a total of 15 credits of electives with a maximum of 6 credits " +
            "from the domain"
        )
      )
      .isNull()
    assertThat(GroupRule.read("Take additional art electives to reach the minimum of 45 credits"))
      .isNull()
    assertThat(
        GroupRule.read(
          "If students choose GENETICS 467 & GENETICS 468, 3 credits from this sequence"
        )
      )
      .isNull()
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
}
