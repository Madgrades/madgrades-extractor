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
