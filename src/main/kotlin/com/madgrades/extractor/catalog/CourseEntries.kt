package com.madgrades.extractor.catalog

import java.text.Normalizer

/** A course's credits as printed: `3 credits.` is 3 to 3, `1-6 credits.` is 1 to 6. */
data class CreditRange(val min: Int, val max: Int)

/**
 * One course entry in a catalog's courses PDF, its fields as printed with wrapped lines joined.
 * [listings] are the subjects in its header, cross-listings included, so [code] is `COMP SCI/E C E
 * 354`.
 */
data class CourseEntry(
  val listings: List<String>,
  val number: Int,
  val title: String,
  val credits: CreditRange,
  val description: String,
  val requisites: String?,
  val designations: List<String>,
  val repeatable: String?,
  val lastTaught: String?,
  val learningOutcomes: String?,
  /**
   * The subject whose section printed it. A cross-listed course prints under each of its subjects,
   * with that subject listed first.
   */
  val section: String,
  val firstPage: Int,
  val lastPage: Int,
  /** The column its header is in: 1 left, 2 right, 0 full width. */
  val column: Int = 0,
) {
  val code: String
    get() = "${listings.sorted().joinToString("/")} $number"
}

/**
 * One entry as printed, before anything is read from it: the page and column of its header, the
 * header with any wrapped title lines, the credits line, the description, and each labelled field
 * with its label. Lines are separated by newlines.
 */
data class RawEntry(
  val page: Int,
  val column: Int,
  val lastPage: Int,
  val header: String,
  val credits: String,
  val description: String,
  val fields: Map<Field, String>,
)

/** A table of contents line naming a subject, as printed. */
data class TocLine(val page: Int, val text: String)

/** A courses PDF's entries and subject lines as printed, and the lines that belong to no entry. */
data class RawCatalog(
  val entries: List<RawEntry>,
  val toc: List<TocLine>,
  val unassignedLines: Int,
  val totalLines: Int,
  val problems: List<String>,
)

/** The labelled fields of an entry, in the order CourseLeaf prints them. */
enum class Field(val label: String) {
  REQUISITES("Requisites:"),
  DESIGNATION("Course Designation:"),
  REPEATABLE("Repeatable for Credit:"),
  LAST_TAUGHT("Last Taught:"),
  LEARNING_OUTCOMES("Learning Outcomes:"),
}

/** The result of reading every entry: the entries, and the lines that belong to none. */
data class CourseEntries(
  val entries: List<CourseEntry>,
  /** Subject codes from the table of contents, by subject name as printed. */
  val subjects: Map<String, String>,
  /** Lines before the first entry and the introductions where each subject starts. */
  val unassignedLines: Int,
  val totalLines: Int,
  val problems: List<String>,
)

/**
 * Splits a courses PDF's lines into entries, enforcing what every entry must look like. A problem
 * here fails the run: the catalog's layout changed, and guessing would lose or misplace text.
 */
object CourseEntryReader {
  /** `COMP SCI/E C E 354 — MACHINE ORGANIZATION AND`: subjects, number, start of the title. */
  val HEADER =
    Regex(
      """^([A-Z][A-Z&\- ]*\.?(?: \d{1,3})?(?:/[A-Z][A-Z&\- ]*\.?(?: \d{1,3})?)*) (\d{1,3})\.? —(?: (.*))?$"""
    )
  /** A course number before a dash anywhere in a line: a header the header pattern missed. */
  private val HEADER_LIKE = Regex("""\b\d{1,3}\.? — [A-Z]""")
  /** A title wraps to at most this many lines; more means the credits line is missing. */
  private const val MAX_TITLE_LINES = 3
  private val LAST_TAUGHT = Regex("""^(Fall|Spring|Summer) \d{4}$""")
  private val REPEATABLE = Regex("""^(Yes|No)\b""")
  private val CREDITS = Regex("""^(\d+)(?:-(\d+))? credits?\.$""")

  /** `Computer Sciences (COMP SCI) ....... 651` in the table of contents. */
  private val TOC_SUBJECT = Regex("""^(.+) \(([A-Z][A-Z&\- ]*)\) ?\.{2,}.*\d+$""")

  /** A cross-listed header too long for one line: `A/B/C/D 911` then `— TITLE` below it. */
  private val SPLIT_HEADER =
    Regex("""^[A-Z][A-Z&\- ]*(?: \d{1,3})?(?:/[A-Z][A-Z&\- ]*(?: \d{1,3})?)* \d{1,3}$""")

  /**
   * Two or more listings and nothing else: the first line of a header wrapped before its number.
   */
  private val LISTINGS = Regex("""^[A-Z][A-Z&\- ]*(?:/[A-Z][A-Z&\- ]*)+(?<=[A-Z])$""")

  /** Joins headers that wrap before their dash or inside their listings, so each is one line. */
  private fun joinSplitHeaders(lines: List<CatalogLine>): List<CatalogLine> {
    val out = mutableListOf<CatalogLine>()
    for (line in lines) {
      val previous = out.lastOrNull()
      val joined = previous?.text + line.text
      if (previous != null && line.text.startsWith("— ") && SPLIT_HEADER.matches(previous.text)) {
        out[out.size - 1] = previous.copy(text = previous.text + " " + line.text)
      } else if (
        previous != null &&
          LISTINGS.matches(previous.text) &&
          HEADER.matches(previous.text + " " + line.text)
      ) {
        // Or at a space: `A/B/C` then `277 — TITLE`, or `A/LACIS/POLI` then `SCI/SOC 982 — TITLE`.
        out[out.size - 1] = previous.copy(text = previous.text + " " + line.text)
      } else if (
        previous != null &&
          (previous.text.endsWith("/") || previous.text.endsWith("-")) &&
          (HEADER.matches(joined) || SPLIT_HEADER.matches(joined))
      ) {
        // A long cross-listing wraps after a slash or a hyphen: `A/B/C/` then `D 277 — TITLE`, or
        // `A/PHMCOL-` then `M 621 — TITLE`.
        out[out.size - 1] = previous.copy(text = joined)
      } else {
        out += line
      }
    }
    return out
  }

  /** Reads [catalogLines] into entries: [readRaw], then [parse]. */
  fun read(catalogLines: List<CatalogLine>): CourseEntries = parse(readRaw(catalogLines))

  /**
   * Splits a courses PDF's lines into entries as printed, interpreting nothing: each entry's
   * header, credits line, description and labelled fields keep their lines, and the table of
   * contents keeps its subject lines.
   */
  fun readRaw(catalogLines: List<CatalogLine>): RawCatalog {
    val lines = joinSplitHeaders(catalogLines)
    val toc =
      lines.filter { TOC_SUBJECT.containsMatchIn(it.text) }.map { TocLine(it.source.page, it.text) }
    val problems = mutableListOf<String>()
    val entries = mutableListOf<RawEntry>()
    var unassigned = 0
    var current: Builder? = null

    fun finish() {
      current?.let { builder -> builder.build(problems)?.let { entries += it } }
      current = null
    }

    for (line in lines) {
      if (line.heading) {
        finish()
        unassigned++
        continue
      }
      if (HEADER.find(line.text) != null) {
        finish()
        current = Builder(line)
        continue
      }
      if (HEADER_LIKE.containsMatchIn(line.text)) {
        problems +=
          "page ${line.source.page}: \"${line.text}\" looks like a course header but doesn't parse"
      }
      val builder = current
      if (builder == null) {
        unassigned++
      } else {
        builder.add(line, problems)
      }
    }
    finish()
    return RawCatalog(entries, toc, unassigned, lines.size, problems)
  }

  /** Reads raw entries' printed text into fields, checking what each must look like. */
  fun parse(raw: RawCatalog): CourseEntries {
    val subjects = linkedMapOf<String, String>()
    for (line in raw.toc) {
      TOC_SUBJECT.find(line.text)?.let { subjects[it.groupValues[1].trim()] = it.groupValues[2] }
    }
    val problems = raw.problems.toMutableList()
    val entries = raw.entries.mapNotNull { parseEntry(printable(it), problems) }
    return CourseEntries(entries, subjects, raw.unassignedLines, raw.totalLines, problems)
  }

  /**
   * [raw] in Unicode's compatibility form (NFKC): older editions set "fi" and "fl" as single
   * ligature characters, which would make the same text read as a change from one edition to the
   * next.
   */
  private fun printable(raw: RawEntry): RawEntry {
    fun nfkc(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
    return raw.copy(
      header = nfkc(raw.header),
      credits = nfkc(raw.credits),
      description = nfkc(raw.description),
      fields = raw.fields.mapValues { nfkc(it.value) },
    )
  }

  private fun parseEntry(raw: RawEntry, problems: MutableList<String>): CourseEntry? {
    val headerLines = raw.header.split("\n")
    val header = HEADER.find(headerLines.first())
    if (header == null) {
      problems += "page ${raw.page}: \"${headerLines.first()}\" is not a course header"
      return null
    }
    // Older editions number some listings in the header: `ANTHRO/DS 264/HISTORY 264`.
    val printed = header.groupValues[1].split("/").map { it.trim() }
    // A stray period (`CIV ENGR./E M A/M E 508.`) is a typo in the source.
    val listings = printed.map { it.replace(Regex(""" \d{1,3}$"""), "").removeSuffix(".") }
    val numbers = printed.mapNotNull { Regex(""" (\d{1,3})$""").find(it)?.groupValues?.get(1) }
    if (numbers.any { it != header.groupValues[2] }) {
      problems += "${headerLines.first()} (page ${raw.page}): listings carry different numbers"
    }
    val number = header.groupValues[2].toInt()
    val where = "${listings.joinToString("/")} $number (page ${raw.page})"
    val credits = CREDITS.find(raw.credits)
    if (credits == null) {
      problems += "$where: credits line \"${raw.credits}\" doesn't parse"
      return null
    }
    val min = credits.groupValues[1].toInt()
    fun lines(field: Field) =
      raw.fields[field]?.split("\n")?.let {
        listOf(it.first().removePrefix(field.label).trim()) + it.drop(1)
      }
    fun joined(field: Field) = lines(field)?.let { join(it) }
    // Text from the next entry bleeding into a field shows up as a value of the wrong shape.
    joined(Field.LAST_TAUGHT)?.let {
      if (!LAST_TAUGHT.matches(it)) problems += "$where: Last Taught is \"$it\""
    }
    joined(Field.REPEATABLE)?.let {
      if (!REPEATABLE.containsMatchIn(it)) problems += "$where: Repeatable for Credit is \"$it\""
    }
    return CourseEntry(
      listings = listings,
      number = number,
      title = join(listOf(header.groupValues[3]) + headerLines.drop(1)),
      credits = CreditRange(min, credits.groupValues[2].ifEmpty { null }?.toInt() ?: min),
      description = join(raw.description.split("\n")),
      requisites = joined(Field.REQUISITES),
      designations = lines(Field.DESIGNATION)?.let { designationLines(it) } ?: emptyList(),
      repeatable = joined(Field.REPEATABLE),
      lastTaught = joined(Field.LAST_TAUGHT),
      learningOutcomes = lines(Field.LEARNING_OUTCOMES)?.joinToString("\n")?.trim(),
      section = listings.first(),
      firstPage = raw.page,
      lastPage = raw.lastPage,
      column = raw.column,
    )
  }

  /** Collects one entry's printed lines, sorting them into header, credits, description, fields. */
  private class Builder(val header: CatalogLine) {
    val headerLines = mutableListOf(header.text)
    var credits: String? = null
    val description = mutableListOf<String>()
    val fields = linkedMapOf<Field, MutableList<String>>()
    var field: Field? = null
    var lastPage = header.source.page
    val where = "${header.text} (page ${header.source.page})"

    fun add(line: CatalogLine, problems: MutableList<String>) {
      lastPage = line.source.page
      val text = line.text
      if (credits == null) {
        when {
          CREDITS.containsMatchIn(text) -> credits = text
          // Titles are capitals except in 2023-24 spring, so a wrapped title is any short run of
          // lines before the credits line that isn't a field.
          headerLines.size < MAX_TITLE_LINES && Field.values().none { text.startsWith(it.label) } ->
            headerLines += text
          else -> problems += "$where: \"$text\" comes before the credits line"
        }
        return
      }
      val label = Field.entries.firstOrNull { text.startsWith(it.label) }
      if (label != null) {
        if (label in fields) problems += "$where: ${label.label} appears twice"
        field = label
        fields[label] = mutableListOf(text)
        return
      }
      val open = field
      if (open == null) description += text else fields.getValue(open) += text
    }

    fun build(problems: MutableList<String>): RawEntry? {
      val printedCredits = credits
      if (printedCredits == null) {
        problems += "$where: no credits line after the header"
        return null
      }
      return RawEntry(
        page = header.source.page,
        column = header.source.column,
        lastPage = lastPage,
        header = headerLines.joinToString("\n"),
        credits = printedCredits,
        description = description.joinToString("\n"),
        fields = fields.mapValues { it.value.joinToString("\n") },
      )
    }
  }

  /**
   * Joins wrapped lines with spaces. A line ending in a hyphen or slash joins without one, so
   * `decision-` and `making` read `decision-making`, and `graduate/` and `professional` read
   * `graduate/professional`.
   */
  fun join(lines: List<String>): String {
    val out = StringBuilder()
    for (line in lines.map { it.trim() }.filter { it.isNotEmpty() }) {
      val hyphenated = out.length > 1 && out.endsWith('-') && out[out.length - 2].isLetter()
      if (out.isNotEmpty() && !hyphenated && !out.endsWith('/')) {
        out.append(' ')
      }
      out.append(line)
    }
    return out.toString()
  }

  /**
   * One designation per line, joining a wrapped line (one with no `Category - `) to the one above.
   */
  private fun designationLines(lines: List<String>): List<String> {
    val out = mutableListOf<String>()
    for (line in lines.map { it.trim() }.filter { it.isNotEmpty() }) {
      if (out.isEmpty() || Designations.CATEGORY.find(line) != null) out += line
      else out[out.size - 1] = out.last() + " " + line
    }
    return out
  }
}
