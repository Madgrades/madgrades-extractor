package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class OfferingsTest {

  /**
   * A DIR line of section 001 of [subject] [number], meeting at [start] and taught by [instructor].
   */
  private fun line(
    subject: String,
    number: String = "561",
    offer: String = "1",
    start: String = "09:00",
    instructor: String = "1",
  ) =
    mapOf(
      "term_code" to "1272",
      "subject_code" to subject,
      "course_number" to number,
      "offer" to offer,
      "session" to "A1",
      "component" to "LEC",
      "section" to "001",
      "start_time" to start,
      "end_time" to "09:50",
      "mon" to "true",
      "tue" to "false",
      "wed" to "false",
      "thu" to "false",
      "fri" to "false",
      "sat" to "false",
      "sun" to "false",
      "facility" to "0114 0184",
      "instructor_id" to instructor,
    )

  private fun grade(subject: String, number: String = "561", name: String) =
    mapOf("subject_code" to subject, "course_number" to number, "course_name" to name)

  private fun crossListings(rows: List<Map<String, String>>) = rows.associate {
    it.getValue("subject_code") to it.getValue("cross_listing")
  }

  @Test
  fun `listings that share a section are one course`() {
    assertThat(
        crossListings(
          offerings(1272, emptyList(), listOf(line("320", offer = "1"), line("266", offer = "2")))
        )
      )
      .containsExactly("320", "320-561", "266", "320-561")
  }

  @Test
  fun `listings with different meetings are separate courses`() {
    assertThat(
        crossListings(
          offerings(1272, emptyList(), listOf(line("320"), line("266", start = "13:00")))
        )
      )
      .containsExactly("320", "320-561", "266", "266-561")
  }

  @Test
  fun `listings with different numbers are never one course`() {
    assertThat(
        crossListings(
          offerings(
            1272,
            emptyList(),
            listOf(line("320", number = "561"), line("266", number = "562")),
          )
        )
      )
      .containsExactly("320", "320-561", "266", "266-562")
  }

  @Test
  fun `a section with no meetings or instructor links nothing`() {
    val unstaffed = { subject: String ->
      line(subject, start = "") +
        mapOf("end_time" to "", "mon" to "false", "facility" to "", "instructor_id" to "")
    }

    assertThat(
        crossListings(offerings(1272, emptyList(), listOf(unstaffed("320"), unstaffed("266"))))
      )
      .containsExactly("320", "320-561", "266", "266-561")
  }

  @Test
  fun `the course is named by its lowest offer number`() {
    assertThat(
        crossListings(
            offerings(1272, emptyList(), listOf(line("100", offer = "2"), line("900", offer = "1")))
          )
          .values
      )
      .containsExactly("900-561", "900-561")
  }

  @Test
  fun `before offer numbers the course is named by its lowest subject code`() {
    assertThat(crossListings(offerings(1102, emptyList(), listOf(line("900"), line("100")))).values)
      .containsExactly("100-561", "100-561")
  }

  @Test
  fun `distinct offer numbers confirm a cross-listing`() {
    assertThat(
        offerings(1272, emptyList(), listOf(line("320", offer = "1"), line("266", offer = "2")))
          .map {
            it.getValue("cross_listing_basis")
          }
      )
      .containsExactly(Basis.OFFER_NUMBERS, Basis.OFFER_NUMBERS)
  }

  @Test
  fun `a repeated offer number leaves only the shared sections`() {
    assertThat(
        offerings(1272, emptyList(), listOf(line("320", offer = "1"), line("266", offer = "1")))
          .map {
            it.getValue("cross_listing_basis")
          }
      )
      .containsExactly(Basis.SHARED_SECTIONS, Basis.SHARED_SECTIONS)
  }

  @Test
  fun `before offer numbers only shared sections show a cross-listing`() {
    assertThat(
        offerings(1102, emptyList(), listOf(line("320"))).single().getValue("cross_listing_basis")
      )
      .isEqualTo(Basis.SHARED_SECTIONS)
  }

  @Test
  fun `the title comes from the term's grade report`() {
    assertThat(
        offerings(1272, listOf(grade("320", name = "ML")), listOf(line("320")))
          .single()
          .getValue("title")
      )
      .isEqualTo("ML")
  }

  @Test
  fun `a listing only in the grade report has an unknown cross-listing`() {
    assertThat(offerings(1032, listOf(grade("320", name = "ML")), emptyList()).single())
      .containsAtLeast(
        "offer",
        "",
        "cross_listing",
        "320-561",
        "cross_listing_basis",
        Basis.UNKNOWN,
      )
  }
}
