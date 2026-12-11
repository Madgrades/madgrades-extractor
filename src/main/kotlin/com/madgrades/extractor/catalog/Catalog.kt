package com.madgrades.extractor.catalog

/**
 * One catalog edition: an academic year (`2025-26`) printed in the fall or updated in the spring.
 * Catalog facts belong to an edition, not a term. [name] is the archive's folder name, such as
 * `2025-26-fall`.
 */
data class CatalogIssue(val academicYear: String, val issue: String) : Comparable<CatalogIssue> {
  val name: String
    get() = "$academicYear-$issue"

  override fun compareTo(other: CatalogIssue): Int =
    compareValuesBy(this, other, { it.academicYear }, { if (it.issue == "fall") 0 else 1 })

  companion object {
    /** Guide's names vary: `2025-2026-fall-courses.pdf`, `2026-27-fall-courses.pdf`. */
    private val FILE =
      Regex("""^(\d{4})-(\d{2}|\d{4})[-_](fall|spring)[-_]courses\.pdf$""", RegexOption.IGNORE_CASE)
    private val FOLDER = Regex("""^(\d{4})-(\d{2})-(fall|spring)$""")

    /** Reads the edition from Guide's file name, such as `2025-2026-fall-courses.pdf`. */
    fun fromFileName(name: String): CatalogIssue? =
      FILE.find(name)
        ?.takeIf { it.groupValues[2].toInt() % 100 == (it.groupValues[1].toInt() + 1) % 100 }
        ?.let {
          CatalogIssue(
            "${it.groupValues[1]}-${it.groupValues[2].takeLast(2)}",
            it.groupValues[3].lowercase(),
          )
        }

    /** Reads the edition from the archive's folder name, such as `2025-26-fall`. */
    fun fromFolderName(name: String?): CatalogIssue? =
      FOLDER.find(name ?: return null)
        ?.takeIf { (it.groupValues[1].toInt() + 1) % 100 == it.groupValues[2].toInt() }
        ?.let { CatalogIssue("${it.groupValues[1]}-${it.groupValues[2]}", it.groupValues[3]) }
  }
}

/** A course entry with its requisite read and designations parsed. */
data class CatalogCourse(
  val entry: CourseEntry,
  val requisite: ParsedRequisite,
  val designations: List<Designation>,
  /** Every subject whose section printed this course. */
  val sections: List<String>,
)

/** One issue's parsed courses and what went wrong reading them. */
data class ParsedCatalog(
  val issue: CatalogIssue,
  val courses: List<CatalogCourse>,
  val entries: CourseEntries,
  /**
   * Requisite courses in neither this edition nor, when known, any term's offerings, with the
   * courses that name them. Mostly retired courses and the catalog's own typos (`PYSCH 460`).
   */
  val unresolved: Map<String, List<String>>,
  /** Catalog subjects Madgrades has no grades or sections for, when known. */
  val unknownSubjects: List<String>,
  /**
   * Cross-listed courses whose copies under different subjects disagree. CourseLeaf prints them
   * from separate records, and they do differ (a requisite updated under one subject only), so
   * these are reported rather than failed. The copy with the most fields is kept.
   */
  val disagreements: List<String>,
  val problems: List<String>,
)

/** What the run knows from outside the catalog, for checks against the rest of Madgrades' data. */
data class KnownCourses(val subjects: Set<String>, val courses: Set<String>)

object Catalog {
  /**
   * Builds an issue's courses from its entries. A course printed under several subjects is kept
   * once, and copies that disagree are listed. Knowledge from outside the catalog ([known]) is
   * reported, never failed: the catalog has subjects with no grades yet and typos in requisites.
   * Requisite references must resolve to a course in this issue or one Madgrades has seen offered.
   */
  fun build(issue: CatalogIssue, entries: CourseEntries, known: KnownCourses?): ParsedCatalog {
    val problems = entries.problems.toMutableList()
    val byCode = linkedMapOf<String, MutableList<CourseEntry>>()
    for (entry in entries.entries) byCode.getOrPut(entry.code) { mutableListOf() } += entry
    val chosen = linkedMapOf<String, CourseEntry>()
    val disagreements = mutableListOf<String>()
    for ((code, copies) in byCode) {
      chosen[code] = copies.maxBy { filledFields(it) }
      for (copy in copies) {
        val differences = differences(comparable(chosen.getValue(code)), comparable(copy))
        if (differences.isNotEmpty()) {
          disagreements +=
            "$code: printed differently under ${chosen.getValue(code).section} and ${copy.section}: $differences"
        }
      }
    }
    val aliases = mutableMapOf<String, String>()
    for (code in byCode.keys) {
      val entry = chosen.getValue(code)
      for (subject in entry.listings) aliases["$subject ${entry.number}"] = code
    }
    val subjects = entries.subjects.values.toSet() + byCode.values.flatMap { it.first().listings }
    val parser = RequisiteParser(subjects + (known?.subjects ?: emptySet()), aliases)
    val courses =
      byCode.values.map { copies ->
        val entry = chosen.getValue(copies.first().code)
        CatalogCourse(
          entry = entry,
          requisite = parser.parse(entry.requisites),
          designations = entry.designations.map { Designations.parse(it) },
          sections = copies.map { it.section }.distinct(),
        )
      }
    val unresolved = sortedMapOf<String, MutableList<String>>()
    for (course in courses) {
      val tree = course.requisite.tree ?: continue
      for (ref in tree.walk().filterIsInstance<Requisite.Course>()) {
        if (ref.code in byCode || known?.courses?.contains(ref.code) == true) continue
        unresolved.getOrPut(ref.code) { mutableListOf() } += course.entry.code
      }
    }
    val unknownSubjects =
      if (known == null) emptyList()
      else (courses.flatMap { it.entry.listings }.toSortedSet() - known.subjects).toList()
    return ParsedCatalog(
      issue,
      courses,
      entries,
      unresolved,
      unknownSubjects,
      disagreements,
      problems,
    )
  }

  /** Subjects whose entry count moved by more than [tolerance] and [slack] since [previous]. */
  fun compareCounts(
    previous: ParsedCatalog,
    current: ParsedCatalog,
    tolerance: Double = 0.10,
    slack: Int = 5,
  ): List<String> {
    fun counts(catalog: ParsedCatalog) =
      catalog.entries.entries.groupingBy { it.section }.eachCount()
    val before = counts(previous)
    val after = counts(current)
    return before.keys.intersect(after.keys).sorted().mapNotNull { subject ->
      val old = before.getValue(subject)
      val new = after.getValue(subject)
      if (kotlin.math.abs(new - old) > maxOf(old * tolerance, slack.toDouble())) {
        "$subject: $new entries, ${previous.issue.name} had $old"
      } else {
        null
      }
    }
  }

  private fun comparable(entry: CourseEntry) =
    entry.copy(listings = entry.listings.sorted(), section = "", firstPage = 0, lastPage = 0)

  private fun filledFields(entry: CourseEntry): Int =
    listOf(entry.requisites, entry.repeatable, entry.lastTaught, entry.learningOutcomes).count {
      it != null
    } + if (entry.designations.isEmpty()) 0 else 1

  /**
   * The fields two copies of a course disagree on. A copy may lack trailing fields the other has:
   * CourseLeaf sometimes drops the end of an entry at a page bottom under one subject only.
   */
  private fun differences(a: CourseEntry, b: CourseEntry): String {
    val fields =
      listOf<Pair<String, (CourseEntry) -> Any?>>(
        "title" to { it.title },
        "credits" to { it.credits },
        "description" to { it.description },
        "requisites" to { it.requisites },
        "designations" to { it.designations },
        "repeatable" to { it.repeatable },
        "last taught" to { it.lastTaught },
        "learning outcomes" to { it.learningOutcomes },
      )
    return fields
      .filter { (_, get) -> get(a) != get(b) && get(b) != null && get(b) != emptyList<String>() }
      .joinToString("; ") { (name, get) -> "$name \"${get(a)}\" vs \"${get(b)}\"" }
  }

  /** Madgrades' term code for a catalog's `Last Taught: Fall 2025`, e.g. 1262. */
  fun termCode(lastTaught: String?): Int? {
    val match =
      Regex("""^(Fall|Spring|Summer) (\d{4})$""").find(lastTaught ?: return null) ?: return null
    val year = match.groupValues[2].toInt() - 1900
    return when (match.groupValues[1]) {
      "Fall" -> (year + 1) * 10 + 2
      "Spring" -> year * 10 + 4
      else -> year * 10 + 6
    }
  }
}
