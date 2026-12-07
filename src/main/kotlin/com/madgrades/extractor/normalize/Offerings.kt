package com.madgrades.extractor.normalize

/**
 * DIRs from this term on number each listing of a cross-listed course (its offering number, 1, 2,
 * …), as the registrar's system does. Earlier DIRs print 1 for every listing of a cross-listed
 * course, so only shared sections show the cross-listing.
 */
internal const val FIRST_TERM_WITH_OFFER_NUMBERS = 1204

/** How a term's cross-listing was worked out, in the `cross_listing_basis` column. */
internal object Basis {
  /** Shared sections, confirmed by distinct offer numbers. */
  const val OFFER_NUMBERS = "offer_numbers"
  /** Shared sections only. */
  const val SHARED_SECTIONS = "shared_sections"
  /** The term has no DIR, so its cross-listing is unknown. */
  const val UNKNOWN = ""
}

/**
 * One term's course offerings: one row per listing (subject, number and offer number), with its
 * title from that term's grade report (its most common, if the report prints several) and the
 * cross-listed course it belongs to.
 *
 * The reports don't say which listings are cross-listed, so it's inferred: listings with the same
 * course number that share an identical section (same session, component, section number, meetings
 * and instructors) are one course, as the registrar combines a cross-listed course's sections. Each
 * cross-listed course is named by its listing with the lowest offer number, then subject code, as
 * `<subject_code>-<course_number>`.
 *
 * Listings only in the grade report (terms before the DIRs, or courses the DIR doesn't list) get a
 * blank offer number and an unknown basis.
 */
internal fun offerings(
  term: Int,
  grades: List<Map<String, String>>,
  dir: List<Map<String, String>>,
): List<Map<String, String>> {
  val titles =
    grades
      .groupBy { it.getValue("subject_code") to it.getValue("course_number") }
      .mapValues { (_, rows) ->
        LatestValue().apply { rows.forEach { add(term, it.getValue("course_name")) } }.value()
      }

  val listings = dir.map(::Listing).distinct()
  val courses = crossListedCourses(dir, listings)
  val fromDir = listings.map { listing ->
    val course = courses.getValue(listing)
    val offers = course.map { it.offer }
    val basis =
      if (term >= FIRST_TERM_WITH_OFFER_NUMBERS && offers.distinct().size == offers.size) {
        Basis.OFFER_NUMBERS
      } else {
        Basis.SHARED_SECTIONS
      }
    listing.row(
      term,
      titles[listing.subject to listing.number].orEmpty(),
      course.minWith(PRIMARY).id,
      basis,
    )
  }
  val inDir = listings.map { it.subject to it.number }.toSet()
  val gradesOnly =
    titles.keys
      .filter { it !in inDir }
      .map { (subject, number) ->
        val listing = Listing(subject, number, offer = "")
        listing.row(term, titles.getValue(subject to number), listing.id, Basis.UNKNOWN)
      }
  return fromDir + gradesOnly
}

private data class Listing(val subject: String, val number: String, val offer: String) {
  constructor(
    row: Map<String, String>
  ) : this(row.getValue("subject_code"), row.getValue("course_number"), row.getValue("offer"))

  val id = "$subject-$number"

  fun row(term: Int, title: String, crossListing: String, basis: String) =
    mapOf(
      "term_code" to "$term",
      "subject_code" to subject,
      "course_number" to number,
      "offer" to offer,
      "title" to title,
      "cross_listing" to crossListing,
      "cross_listing_basis" to basis,
    )
}

/** Lowest offer number, then subject code, compared as numbers. */
private val PRIMARY: Comparator<Listing> =
  Comparator<Listing> { a, b -> compareKeys(a.offer, b.offer) }
    .thenComparator { a, b -> compareKeys(a.subject, b.subject) }

/** Each listing's cross-listed course: the listings it's connected to by shared sections. */
private fun crossListedCourses(
  dir: List<Map<String, String>>,
  listings: List<Listing>,
): Map<Listing, List<Listing>> {
  val parent = listings.associateWith { it }.toMutableMap()
  fun root(listing: Listing): Listing {
    var current = listing
    while (parent.getValue(current) != current) current = parent.getValue(current)
    return current
  }

  // A section, with everything that would make it the same class in another listing. A section
  // with no meetings and no instructor (e.g. an unstaffed independent study) says nothing.
  val sections =
    dir
      .groupBy { row ->
        Listing(row) to listOf("session", "component", "section").map(row::getValue)
      }
      .mapValues { (_, rows) ->
        val meetings =
          rows
            .filter(::meets)
            .map { row -> Tables.MEETINGS.key.map(row::getValue).drop(Tables.SECTIONS.key.size) }
            .toSet()
        val instructors =
          rows.map { it.getValue("instructor_id") }.filter { it.isNotEmpty() }.toSet()
        if (meetings.isEmpty() && instructors.isEmpty()) null else meetings to instructors
      }
  sections.entries
    .filter { it.value != null }
    .groupBy(
      { (key, signature) -> Triple(key.first.number, key.second, signature) },
      { it.key.first },
    )
    .values
    .forEach { shared -> shared.drop(1).forEach { parent[root(it)] = root(shared.first()) } }

  val byRoot = listings.groupBy(::root)
  return listings.associateWith { byRoot.getValue(root(it)) }
}
