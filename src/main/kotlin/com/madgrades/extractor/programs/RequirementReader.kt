package com.madgrades.extractor.programs

/**
 * Reads a [program]'s requirement tables, one after another, into numbered groups, items and
 * ranges.
 */
internal class RequirementReader(private val program: Int) {
  val groups = mutableListOf<RequirementGroup>()
  val items = mutableListOf<RequirementItem>()
  val ranges = mutableListOf<RequirementRange>()

  /** Whether the last row read is a footnote left out for naming a course. */
  private var cutFootnote = false

  /** A row of a table: its first line and those it wraps onto. */
  private class Row(val lines: List<TableLine>, or: Boolean = false) {
    val first = lines.first()

    /** The cells across, a line at a time, as a label prints them. */
    val text = clean(lines.joinToString(" ") { "${it.code} ${it.title}" })
    val code = (if (or) "or " else "") + join(lines.map { it.code })
    val title = clean(lines.joinToString(" ") { it.title })
    val creditsText = clean(lines.joinToString(" ") { it.credits })
    val credits = Credits.parse(creditsText)
  }

  /** The group being read, and where its courses start across the page. */
  private inner class Open(val group: RequirementGroup, val indent: Int) {
    var itemIndent: Int? = null
    var items = 0
    var alternatives = 0
    var credited = false
  }

  /**
   * Adds a group for what [asks] of a section whose own headings hold the tables. The numbers of
   * courses its words name are ranges to choose from when [ranged].
   */
  fun note(section: String, asks: List<String>, page: Int, column: Int, ranged: Boolean) {
    val label = asks.joinToString(" ")
    val total = STATED_TOTAL.matchEntire(label)?.groupValues?.get(1)?.let(Credits::parse)
    add(section, if (total == null) label else TOTAL, null, total, page, column, ranged)
  }

  /** Adds [text] to the last group's label when that is a row cut off mid-sentence. */
  fun goOn(text: String) {
    val last = groups.lastOrNull() ?: return
    if (cutFootnote || last.label == TOTAL) return
    if (
      last.label.isEmpty() || last.label.last() in ".:;" || items.lastOrNull()?.group == last.group
    )
      return
    groups[groups.size - 1] = last.copy(label = plain("${last.label} $text"), rule = null)
  }

  /** Gives the groups from index [from] on the section [name], once their rules are read. */
  fun rename(from: Int, name: String) {
    for (i in from until groups.size) groups[i] = groups[i].copy(section = name)
  }

  /**
   * Reads a table under [section], whose instructions right above it are [asks]. [over] is the rule
   * the heading above gives each list under it, for a table that is one list and states no rule.
   */
  fun table(
    section: String,
    asks: List<String>,
    lines: List<TableLine>,
    over: GroupRule? = null,
  ) {
    val rows = alternatives(rows(lines))
    val firstGroup = groups.size
    // The groups whose choice goes on past their items, to such as "Any DANCE course".
    val wider = mutableSetOf<Int>()
    var open: Open? = null
    var total: Credits? = null
    var totalLine: TableLine? = null
    val intro = clean(asks.joinToString(" "))
    fun start(label: String, rule: GroupRule?, credits: Credits?, line: TableLine) =
      Open(add(section, label, rule, credits, line.page, line.column), line.indent).also {
        open = it
      }
    for ((index, row) in rows.withIndex()) {
      if (row.code.startsWith(TOTAL) || row.text.startsWith(TOTAL)) {
        total = row.credits
        totalLine = row.first
        break
      }
      // A footnote's mark on its own line.
      if (row.code.all { it.isDigit() } && row.title.isEmpty()) continue
      val course = CourseRow.parse(row.code, row.title)
      // A footnote that names a course, with the link the Guide's PDF prints after its code.
      cutFootnote =
        course != null &&
          (row.title.contains("(http") || row.first.indent in FOOTNOTE && row.credits == null)
      if (cutFootnote) continue
      if (course == null) {
        // A note under a label that asks for a number, before any course, such as "Only one linear
        // algebra course may count towards the major", belongs to that label.
        val rule = GroupRule.read(row.text)
        val above = open
        if (
          above != null &&
            above.items == 0 &&
            GroupRule.asks(above.group.label) &&
            rule == null &&
            row.credits == null &&
            !row.first.bold &&
            row.text.length > LONG_LABEL &&
            (row.text.endsWith(".") || CAP.containsMatchIn(row.text))
        ) {
          val noted =
            above.group.copy(
              label = "${above.group.label} ${plain(row.text)}",
              rule = above.group.rule.takeUnless { GroupRule.widens(row.text) },
            )
          groups[groups.size - 1] = noted
          open = Open(noted, above.indent)
          continue
        }
        // A row among a label's courses set as they are, such as "Any DANCE course", is one more
        // choice. Where courses are set as far left as their label, such a row is the next label.
        val next = rows.getOrNull(index + 1)
        if (
          above != null &&
            above.itemIndent == row.first.indent &&
            (next == null || next.first.indent <= row.first.indent) &&
            (above.indent < row.first.indent || ANY_COURSE.containsMatchIn(row.text)) &&
            rule == null &&
            !row.first.bold &&
            !row.text.endsWith(":")
        ) {
          add(section, row.text, null, row.credits, row.first.page, row.first.column)
          wider += above.group.group
          continue
        }
        // "Placement into MATH 221", or "3 additional SPANISH credits numbered 300 or above", above
        // the courses that can be taken instead is one of the choices, and told in the label.
        if (
          above != null &&
            above.items == 0 &&
            GroupRule.asks(above.group.label) &&
            above.indent < row.first.indent &&
            next?.first?.indent == row.first.indent &&
            CourseRow.parse(next.code, next.title) != null &&
            (PROOF.containsMatchIn(row.text) ||
              row.credits == null && NUMBERED.containsMatchIn(row.text)) &&
            !row.first.bold &&
            !row.text.endsWith(":")
        ) {
          val with = above.group.copy(label = "${above.group.label} ${plain(row.text)}")
          groups[groups.size - 1] = with
          open = Open(with, above.indent)
          wider += with.group
          continue
        }
        // "Up to 3 credits from courses below can go toward the required 12" widens the list above.
        // So does a note such as "Additional art history courses will be considered".
        if (
          above != null &&
            (TOWARD.containsMatchIn(row.text) ||
              rule == null && !row.first.bold && GroupRule.widens(row.text))
        )
          wider += above.group.group
        if (index == 0 && intro.isNotEmpty()) start(intro, rule(asks), null, row.first)
        start(row.text, rule, row.credits, row.first)
        continue
      }
      val indent = row.first.indent
      val current = open
      val group =
        when {
          current == null && asks.isEmpty() && asksOfNext(section) ->
            Open(groups.last(), indent).also { open = it }
          current == null ->
            start(
              intro,
              if (asks.isEmpty()) GroupRule.read(section) else rule(asks),
              null,
              row.first,
            )
          course.joined != null && current.items > 0 -> current
          // "Choose 5 courses of the areas listed above" isn't about the courses after it.
          current.items == 0 &&
            indent <= current.indent &&
            row.credits != null &&
            LISTED_ABOVE.containsMatchIn(current.group.label) -> start("", null, null, row.first)
          ends(current, row, rows.drop(index + 1)) -> start("", null, null, row.first)
          else -> current
        }
      if (course.joined == null || group.items == 0) {
        group.items++
        group.alternatives = 1
        group.itemIndent = group.itemIndent ?: indent
        group.credited = group.credited || row.credits != null
      }
      when {
        course.joined == "or" &&
          group.items > 0 &&
          items.lastOrNull()?.group == group.group.group -> group.alternatives++
        course.joined == "&" && items.lastOrNull()?.group == group.group.group -> {
          val above = items.removeAt(items.size - 1)
          items +=
            above.copy(
              courses = above.courses + course.courses,
              title = clean("${above.title} ${course.title}"),
              credits = above.credits ?: row.credits,
            )
          continue
        }
      }
      items +=
        RequirementItem(
          program,
          group.group.group,
          group.items,
          group.alternatives,
          course.courses,
          course.title,
          row.credits,
          row.first.page,
          row.first.column,
        )
    }
    allIfTheyAddUp(firstGroup, total)
    // Instructions above a table with several lists ask for a number of them all, not of the first.
    val lists = items.filter { it.group > firstGroup }.map { it.group }.distinct()
    if (asks.isNotEmpty() && lists.size > 1 && lists.first() == firstGroup + 1)
      groups[firstGroup] =
        groups[firstGroup].let { if (it.label == plain(intro)) it.copy(rule = null) else it }
    if (over != null && groups.size == firstGroup + 1 && groups[firstGroup].label.isEmpty())
      groups[firstGroup] = groups[firstGroup].let { it.copy(rule = it.rule ?: over) }
    // A label over other labels asks for a number of the lists under them, which its words tell.
    val listed = items.map { it.group }.toSet()
    for (i in firstGroup until groups.size) if (
      groups[i].group !in listed || groups[i].group in wider || !possible(groups[i])
    )
      groups[i] = groups[i].copy(rule = null)
    // The total is told unless it's what the one list already says it takes.
    val summed = groups.drop(firstGroup).filter { it.credits != null || it.group in listed }
    if (total != null && totalLine != null && summed.singleOrNull()?.let(::takes) != total)
      add(section, TOTAL, null, total, totalLine.page, totalLine.column)
  }

  /**
   * Whether [group]'s items are enough for its rule. When they aren't, it covers more than them.
   */
  private fun possible(group: RequirementGroup): Boolean {
    val own = items.filter { it.group == group.group }.groupBy { it.item }.values
    // "Core Course (Required)" over several courses doesn't say whether it's one or all of them.
    if (GroupRule.requiredOne(group.label.ifEmpty { group.section }) && own.size > 1) return false
    return when (val rule = group.rule) {
      is GroupRule.Courses -> rule.count <= own.size
      is GroupRule.Credits -> {
        val most = own.map { item -> item.mapNotNull { it.credits?.max }.maxOrNull() }
        most.any { it == null } || rule.count <= most.sumOf { it!! }
      }
      else -> true
    }
  }

  /** Whether the last label of the table above is about the next list under [section]. */
  fun asksOfNext(section: String): Boolean {
    val last = groups.lastOrNull() ?: return false
    return last.section.endsWith(section) &&
      items.lastOrNull()?.group != last.group &&
      LIST_BELOW.containsMatchIn(last.label)
  }

  /**
   * Whether a course's [row] is no longer one of [open]'s: it's set further left than they are, or
   * it has credits of its own after courses that share the ones printed beside their label, as a
   * required course after "Select one of the following: 3" does. When the rows [below] it go back
   * to where the group's courses are, with no label between, the row is one of them set wrong.
   */
  private fun ends(open: Open, row: Row, below: List<Row>): Boolean {
    val first =
      open.itemIndent
        // "Any Political Science course numbered 100-199" with credits is a requirement by itself.
        ?: return open.group.credits != null &&
          row.credits != null &&
          row.first.indent <= open.indent &&
          ANY_NUMBERED.containsMatchIn(open.group.label)
    val left = row.first.indent < first - INDENT_SLACK
    // One course printed further left in a list with no label is still one of it.
    if (left && open.group.label.isEmpty() && open.items > 1 && below.isEmpty()) return false
    if (!left) return open.group.credits != null && !open.credited && row.credits != null
    val next = below.firstOrNull { CourseRow.parse(it.code, it.title)?.joined == null }
    return next == null ||
      CourseRow.parse(next.code, next.title) == null ||
      next.first.indent < first - INDENT_SLACK
  }

  /**
   * Marks each group of one table that states no rule required when what all its groups take adds
   * up to the table's [total]: every credit of such a group is needed to reach it. A label that
   * asks for fewer of its courses than that loses its rule: the two disagree.
   */
  private fun allIfTheyAddUp(from: Int, total: Credits?) {
    if (total == null) return
    val own = groups.subList(from, groups.size)
    fun reached(takes: List<Credits?>) =
      takes.all { it != null } &&
        takes.sumOf { it!!.min } == total.min &&
        takes.sumOf { it!!.max } == total.max
    val disagree = mutableSetOf<Int>()
    // "Select one of the following:" over courses that must all be taken to reach the total.
    if (own.all { it.credits == null } && reached(own.map { takes(it.copy(rule = null)) }))
      for (i in own.indices) {
        val rule = own[i].rule
        val listed = items.filter { it.group == own[i].group }.distinctBy { it.item }.size
        if (rule is GroupRule.Courses && rule.count < listed) {
          own[i] = own[i].copy(rule = null)
          disagree += i
        }
      }
    if (!reached(own.map { takes(it) })) return
    for (i in own.indices) {
      if (own[i].credits != null || items.none { it.group == own[i].group }) continue
      if (own[i].rule == null && i !in disagree && !PICKS.containsMatchIn(own[i].label))
        own[i] = own[i].copy(rule = GroupRule.All)
    }
  }

  /** The credits [group] takes of its table's total, or null when its rows don't say. */
  private fun takes(group: RequirementGroup): Credits? {
    if (group.credits != null) return group.credits
    val rule = group.rule
    if (rule is GroupRule.Credits) return Credits(rule.count.toDouble(), rule.count.toDouble())
    val listed = items.filter { it.group == group.group && it.alternative == 1 }.map { it.credits }
    if (listed.any { it == null }) return null
    val all = Credits(listed.sumOf { it!!.min }, listed.sumOf { it!!.max })
    if (rule !is GroupRule.Courses || rule.count >= listed.size) return all
    val each = listed.distinct().singleOrNull() ?: return null
    return Credits(each.min * rule.count, each.max * rule.count)
  }

  /**
   * The one rule [asks] state, or null when none or several do. One that picks between sequences or
   * other lists, each under a heading of its own, says nothing of the courses in one of them.
   */
  private fun rule(asks: List<String>) =
    asks
      .filter { GroupRule.asks(it) || GroupRule.widens(it) }
      .map { it to GroupRule.read(it) }
      .singleOrNull()
      ?.takeUnless { (ask, _) -> OF_LISTS.containsMatchIn(ask) }
      ?.second

  private fun add(
    section: String,
    label: String,
    rule: GroupRule?,
    credits: Credits?,
    page: Int,
    column: Int,
    ranged: Boolean = true,
  ): RequirementGroup {
    val group =
      RequirementGroup(program, groups.size + 1, section, plain(label), rule, credits, page, column)
    groups += group
    if (!ranged || EXCEPTION.containsMatchIn(label)) return group
    for (m in RANGE.findAll(label)) {
      ranges +=
        RequirementRange(
          program,
          group.group,
          m.groupValues[1],
          m.groupValues[2].toInt(),
          m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt(),
        )
    }
    return group
  }

  /** [rows] with a bare "or" between two courses read as part of the second one's row. */
  private fun alternatives(rows: List<Row>): List<Row> {
    fun bare(row: Row?) = row != null && row.text.trim().lowercase() == "or"
    return rows.mapIndexedNotNull { i, row ->
      val course = CourseRow.parse(row.code, row.title)
      when {
        bare(row) -> null
        bare(rows.getOrNull(i - 1)) && course != null && course.joined == null ->
          Row(row.lines, or = true)
        else -> row
      }
    }
  }

  private fun rows(lines: List<TableLine>): List<Row> {
    val rows = mutableListOf<MutableList<TableLine>>()
    var starred = false
    for (line in lines) {
      // A footnote's star, set a little higher than the row it marks.
      if (line.code.isEmpty() && line.title == "*") {
        starred = true
        continue
      }
      val above = rows.lastOrNull()?.let { join(it.map { l -> l.code }) }
      // A code cut off at a slash goes on in the next line however far down it is, as across a
      // page. A course under a whole course is a row of its own however close it's set.
      val cut = above?.endsWith("/") == true
      val whole =
        above != null &&
          (starred || CourseRow.parse(above, "") != null) &&
          CourseRow.parse(line.code, line.title)?.joined.let { it == null || it == "or" } &&
          CourseRow.parse(line.code, line.title) != null
      // "At least 6 credits of upper-level coursework are required" set under the name of a list,
      // "And Option A Upper-Level Biology", and further in.
      val under = rows.lastOrNull()?.first()
      val explains =
        under != null && under.bold && !line.bold && line.indent >= under.indent + EXPLAINS
      if (above == null || !cut && (line.start || whole || explains)) rows += mutableListOf(line)
      else rows.last() += line
      starred = false
    }
    return rows.map { Row(it) }
  }

  companion object {
    /** The label of what a table's lists add up to. */
    private const val TOTAL = "Total Credits"

    /** A total in a section's words: "Total Credits: 13". */
    private val STATED_TOTAL = Regex("$TOTAL: (\\d+(?:-\\d+)?)")

    /** A label at least this long is a sentence. */
    private const val LONG_LABEL = 40

    private val OF_LISTS =
      Regex(
        "\\b(?:one|two|three|four|five) of (?:the following|these|those)\\s+(?:\\w+\\s+){0,2}" +
          "(?:sequences|options|tracks|areas|categories|groups|lists|sets|paths|themes)\\b",
        RegexOption.IGNORE_CASE,
      )

    private val TOWARD =
      Regex("\\b(?:can|may) (?:go|count|be applied) toward", RegexOption.IGNORE_CASE)

    /** Words about the lists above a label: "Choose 5 courses in the areas listed above". */
    private val LISTED_ABOVE = Regex("\\blisted above\\b", RegexOption.IGNORE_CASE)

    /** Words that send a student to the next table: "Select from the course list below." */
    private val LIST_BELOW = Regex("\\bfrom the (?:course )?list below\\b", RegexOption.IGNORE_CASE)

    private val ANY_NUMBERED = Regex("\\bany\\b.*\\bcourses? numbered\\b", RegexOption.IGNORE_CASE)

    /** The start of a note that limits what counts. */
    private val CAP = Regex("^(?:only|no more than|up to)\\b", RegexOption.IGNORE_CASE)

    /** Words that have a student pick from a list. */
    private val PICKS =
      Regex(
        "\\b(?:choose|select|either|at least|(?:one|two|three|four|five|six) (?:of|from|courses?))\\b",
        RegexOption.IGNORE_CASE,
      )

    /** A row for what a student has shown without a course, such as an exam's score. */
    private val PROOF = Regex("\\b(?:placement|score|exam)\\b", RegexOption.IGNORE_CASE)

    /** A row for credits in any of a subject's courses, by their numbers. */
    private val NUMBERED = Regex("^\\d+ .*\\bcredits numbered \\d{3}\\b")

    /** Where a footnote's words start across the page, after its number. */
    private val FOOTNOTE = 7..9

    /** A row that lets any course of some kind count. */
    private val ANY_COURSE =
      Regex("^(?:any|all|other|additional|courses numbered)\\b", RegexOption.IGNORE_CASE)

    /** A link's address, which the Guide's PDF prints after its words. */
    private val ADDRESS = Regex(""" ?\((?:https?://|mailto:)[^)]*\)""")

    /** A footnote's mark before a grade: "2 2.000 GPA on 15 upper-level major credits". */
    private val GRADE_MARK = Regex("(?<=• )\\d (?=\\d\\.\\d{3} GPA)")

    /** A paragraph whose first sentence the Guide prints again at its end. */
    private val TWICE = Regex("^(.{40,}?[.:])(.*)\\1$")

    private fun plain(label: String) =
      label.replace(ADDRESS, "").replace(GRADE_MARK, "").trim().replace(TWICE, "$1$2").trim()

    /** Courses this many points apart across the page are at the same indent. */
    private const val INDENT_SLACK = 4

    /** Words about a bold label start this many points further in, at least. */
    private const val EXPLAINS = 15

    /** Words that leave out some of a range's courses, which its numbers alone would let count. */
    private val EXCEPTION =
      Regex(
        "\\b(?:except|exclud\\w+|not including|other than|cannot|may not|do not|not (?:already|otherwise)|" +
          "being used|replaced)\\b",
        RegexOption.IGNORE_CASE,
      )

    private val RANGE =
      Regex(
        """(${CourseRow.SUBJECT}) courses? numbered (\d{3})(?:\s*[-–]\s*(\d{3})| (?:or|and) (?:above|higher))"""
      )

    private fun clean(text: String) = text.replace(Regex("\\s+"), " ").trim()

    /** A code cell's lines joined, one cut at a slash or hyphen going on in the next. */
    private fun join(lines: List<String>) =
      clean(lines.joinToString(" ")).replace(Regex(" ?/ ?"), "/").replace("- ", "-")
  }
}
