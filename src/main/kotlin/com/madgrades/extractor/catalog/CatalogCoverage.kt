package com.madgrades.extractor.catalog

/** How much of each edition was read: entries, fields and requisite parse status. */
object CatalogCoverage {
  data class Counts(
    val courses: Int,
    val withRequisites: Int,
    val full: Int,
    val partial: Int,
    val unparsed: Int,
    val withDescription: Int,
    val withDesignations: Int,
    val withLastTaught: Int,
  )

  fun counts(catalog: ParsedCatalog): Counts {
    val courses = catalog.courses
    val statuses = courses.filter { it.entry.requisites != null }.map { it.requisite.status }
    return Counts(
      courses = courses.size,
      withRequisites = statuses.count { it != ParseStatus.NONE },
      full = statuses.count { it == ParseStatus.FULL },
      partial = statuses.count { it == ParseStatus.PARTIAL },
      unparsed = statuses.count { it == ParseStatus.UNPARSED },
      withDescription = courses.count { it.entry.description.isNotEmpty() },
      withDesignations = courses.count { it.designations.isNotEmpty() },
      withLastTaught = courses.count { Catalog.termCode(it.entry.lastTaught) != null },
    )
  }

  /** A Markdown report: a row per edition, then each edition's most common unread phrases. */
  fun report(catalogs: List<ParsedCatalog>): String = buildString {
    appendLine("# Catalog coverage")
    appendLine()
    appendLine(
      "Requisites read fully have every phrase in the tree; partly read ones keep the phrases the " +
        "grammar doesn't know as text. `None` and exclusion-only requisites aren't counted."
    )
    appendLine()
    appendLine(
      "| Edition | Courses | Description | Designations | Last taught | Requisites | Full | Partial | Unparsed | Unresolved refs |"
    )
    appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
    for (catalog in catalogs) {
      val c = counts(catalog)
      appendLine(
        "| ${catalog.issue.name} | ${c.courses} | ${c.withDescription} | ${c.withDesignations} | " +
          "${c.withLastTaught} | ${c.withRequisites} | ${c.full} (${percent(c.full, c.withRequisites)}) | " +
          "${c.partial} | ${c.unparsed} | ${catalog.unresolved.size} |"
      )
    }
    for ((index, catalog) in catalogs.withIndex()) {
      val moved =
        catalogs.getOrNull(index - 1)?.let { Catalog.compareCounts(it, catalog) } ?: emptyList()
      val phrases =
        catalog.courses
          .flatMap { it.requisite.unparsed }
          .map { it.replace(Regex("""\d+"""), "N").take(80) }
          .groupingBy { it }
          .eachCount()
          .entries
          .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
          .take(TOP_PHRASES)
      appendLine()
      appendLine("## ${catalog.issue.name}: most common unread phrases")
      appendLine()
      for ((phrase, count) in phrases) appendLine("- $count: `${phrase.replace("`", "'")}`")
      if (moved.isNotEmpty()) {
        appendLine()
        appendLine(
          "Subjects whose entry count moved by more than 10% and 5 entries since the edition " +
            "before (departments merge and retire courses, so this is for review, not a failure):"
        )
        appendLine()
        for (line in moved) appendLine("- $line")
      }
      if (catalog.disagreements.isNotEmpty()) {
        appendLine()
        appendLine("Cross-listed copies that disagree (the fuller copy is kept):")
        appendLine()
        for (line in catalog.disagreements) appendLine("- ${line.replace("\n", " ").take(300)}")
      }
      if (catalog.unknownSubjects.isNotEmpty()) {
        appendLine()
        appendLine(
          "Subjects Madgrades has no sections for: " + catalog.unknownSubjects.joinToString(", ")
        )
      }
      if (catalog.unresolved.isNotEmpty()) {
        appendLine()
        appendLine("Requisite courses in neither this edition nor Madgrades' offerings:")
        appendLine()
        for ((ref, from) in catalog.unresolved) appendLine(
          "- $ref, in ${from.distinct().joinToString()}"
        )
      }
    }
  }

  private fun percent(part: Int, whole: Int): String =
    if (whole == 0) "n/a" else "%.1f%%".format(100.0 * part / whole)

  private const val TOP_PHRASES = 25
}
