package com.madgrades.extractor.programs

import java.text.Normalizer

/**
 * A program the table of contents lists: a major, certificate or minor, or a named option of one.
 * [number] orders the edition's programs from 1. An option's [degree] is its parent's, the nearest
 * major before it named [parent], unless it prints its own. A name of the option's shape with a
 * degree of its own and no such program before it is a major. [school] is the school or college the
 * contents list it under, such as "College of Letters & Science", or empty before any. [line] is
 * where its heading starts in the PDF's lines, or 0 when no heading matches its name.
 */
data class Program(
  val number: Int,
  val name: String,
  val kind: String,
  val degree: String,
  val qualifier: String,
  val parent: String,
  val option: String,
  val school: String,
  val page: Int,
  val line: Int,
)

/**
 * A group of a program's requirements: a label row of a requirements table, such as "Complete one
 * of the following:", with the credits printed beside it, and the courses listed under it. Courses
 * listed before any label belong to a group with an empty label. [section] is the heading above the
 * table. [rule] is how much of the group the label asks for, or null when it doesn't say.
 */
data class RequirementGroup(
  val program: Int,
  val group: Int,
  val section: String,
  val label: String,
  val rule: GroupRule?,
  val credits: Credits?,
  val page: Int,
  val column: Int,
)

/**
 * A course row of a group: [courses] taken together (joined by "&" in the table), each code as
 * printed with its cross-listings. Rows starting "or" are alternatives of the row above: the same
 * [item], the next [alternative].
 */
data class RequirementItem(
  val program: Int,
  val group: Int,
  val item: Int,
  val alternative: Int,
  val courses: List<String>,
  val title: String,
  val credits: Credits?,
  val page: Int,
  val column: Int,
)

/** Courses a group's label names by number, such as "COM ARTS courses numbered 200-699". */
data class RequirementRange(
  val program: Int,
  val group: Int,
  val subject: String,
  val from: Int,
  val to: Int?,
)

/** A credits cell: "3", "3-4" or "41-50". */
data class Credits(val min: Double, val max: Double) {
  override fun toString() = if (min == max) fmt(min) else "${fmt(min)}-${fmt(max)}"

  private fun fmt(value: Double) =
    if (value == Math.floor(value)) value.toInt().toString() else value.toString()

  companion object {
    private val CELL = Regex("""^(\d+(?:\.\d+)?)(?:\s*[-–]\s*(\d+(?:\.\d+)?))?$""")

    fun parse(text: String): Credits? =
      CELL.matchEntire(text.trim())?.let {
        val min = it.groupValues[1].toDouble()
        Credits(min, it.groupValues[2].takeIf { max -> max.isNotEmpty() }?.toDouble() ?: min)
      }
  }
}

/** An undergraduate Guide edition's programs and their requirement tables. */
data class Programs(
  val programs: List<Program>,
  val groups: List<RequirementGroup>,
  val items: List<RequirementItem>,
  val ranges: List<RequirementRange>,
)

/** Reads programs and their requirements from an edition's raw layer alone. */
object ProgramParser {
  /** A label at least this long that doesn't end its sentence runs on onto the next line. */
  private const val LONG_LABEL = 40

  private val ENTRY = Regex("""^(.*?)\s*\.{2,}\s*(\d+)$""")
  private val DEGREE =
    Regex("""^(.+), ((?:Summer )?Certificate|Minor|(?:[A-Z]\.?){2,4})(?: (.+))?$""")
  private val SUBJECT = """[A-Z][A-Z&\-]*(?: [A-Z&\-]+)*"""
  /**
   * A course code cell, its number ending where its digits do: a row printed with no space before
   * the title, like "or COMP SCI 538Introduction to...", is still a course.
   */
  private val COURSE =
    Regex("""^(?:(&|or|OR) )?((?:$SUBJECT ?/ ?)*$SUBJECT \d{1,3})(?!\d) ?(.*)$""")

  /**
   * Text after a code's number that shows the number goes on: "3.500 GPA" or "ART HIST 100-699"
   * printed across the code and title cells is a sentence or a range, not a course.
   */
  private val NUMBER_GOES_ON = Regex("""^(?:[.\-–]\d|[.,;:)])""")

  /**
   * A title whose first letter is followed by a digit, such as "I0ntroduction to Speech
   * Composition" after "COM ARTS 10": a number's last digit set so tight against the title that it
   * reads after the title's first letter.
   */
  private val SPLIT_DIGIT = Regex("""^([A-Z])(\d) ?([a-z].*)$""")

  /** A code cell cut off before its number, like "SOC/" or "& INTER-AG/NUTR". */
  private val CODE_START = Regex("""^(?:(?:&|or|OR) )?[A-Z][A-Z&/\- ]*$""")
  private val RANGE =
    Regex(
      """($SUBJECT) courses? numbered (\d{3})(?:\s*[-–]\s*(\d{3})| (?:or|and) (?:above|higher))"""
    )

  /**
   * A contents entry naming a school or college whose programs follow it. Schools inside one, such
   * as L&S's School of Journalism and Mass Communication, and honors programs are not among them.
   */
  private val SCHOOL =
    Regex(
      """College of (?!.*\bHonors\b).+|""" +
        """School of (?:Business|Education|Human Ecology|Nursing|Pharmacy|Medicine and Public Health|""" +
        """Veterinary Medicine)|""" +
        """Gaylord Nelson Institute for Environmental Studies"""
    )

  /**
   * Headings of tables printed with a program that aren't what its own major asks for: advice such
   * as "Preparation for PhD programs in Economics" or "Recommended Electives", honors in the major,
   * which is optional, and the CALS-wide requirements every CALS program repeats.
   */
  private val NOT_THE_MAJOR =
    Regex(
      """^(?:\d+ )?(?:PREPARATION FOR|PREPARATORY|RECOMMENDED|ADVISING|CALS |COLLEGE REQUIREMENTS)|""" +
        """\bHONORS\b""",
      RegexOption.IGNORE_CASE,
    )

  private val REQUIRED = Regex("""\brequired\b""", RegexOption.IGNORE_CASE)

  /** A label naming one of several paths, or a cap on a group's credits. */
  private val PATH_OR_CAP =
    Regex(
      """\b(?:options?|sets?|tracks?|plans?|paths?|up to|maximum|optional(?:ly)?|may)\b""",
      RegexOption.IGNORE_CASE,
    )

  /** Words in a label that make a group's one course row a choice among others, not required. */
  private val ONE_OF_OTHERS =
    Regex(
      """\b(?:options?|sets?|tracks?|plans?|paths?|areas?|or|choose|select|any|from|additional|""" +
        """electives?|up to|maximum|optional(?:ly)?|may|recommended|preferred|suggested|not)\b|^\d""",
      RegexOption.IGNORE_CASE,
    )

  fun parse(raw: RawPrograms): Programs {
    val programs = programs(raw)
    val groups = mutableListOf<RequirementGroup>()
    val items = mutableListOf<RequirementItem>()
    val ranges = mutableListOf<RequirementRange>()
    val located = programs.filter { it.line > 0 }
    val bounds = entryLines(raw).sorted()
    val blocks = headingBlocks(raw)
    val tables = raw.tables.groupBy { it.table }.values
    for (program in located) {
      val end = bounds.firstOrNull { it > program.line } ?: Int.MAX_VALUE
      var group = 0
      for (lines in tables) {
        val start = lines.first().line
        if (start < program.line || start >= end) continue
        val section = blocks.lastOrNull { it.line < start }?.text.orEmpty()
        if (NOT_THE_MAJOR.containsMatchIn(section)) continue
        group = readTable(program.number, group, section, lines, groups, items, ranges)
      }
    }
    return Programs(programs, groups, items, ranges)
  }

  /** The table of contents' entries: name and page, wrapped lines joined. */
  private fun entries(raw: RawPrograms): List<Pair<String, Int>> {
    val entries = mutableListOf<Pair<String, Int>>()
    val text = StringBuilder()
    for (line in raw.toc) {
      if (text.isNotEmpty()) text.append(' ')
      text.append(line.text)
      val match = ENTRY.matchEntire(text.toString()) ?: continue
      entries += clean(match.groupValues[1]) to match.groupValues[2].toInt()
      text.setLength(0)
    }
    return entries
  }

  private fun clean(text: String) = text.replace(Regex("\\s+"), " ").trim()

  private fun programs(raw: RawPrograms): List<Program> {
    val blocks = headingBlocks(raw)
    val programs = mutableListOf<Program>()
    var after = 0
    var school = ""
    for ((name, page) in entries(raw)) {
      if (SCHOOL.matches(name)) school = name
      val line = locate(blocks, name, page, after)
      if (line > 0) after = line
      // Older editions print "B.S." and set "fi" as a ligature.
      val degree = DEGREE.matchEntire(Normalizer.normalize(name, Normalizer.Form.NFKC))
      val base = degree?.groupValues?.get(1) ?: name
      val colon = base.contains(": ")
      if (degree == null && !colon) continue
      val number = programs.size + 1
      if (colon) {
        // The parent is the longest part before a colon naming a major listed before it:
        // "Music: Performance: Piano, BM" is an option of "Music, BM" when there is no "Music:
        // Performance" major.
        val prefixes =
          base.indices.filter { base.startsWith(": ", it) }.reversed().map { base.take(it) }
        val parent = prefixes.firstNotNullOfOrNull { prefix ->
          programs.lastOrNull {
            it.kind == "major" && it.name.substringBeforeLast(", ").equals(prefix, true)
          }
        }
        val parentName = parent?.name?.substringBeforeLast(", ") ?: prefixes.first()
        programs +=
          Program(
            number,
            name,
            // "Business: Accounting, BBA" has a degree of its own and no major named for its
            // parent: a major named with a colon.
            if (degree != null && parent == null) "major" else "option",
            degree?.groupValues?.get(2)?.replace(".", "") ?: parent?.degree.orEmpty(),
            degree?.groupValues?.get(3) ?: parent?.qualifier.orEmpty(),
            parentName,
            base.substring(parentName.length + 2),
            school,
            page,
            line,
          )
      } else {
        val kindOf = degree!!.groupValues[2].replace(".", "")
        val kind =
          when {
            kindOf.endsWith("Certificate") -> "certificate"
            kindOf == "Minor" -> "minor"
            else -> "major"
          }
        programs +=
          Program(number, name, kind, kindOf, degree.groupValues[3], "", "", school, page, line)
      }
    }
    return programs
  }

  /** Every entry's heading line, programs or not, which bound the programs' text. */
  private fun entryLines(raw: RawPrograms): List<Int> {
    val blocks = headingBlocks(raw)
    var after = 0
    return entries(raw).mapNotNull { (name, page) ->
      locate(blocks, name, page, after).takeIf { it > 0 }?.also { after = it }
    }
  }

  /** A run of consecutive heading lines, joined. */
  private data class Block(val line: Int, val page: Int, val text: String)

  private fun headingBlocks(raw: RawPrograms): List<Block> {
    val blocks = mutableListOf<Block>()
    var last = -1
    var lastText = ""
    for (heading in raw.headings) {
      if (heading.line == last + 1 && blocks.isNotEmpty()) {
        val block = blocks.removeAt(blocks.size - 1)
        // The Guide prints a section's tab and then its heading on consecutive lines, the same
        // words or one starting the other: "REQUIREMENTS" over "REQUIREMENTS FOR THE
        // CERTIFICATE", or "RESOURCES AND SCHOLARSHIPS" over a heading wrapped as "RESOURCES AND".
        val text =
          if (startsWithWords(heading.text, lastText))
            block.text.removeSuffix(lastText) + heading.text
          else "${block.text} ${heading.text}"
        blocks += block.copy(text = text)
      } else {
        blocks += Block(heading.line, heading.page, heading.text)
      }
      last = heading.line
      lastText = heading.text
    }
    return blocks
  }

  /** [code] and [title] with a last digit [SPLIT_DIGIT] finds in the title moved to the code. */
  private fun splitNumber(code: String, title: String): Pair<String, String> {
    val split = SPLIT_DIGIT.matchEntire(title)
    if (split == null || code.substringAfterLast(' ').length >= 3) return code to title
    val (letter, digit, rest) = split.destructured
    return "$code$digit" to "$letter$rest"
  }

  /** Whether [a] or [b] is the other's first words, or both are the same. */
  private fun startsWithWords(a: String, b: String) =
    a == b || a.startsWith("$b ") || b.startsWith("$a ")

  private fun key(text: String) = text.uppercase().filter { it.isLetterOrDigit() }

  /**
   * The line of the first heading after line [after], on the entry's page or the two after it, that
   * spells [name] (or starts with it, as a heading can run on into the next), or 0.
   */
  private fun locate(blocks: List<Block>, name: String, page: Int, after: Int): Int {
    val wanted = key(name)
    val near = blocks.filter { it.line > after && it.page in page..page + 2 }
    return (near.firstOrNull { key(it.text) == wanted }
        ?: near.firstOrNull { key(it.text).startsWith(wanted) })
      ?.line ?: 0
  }

  /**
   * The rule a group's credits cell states when its label states none: "Electives" with 11 in the
   * Credits column over 22 courses asks for 11 credits from them. With so few courses that they
   * could all be needed ("Required Courses", 6 credits over 2 courses) it states none, nor under a
   * label naming one of several paths ("Option B:", "Set A:") or a cap ("Up to 3 credits").
   */
  private fun creditsColumnRule(credits: Credits?, lines: Int, label: String): GroupRule? {
    val min = credits?.min ?: return null
    val whole = min.toInt().takeIf { it >= 1 && it.toDouble() == min } ?: return null
    return GroupRule.Credits(whole).takeIf {
      lines * 2 > whole && !PATH_OR_CAP.containsMatchIn(label)
    }
  }

  private class Row(
    val group: RequirementGroup?,
    var courses: MutableList<String>,
    var title: StringBuilder,
    var credits: Credits?,
    val item: Int,
    val alternative: Int,
    val page: Int,
    val column: Int,
  )

  /**
   * Reads one table's lines into groups and items, numbering groups on from [startGroup]. Returns
   * the last group number used.
   */
  private fun readTable(
    program: Int,
    startGroup: Int,
    section: String,
    lines: List<TableLine>,
    groups: MutableList<RequirementGroup>,
    items: MutableList<RequirementItem>,
    ranges: MutableList<RequirementRange>,
  ): Int {
    var groupNumber = startGroup
    var group: RequirementGroup? = null
    var label: StringBuilder? = null
    var labelOpen = false
    var item = 0
    var row: Row? = null
    var pendingCode: String? = null
    var pendingTitle = ""
    var pendingCredits = ""

    fun flushRow() {
      val r = row ?: return
      val g = r.group ?: return
      items +=
        RequirementItem(
          program,
          g.group,
          r.item,
          r.alternative,
          r.courses,
          clean(r.title.toString()),
          r.credits,
          r.page,
          r.column,
        )
      row = null
    }

    fun flushGroup() {
      val g = group ?: return
      val text = clean(label?.toString().orEmpty())
      // The group's rows are the last ones written: rows are flushed before their group.
      val lines =
        items.takeLastWhile { it.program == program && it.group == g.group }.map { it.item }.toSet()
      val rule =
        GroupRule.read(text, g.section)
          // One course row under "Required Course:" or "Core Course (Required)" is that course, or
          // one of its alternatives. A heading alone, such as "Piano" or "Sweden", can be one of
          // several tracks, so only one that says "required" counts.
          ?: GroupRule.All.takeIf {
            lines.size == 1 &&
              REQUIRED.containsMatchIn(text) &&
              !ONE_OF_OTHERS.containsMatchIn(text)
          }
          ?: creditsColumnRule(g.credits, lines.size, text)
      val done = g.copy(label = text, rule = rule)
      groups += done
      for (m in RANGE.findAll(text)) {
        ranges +=
          RequirementRange(
            program,
            done.group,
            m.groupValues[1],
            m.groupValues[2].toInt(),
            m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt(),
          )
      }
    }

    fun newGroup(text: String, credits: Credits?, line: TableLine) {
      flushRow()
      flushGroup()
      groupNumber++
      item = 0
      group =
        RequirementGroup(program, groupNumber, section, "", null, credits, line.page, line.column)
      label = StringBuilder(text)
    }

    for (line in lines) {
      var code = line.code
      var title = line.title
      var credits = line.credits
      if (pendingCode != null) {
        code = if (pendingCode.endsWith("-")) "$pendingCode$code" else "$pendingCode $code"
        code = code.replace(Regex(" ?/ ?"), "/")
        title = clean("$pendingTitle $title")
        credits = credits.ifEmpty { pendingCredits }
        pendingCode = null
      }
      if (code.startsWith("Total Credits")) break
      // Footnote marks on their own line.
      if (code.all { it.isDigit() } && title.isEmpty() && credits.isEmpty()) {
        if (code.isEmpty()) continue
        continue
      }
      if (code.isEmpty()) {
        val r = row
        if (title.isNotEmpty()) {
          if (r != null) r.title.append(' ').append(title)
          else if (labelOpen) label?.append(' ')?.append(title)
        }
        if (credits.isNotEmpty() && r != null && r.credits == null)
          r.credits = Credits.parse(credits)
        continue
      }
      val course =
        COURSE.matchEntire(code)?.takeUnless {
          NUMBER_GOES_ON.containsMatchIn(it.groupValues[3].ifEmpty { title })
        }
      if (
        course == null &&
          CODE_START.matches(code) &&
          !code.removePrefix("or ").removePrefix("& ").contains(Regex("[a-z]"))
      ) {
        // The code wraps onto the next line.
        pendingCode = code
        pendingTitle = title
        pendingCredits = credits
        continue
      }
      if (course == null) {
        val text = clean("$code $title")
        val parsed = Credits.parse(credits)
        // A label wraps: its next line starts mid-sentence, or it is a long sentence not yet
        // ended. Short labels such as "Core" stand alone.
        val previous = label?.toString().orEmpty()
        val continues =
          labelOpen &&
            row == null &&
            parsed == null &&
            !previous.endsWith(":") &&
            (text.first().isLowerCase() ||
              text.first().isDigit() ||
              (previous.length > LONG_LABEL && !previous.endsWith(".") && group?.credits == null))
        // A note under a label that states a rule, before any course, such as "Only one linear
        // algebra course may count towards the major", belongs to that label.
        val note =
          row == null &&
            item == 0 &&
            parsed == null &&
            text.length > LONG_LABEL &&
            GroupRule.read(previous, section) != null &&
            previous.isNotEmpty() &&
            GroupRule.read(text) == null
        if (continues || note) {
          label?.append(' ')?.append(text)
        } else {
          newGroup(text, parsed, line)
        }
        labelOpen = true
        continue
      }
      labelOpen = false
      if (group == null) {
        groupNumber++
        group =
          RequirementGroup(program, groupNumber, section, "", null, null, line.page, line.column)
        label = StringBuilder()
      }
      val prefix = course.groupValues[1].lowercase()
      val (courseCode, titleText) =
        splitNumber(
          course.groupValues[2].replace(Regex(" ?/ ?"), "/"),
          clean("${course.groupValues[3]} $title"),
        )
      val r = row
      when {
        prefix == "&" && r != null -> {
          r.courses.add(courseCode)
          r.title.append(' ').append(titleText)
          if (r.credits == null) r.credits = Credits.parse(credits)
        }
        prefix == "or" && r != null -> {
          flushRow()
          row =
            Row(
              group,
              mutableListOf(courseCode),
              StringBuilder(titleText),
              Credits.parse(credits),
              r.item,
              r.alternative + 1,
              line.page,
              line.column,
            )
        }
        else -> {
          flushRow()
          item++
          row =
            Row(
              group,
              mutableListOf(courseCode),
              StringBuilder(titleText),
              Credits.parse(credits),
              item,
              1,
              line.page,
              line.column,
            )
        }
      }
    }
    flushRow()
    flushGroup()
    return groupNumber
  }
}
