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
}
