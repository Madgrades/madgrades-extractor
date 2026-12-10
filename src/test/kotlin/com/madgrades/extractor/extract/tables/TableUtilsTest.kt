package com.madgrades.extractor.extract.tables

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class TableUtilsTest {

  private fun isCourseTotal(row: List<String?>): Boolean =
    TableUtils.collapseRowToString(row).contains("CourseTotal")

  @Test
  fun `cascadeUp propagates Course Total title to all sections of the same course`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("108", "", "215", "001"),
        mutableListOf<String?>("108", "", "215", "002"),
        mutableListOf<String?>("108", "Intro to Agr & Applied Econ", "C", "ourse Total"),
      )

    TableUtils.cascadeUp(
      table,
      targetIndex = 1,
      commonIndex = 0,
      subGroupIndex = 2,
      ::isCourseTotal,
    )

    assertThat(table.map { it[1] })
      .containsExactly(
        "Intro to Agr & Applied Econ",
        "Intro to Agr & Applied Econ",
        "Intro to Agr & Applied Econ",
      )
      .inOrder()
  }

  @Test
  fun `cascadeUp stops when course number changes before a Course Total`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("498", "", "150", "001"),
        mutableListOf<String?>("498", "", "299", "001"),
        mutableListOf<String?>("498", "", "299", "002"),
        mutableListOf<String?>("498", "Independent Study", "C", "ourse Total"),
      )

    TableUtils.cascadeUp(
      table,
      targetIndex = 1,
      commonIndex = 0,
      subGroupIndex = 2,
      ::isCourseTotal,
    )

    assertThat(table.map { it[1] })
      .containsExactly("", "Independent Study", "Independent Study", "Independent Study")
      .inOrder()
  }

  @Test
  fun `cascadeUp does not bleed a single-section title onto a preceding untitled course`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("240", "", "694", "001"),
        mutableListOf<String?>("240", "Topics:Constructn Engr&Mgmt", "698", "001"),
      )

    TableUtils.cascadeUp(
      table,
      targetIndex = 1,
      commonIndex = 0,
      subGroupIndex = 2,
      ::isCourseTotal,
    )

    assertThat(table.map { it[1] }).containsExactly("", "Topics:Constructn Engr&Mgmt").inOrder()
  }

  @Test
  fun `cascadeUp resets at an untitled Course Total row`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("346", "", "489", "001"),
        mutableListOf<String?>("346", "", "489", "002"),
        mutableListOf<String?>("346", "", "C", "ourse Total"),
        mutableListOf<String?>("346", "Adv Mech of Materials I", "506", "001"),
      )

    TableUtils.cascadeUp(
      table,
      targetIndex = 1,
      commonIndex = 0,
      subGroupIndex = 2,
      ::isCourseTotal,
    )

    assertThat(table.map { it[1] }).containsExactly("", "", "", "Adv Mech of Materials I").inOrder()
  }

  @Test
  fun `cascadeUp stops at subject boundaries`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("108", "", "215", "001"),
        mutableListOf<String?>("240", "", "215", "001"),
        mutableListOf<String?>("240", "Statics", "C", "ourse Total"),
      )

    TableUtils.cascadeUp(
      table,
      targetIndex = 1,
      commonIndex = 0,
      subGroupIndex = 2,
      ::isCourseTotal,
    )

    assertThat(table.map { it[1] }).containsExactly("", "Statics", "Statics").inOrder()
  }

  @Test
  fun `mergeInlineWrapped merges a two-line wrapped value`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("Adv Microwave Measurmnt-", "401", "001"),
        mutableListOf<String?>("Commun", "", ""),
      )

    TableUtils.mergeInlineWrapped(table, rowIndex = 0, sublistIndexStart = 0, sublistIndexEnd = 3)

    assertThat(table).hasSize(1)
    assertThat(table[0]).containsExactly("Adv Microwave Measurmnt-\nCommun", "401", "001").inOrder()
  }

  @Test
  fun `mergeInlineWrapped merges a three-line wrapped value`() {
    val table =
      mutableListOf(
        mutableListOf<String?>("Normal Course", "100", "001"),
        mutableListOf<String?>("Line One", "200", "001"),
        mutableListOf<String?>("Line Two", "", ""),
        mutableListOf<String?>("Line Three", "", ""),
      )

    TableUtils.mergeInlineWrapped(table, rowIndex = 0, sublistIndexStart = 0, sublistIndexEnd = 3)

    assertThat(table).hasSize(2)
    assertThat(table[0]).containsExactly("Normal Course", "100", "001").inOrder()
    assertThat(table[1]).containsExactly("Line One\nLine Two\nLine Three", "200", "001").inOrder()
  }
}
