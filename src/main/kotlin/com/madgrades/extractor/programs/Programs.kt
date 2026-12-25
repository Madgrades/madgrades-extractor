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

/** A credits cell: "3", "3-4" or "9-11 credits". */
data class Credits(val min: Double, val max: Double) {
  override fun toString() = if (min == max) fmt(min) else "${fmt(min)}-${fmt(max)}"

  private fun fmt(value: Double) =
    if (value == Math.floor(value)) value.toInt().toString() else value.toString()

  companion object {
    private val CELL = Regex("""^(\d+(?:\.\d+)?)(?:\s*[-–]\s*(\d+(?:\.\d+)?))?(?: credits?)?$""")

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
  private val ENTRY = Regex("""^(.*?)\s*\.{2,}\s*(\d+)$""")
  private val DEGREE =
    Regex("""^(.+), ((?:Summer )?Certificate|Minor|(?:[A-Z]\.?){2,4})(?: (.+))?$""")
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
   * Headings whose tables aren't what the program itself asks for: admission, advice such as
   * "Preparation for PhD programs in Economics" or "Recommended Electives", honors in the major,
   * which is optional, courses that count toward residence, and the CALS-wide requirements every
   * CALS program repeats.
   */
  private val NOT_THE_MAJOR =
    Regex(
      """^(?:\d+ )?(?:PREPARATION FOR|PREPARATORY|RECOMMENDED|ADVISING|CALS |COLLEGE REQUIREMENTS|""" +
        """COLLEGE OF AGRICULTURAL AND LIFE SCIENCES REQUIREMENTS|HOW TO GET IN(?! REQUIREMENTS)|ADMISSION|""" +
        """EXPLORING CLASSES|DISTINCTION|EXCLUSIONS|SAMPLE |THREE-YEAR PLAN|RESIDENCE\b.*QUALITY)|\bHONORS\b(?! IN RESEARCH FOCUS AREA)""",
      RegexOption.IGNORE_CASE,
    )

  /**
   * Headings of rules about credits and grades, or of admission, rather than of courses to take.
   */
  private val NOT_COURSES =
    Regex(
      "\\b(?:RESIDENC[EY]|QUALITY OF WORK|FOOTNOTES?|GRADUATION|DEGREE AUDIT|NOTES?|REGULATIONS|" +
        "TRANSFER|PREREQUISITES)\\b|^APPLICATION$",
      RegexOption.IGNORE_CASE,
    )

  /**
   * Words of what a student can add to a program, or of the grades it takes and where credits are
   * earned.
   */
  private val NOT_ASKED =
    Regex(
      "\\bto earn honors\\b|\\bdistinction in the major\\b|\\binterested in\\b|" +
        "\\boften choose\\b|\\bmay (?:wish|elect) to\\b|\\bon the (?:UW.)?Madison campus\\b|" +
        "\\bin[- ]residence\\b|\\bgrade point\\b|\\bGPA\\b|\\bgrade of\\b|" +
        "\\bstudy abroad programs available\\b|\\bView as list",
      RegexOption.IGNORE_CASE,
    )

  /** Words of advice, which can stand beside what a program requires. */
  private val ADVISED = Regex("\\bstrongly recommend|\\bare encouraged\\b", RegexOption.IGNORE_CASE)

  /**
   * How much a long text that requires something must name to be a program's requirement. Without
   * it, as in a page on background checks or portfolios, it's how the school works.
   */
  private val AMOUNT =
    Regex(
      "\\b(?:one|two|three|four|five|six|\\d+|additional)(?: [A-Za-z-]+){0,3} " +
        "(?:credits?|courses?|units?)\\b|\\b(?:\\d-credit|an? (?:course|minor))\\b|[A-Z] \\d{3}\\b"
    )

  /** A list longer than this explains more than it asks. */
  private const val LONGEST_LIST = 900

  /**
   * A name for the courses of the table below it, such as "Independent Studies and projects
   * courses:".
   */
  private val COURSES_OF = Regex("^[A-Z][^.:]{3,60} courses:$")

  /** The longest text kept that names no [AMOUNT]. */
  private const val SHORT = 300

  /** Words that require something, or have a student pick it. */
  private val REQUIRED =
    Regex("\\b(?:must|requires?|required|select|choose|complete)\\b", RegexOption.IGNORE_CASE)

  /**
   * Headings of a university's, college's or school's requirements, of admission, or of how a
   * student designs a major of their own, not of the program's.
   */
  private val EVERYONE =
    Regex(
      "\\b(?:UNIVERSITY|GENERAL EDUCATION|COLLEGE|HOW TO GET IN|COHORT|INDIVIDUAL MAJOR|" +
        "ADVISORY COMMITTEE|DEVELOPMENT OF THE MAJOR|APPLICATION AND ADMISSION|" +
        "NC-SARA)\\b|" +
        "^(?:BUSINESS )?LIBERAL STUDIES$|: BREADTH AND DEPTH$",
      RegexOption.IGNORE_CASE,
    )

  /** Headings over the grades a program takes and where its credits are earned. */
  private val GRADES =
    Regex(
      "^(?:RESIDENC[EY] (?:AND|&) )?QUALITY OF WORK" +
        "(?: IN THE MAJOR| REQUIREMENTS AND PASS/FAIL)?$|^RESIDENCY REQUIREMENTS?$"
    )

  /** Headings over what the School of Education asks of all its programs. */
  private val LIBERAL_STUDIES = Regex("^LIBERAL STUDIES")

  /** Headings a school puts over what it asks of all its programs. */
  private val SCHOOLWIDE = Regex("\\bSCHOOL OF\\b", RegexOption.IGNORE_CASE)

  /** A heading over a program's requirements rather than over one option's or area's. */
  private val REQUIREMENTS = Regex("\\b(?:REQUIREMENTS?|CURRICULUM)\\b", RegexOption.IGNORE_CASE)

  /** A paragraph that lets any course of a kind count, such as "Any A A E course numbered 200". */
  private val ANY_COURSE = Regex("^Any\\b.*\\bcourses?\\b", RegexOption.IGNORE_CASE)

  /** A heading beside those for areas that isn't one of them. */
  private val NOT_AN_AREA =
    Regex(
      "\\b(?:electives?|capstone|additional|other|total|core|required|requirements?|methods?|" +
        "thesis|internship|seminar|practicum|research|options?)\\b",
      RegexOption.IGNORE_CASE,
    )

  /**
   * The name of a table's list of courses, on a line of its own right above it: a few words set as
   * a title, such as "Ethics, Computing & Society" or "Area 1: Ecology/Evolution/Genetics".
   * "Methodology course options" only repeats the heading above it.
   */
  private val LIST_NAME =
    Regex(
      "^(?!(?:Total|Prerequisites?|Notes?|Optional|Not|Excluded|See|Fall|Spring|Summer)\\b)(?=.{4,70}$)[A-Z][\\w&/'–-]*[,:]?" +
        "(?: (?:&|and|of|for|in|the|or|\\d|[A-Z][\\w&/'–-]*)[,:]?)*(?<![,:])$"
    )

  /** A number of courses or areas a paragraph speaks of. */
  private val COUNTED =
    Regex(
      "\\b(?:one|two|three|four|five|six|\\d)\\b.*\\b(?:courses?|areas?|groups?|categor(?:y|ies))\\b",
      RegexOption.IGNORE_CASE,
    )

  /** What the lists of a section add up to, on a line of its own: "Total Credits: 13". */
  private val TOTAL = Regex("^Total Credits: \\d")

  /** The start of a numbered list's item. */
  private val NUMBERED = Regex("^(\\d{1,2})\\. ")

  /** A heading that is one letter of a list: "C. UPPER-LEVEL COURSES". */
  private val LETTERED = Regex("^[A-Z]\\. ")

  /** A choice of courses, not of options or sequences, from what comes next. */
  private val ONE_LIST =
    Regex(
      "\\bcourses? from the following(?: options| for a minimum of \\d+ credits)?:$",
      RegexOption.IGNORE_CASE,
    )

  private val CREDITS = Regex("\\((\\d+) CREDITS?\\)", RegexOption.IGNORE_CASE)

  /**
   * Whether the section [heading], under the larger heading [above], tells the grades a program
   * takes and where its credits are earned. The School of Education prints them as the "GRADUATION
   * REQUIREMENTS" under "GPA AND OTHER GRADUATION REQUIREMENTS".
   */
  fun asksForGrades(heading: String, above: String?) =
    GRADES.matches(heading) ||
      heading == "GRADUATION REQUIREMENTS" &&
        above?.startsWith("GPA AND OTHER GRADUATION REQUIREMENTS") == true

  fun parse(raw: RawPrograms): Programs {
    val programs = programs(raw)
    val blocks = headingBlocks(raw)
    val bounds = entryLines(raw).sorted()
    val starts = raw.marks.filter { it.start }.map { it.line }.toSet()
    val tables = raw.tables.groupBy { it.table }.values
    val groups = mutableListOf<RequirementGroup>()
    val items = mutableListOf<RequirementItem>()
    val ranges = mutableListOf<RequirementRange>()
    for (program in programs.filter { it.line > 0 }) {
      val end = bounds.firstOrNull { it > program.line } ?: Int.MAX_VALUE
      val reader = RequirementReader(program.number)
      val within = program.line until end
      read(
        reader,
        blocks.filter { it.line in within },
        paragraphs(raw.prose.filter { it.line in within }, starts),
        tables.filter { it.first().line in within },
        raw.marks.filter { it.line in within },
      )
      groups += reader.groups
      items += reader.items
      ranges += reader.ranges
    }
    return Programs(programs, groups, items, ranges)
  }

  /** A paragraph of prose. */
  internal data class Paragraph(
    val line: Int,
    val page: Int,
    val column: Int,
    val name: String,
    val words: String,
    /** Whether a footnote's number is printed before it. */
    val footnote: Boolean,
    /** The number of its last line. */
    val last: Int = line,
  ) {
    /** The row's name in a table that names its rows, and then its words. */
    val text = if (name.isEmpty()) words else "$name: $words"
  }

  /** The paragraphs of [prose], where [starts] are the lines of the marks before footnotes. */
  private fun paragraphs(prose: List<ProseLine>, starts: Set<Int>): List<Paragraph> {
    val paragraphs = mutableListOf<Paragraph>()
    var last = 0
    for (line in prose) {
      // The number is a line of its own, and not one of the prose. One before a list's next item
      // marks the end of the item above.
      val marked = line.line == last + 2 && !line.text.startsWith("•")
      // One raised after a line's last word is set above it: "taken in", "3", "residence".
      val goesOn =
        marked && line.line - 1 !in starts && line.text.firstOrNull()?.isLowerCase() == true
      last = line.line
      // A named row's text can be a list, each item of which starts a paragraph.
      val listed =
        line.name.isEmpty() &&
          line.text.startsWith("•") &&
          paragraphs.lastOrNull()?.name.orEmpty().isNotEmpty()
      if (line.start && !listed && !goesOn || paragraphs.isEmpty())
        paragraphs += Paragraph(line.line, line.page, line.column, line.name, line.text, marked)
      else
        paragraphs +=
          paragraphs.removeAt(paragraphs.size - 1).let {
            it.copy(
              name = "${it.name} ${line.name}".trim(),
              words = "${it.words} ${line.text}".trim(),
              last = line.line,
            )
          }
    }
    return paragraphs
  }

  /**
   * Reads one program's [tables] with what its text asks of each: the instructions printed right
   * above a table, under the same heading, and those of the headings around it, such as "Complete
   * courses from two of these areas:" above a heading for each area. A heading with no table whose
   * paragraphs ask for courses, such as "ELECTIVES", is read in its place among them.
   */
  private fun read(
    reader: RequirementReader,
    blocks: List<Block>,
    said: List<Paragraph>,
    tables: List<List<TableLine>>,
    marks: List<MarkLine>,
  ) {
    val ends = tables.map { it.last().line }
    val told = HashSet<Int>()
    val paths = tables.associateWith { lines ->
      around(blocks.filter { it.line < lines.first().line })
    }
    // The first heading is the program's own name, which can be "Biology Core Curriculum Honors".
    val own = tables.filter {
      paths.getValue(it).drop(1).none { block -> NOT_THE_MAJOR.containsMatchIn(block.text) }
    }
    val wordsOnly = wordsOnly(blocks, said, own).toMutableList()
    // A heading's words are about the tables under it, not what a heading with no table says.
    val paragraphs = said.filter { p ->
      blocks.lastOrNull { it.line < p.line }.let { it == null || holdsTable(it, blocks, own) }
    }
    val headings = blocks.indices.map { around(blocks.take(it + 1)) }
    // What [around]'s heading [i] asks, up to the next heading or the line [start].
    fun asks(around: List<Block>, i: Int, start: Int): List<Paragraph> {
      val block = around[i]
      // A paragraph after a table under the same heading is that table's, but for the last one.
      val from = maxOf(block.line, ends.lastOrNull { it < start } ?: 0)
      val until = around.getOrNull(i + 1)?.line ?: start
      val asks = mutableListOf<Paragraph>()
      var above: Paragraph? = null
      for (p in paragraphs.filter { it.line in from until until }) {
        // "5. The Core Seminar" goes on with the list of "4. Four courses in Modern Hebrew".
        val listed = above != null && above == asks.lastOrNull() && follows(above.text, p.text)
        if (listed || Instructions.ask(p.text, after = from > block.line)) asks += p
        above = p
      }
      // The items of a list with an item or a sentence over it that asks are told together.
      val said = paragraphs.filter { it.line in from until until }
      for ((i, p) in said.withIndex()) {
        if (!p.text.startsWith("•") || i > 0 && said[i - 1].text.startsWith("•")) continue
        val list = said.drop(i).takeWhile { it.text.startsWith("•") }
        val over = said.getOrNull(i - 1)?.takeIf { it.text.endsWith(":") }
        if (list.sumOf { it.text.length } > LONGEST_LIST) continue
        if (over in asks || list.any { it in asks })
          asks += (listOfNotNull(over) + list) - asks.toSet()
      }
      return asks.sortedBy { it.line }
    }
    // A named row, a footnote or a total is a requirement or a limit by itself.
    fun note(section: String, asks: List<Paragraph>, grades: Boolean = false) {
      val parts = mutableListOf<MutableList<Paragraph>>()
      for (p in asks) {
        if (parts.isEmpty() || p.name.isNotEmpty() || p.footnote || TOTAL.containsMatchIn(p.text))
          parts += mutableListOf(p)
        else parts.last() += p
      }
      for (part in parts) reader.note(
        section,
        part.map { it.text },
        part.first().page,
        part.first().column,
        // "ECON courses numbered 300 or above are upper level" lists no courses to take.
        ranged = !grades,
      )
    }
    // The rules printed beside what the tables ask, such as "A maximum of 16 credits can be taken
    // from courses numbered below 100", in the order of the lines they are about.
    val asked = buildSet {
      for (table in own) {
        val around = paths.getValue(table)
        val start = table.first().line
        for (i in 1 until around.size) addAll(asks(around, i, start).map { it.line })
      }
      for ((block, words) in wordsOnly) {
        val around = around(blocks.filter { it.line <= block.line })
        for (i in 1 until around.size - 1) addAll(asks(around, i, block.line).map { it.line })
        addAll(words.map { it.line })
      }
    }
    // One about rows under several headings is told under the one around them all.
    fun shared(rule: SideRule): List<Block> =
      rule.lines
        .map { row -> around(blocks.filter { it.line <= row }) }
        .reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }
    val rules =
      (SideRules.beside(said.filter { it.line !in asked }, marks) +
          SideRules.footnotes(said, asked, marks, own, blocks))
        .filter { rule ->
          val around = around(blocks.filter { it.line <= rule.line }).drop(1)
          // The notes of the honors table are about it, whatever rows before have their numbers.
          val printed = around(blocks.filter { it.line <= rule.printed }).drop(1)
          around.isNotEmpty() &&
            printed.none { NOT_THE_MAJOR.containsMatchIn(it.text) && !GRADES.matches(it.text) } &&
            around.none { block ->
              NOT_THE_MAJOR.containsMatchIn(block.text) && !GRADES.matches(block.text) ||
                EVERYONE.containsMatchIn(block.text)
            } &&
            (rule.marked ||
              around.none { LIBERAL_STUDIES.containsMatchIn(it.text) } &&
                (rule.text.length <= SHORT || AMOUNT.containsMatchIn(rule.text)) &&
                holdsTable(around.first(), blocks, own) &&
                around.none { NOT_COURSES.containsMatchIn(it.text) })
        }
        .map { rule ->
          // One about rows under several headings is told right under the one around them all, not
          // between two of them, which would repeat that heading's name.
          val shared = shared(rule).takeIf { it.size > 1 }
          val next = shared?.let { around -> blocks.firstOrNull { it.line > around.last().line } }
          if (next == null || next.line > rule.line) rule else rule.copy(line = next.line - 1)
        }
        .sortedBy { it.line }
        .toMutableList()
    // Tells what the headings around another ask, but for the program's own name, which introduces
    // the program.
    fun tellAround(around: List<Block>, start: Int) {
      for (i in 1 until around.size - 1) {
        val asks = asks(around, i, start)
        if (asks.isNotEmpty() && told.add(around[i].line))
          note(named(around.take(i + 1), headings), asks)
      }
    }
    val toldRules = HashSet<Pair<String, String>>()
    fun tellRules(line: Int) {
      while (rules.isNotEmpty() && rules.first().line < line) {
        val rule = rules.removeAt(0)
        val place = around(blocks.filter { it.line <= rule.line })
        // What a heading asks comes before the rules about it, but for a table's own.
        val next = blocks.firstOrNull { it.line > place.last().line }
        val over =
          next != null &&
            next.size < place.last().size &&
            own.none { it.first().line in place.last().line until next.line }
        tellAround(if (over) place + next else place, rule.line)
        val shared = shared(rule)
        val around = if (shared.size > 1) shared else place
        val all = if (paths.values.any { it == around }) paths.values else headings
        val apart = around.size > 2 && startsAnew(around[around.size - 2], blocks, said, own)
        val section = if (apart) under(around) else named(around, all)
        if (toldRules.add(section to rule.text))
          reader.note(section, listOf(rule.text), rule.page, rule.column, ranged = false)
      }
    }
    fun tellBefore(line: Int) {
      while (wordsOnly.isNotEmpty() && wordsOnly.first().first.line < line) {
        val (block, own) = wordsOnly.removeAt(0)
        tellRules(block.line)
        val around = around(blocks.filter { it.line <= block.line })
        tellAround(around, block.line)
        // One option's or area's part is told with its name.
        val above = around[around.size - 2].text
        val grades = asksForGrades(block.text, above)
        val section =
          if (REQUIREMENTS.containsMatchIn(above) || grades) block.text else under(around)
        // "BOTANY/ENVIR ST/F&W ECOL/ZOOLOGY 516 Conservation Biology" is a course, not words.
        if (own.all { CourseRow.parse(it.text, "") != null })
          reader.table(section, emptyList(), own.mapIndexed { i, course -> row(i + 1, course) })
        else note(section, own, grades)
      }
      tellRules(line)
    }
    for (lines in tables) {
      val start = lines.first().line
      val around = paths.getValue(lines)
      tellBefore(around.lastOrNull()?.line ?: start)
      if (lines !in own) continue
      tellAround(around, start)
      // Those printed after what the table's label asks are told after the table.
      val label = if (around.isEmpty()) null else asks(around, around.size - 1, start).firstOrNull()
      if (around.isEmpty() || !reader.asksOfNext(around.last().text))
        tellRules(label?.line ?: start)
      if (around.isNotEmpty()) {
        val block = around.last()
        val over = around.getOrNull(around.size - 2)?.takeIf { around.size > 2 }
        val asks = asks(around, around.size - 1, start)
        // "United States or European History Courses" right above a table names its list, which
        // what the paragraphs before it ask isn't only about. The header row is between them, and
        // the name can wrap once.
        val name =
          paragraphs
            .lastOrNull { it.line < start }
            ?.takeIf {
              it.line >= start - 3 &&
                it.line > maxOf(block.line, ends.lastOrNull { end -> end < start } ?: 0) &&
                !lines.first().bold &&
                (LIST_NAME.matches(it.text) || COURSES_OF.matches(it.text))
            }
        if (name != null && asks.any { it != name })
          note(named(around, paths.values), asks.filter { it != name })
        val first = reader.groups.size
        reader.table(
          block.text,
          (name?.let { listOf(it) } ?: asks).map { it.text },
          lines,
          over?.let { over(it, blocks, paragraphs, tables, block) },
        )
        val apart = around.size > 2 && startsAnew(around[around.size - 2], blocks, said, own)
        reader.rename(first, if (apart) under(around) else named(around, paths.values))
      } else reader.table("", emptyList(), lines)
      // The last row can run on below the table: "(... more than 6 credits" "may be required ...".
      said
        .firstOrNull { it.line == lines.last().line + 1 && it.text.first().isLowerCase() }
        ?.let { reader.goOn(it.text) }
    }
    tellBefore(Int.MAX_VALUE)
  }

  /**
   * Whether [heading], which only names the headings under it, comes after one that asks for
   * something of each of its own: "ISSUE AREAS" after "APPROACHES", with "1 course from each
   * area:".
   */
  private fun startsAnew(
    heading: Block,
    blocks: List<Block>,
    said: List<Paragraph>,
    tables: List<List<TableLine>>,
  ): Boolean {
    fun asks(block: Block): Boolean {
      val until = blocks.firstOrNull { it.line > block.line }?.line ?: return false
      return said.any { it.line in block.line until until && Instructions.ask(it.text, false) }
    }
    val before = blocks.lastOrNull { it.line < heading.line && it.size >= heading.size }
    if (before?.size != heading.size || !asks(before) || asks(heading)) return false
    val end =
      blocks.firstOrNull { it.line > heading.line && it.size >= heading.size }?.line
        ?: Int.MAX_VALUE
    fun lists(of: Block, until: Int) = blocks.count {
      it.line in of.line + 1 until until && holdsTable(it, blocks, tables)
    }
    return lists(before, heading.line) > 1 && lists(heading, end) > 1
  }

  /** Whether [text] is the item of a numbered list after [above]. */
  private fun follows(above: String, text: String): Boolean {
    fun number(item: String) = NUMBERED.find(item)?.groupValues?.get(1)?.toInt()
    return number(text)?.let { it - 1 == number(above) } == true
  }

  /** A paragraph that is a course, as a row of a table. */
  private fun row(number: Int, course: Paragraph) =
    TableLine(
      course.line,
      0,
      number,
      course.page,
      course.column,
      0,
      bold = false,
      start = true,
      course.text,
      "",
      "",
    )

  /**
   * Whether [block]'s section, which ends at the next heading of its size or larger, has a table.
   */
  private fun holdsTable(
    block: Block,
    blocks: List<Block>,
    tables: List<List<TableLine>>,
  ): Boolean {
    val end = blocks.firstOrNull { it.line > block.line && it.size >= block.size }?.line
    return tables.any { it.first().line > block.line && (end == null || it.first().line < end) }
  }

  /**
   * The headings with no table that are part of a section with one, or of one named for
   * requirements, and ask for courses or credits, such as "ELECTIVES", or that tell the grades the
   * program takes, each with all its paragraphs.
   */
  private fun wordsOnly(
    blocks: List<Block>,
    paragraphs: List<Paragraph>,
    tables: List<List<TableLine>>,
  ): List<Pair<Block, List<Paragraph>>> = blocks.mapIndexedNotNull { i, block ->
    // The first is the program's own name.
    val around = around(blocks.take(i + 1)).drop(1)
    val section = around.getOrNull(around.size - 2)
    val until = blocks.getOrNull(i + 1)?.line ?: Int.MAX_VALUE
    val own = paragraphs.filter { it.line in block.line until until }
    if (asksForGrades(block.text, section?.text))
      return@mapIndexedNotNull (block to own).takeIf { own.isNotEmpty() }
    if (section == null) return@mapIndexedNotNull null
    val part =
      holdsTable(section, blocks, tables) ||
        around.any { REQUIREMENTS.containsMatchIn(it.text) } &&
          around.none { SCHOOLWIDE.containsMatchIn(it.text) }
    (block to own.map { if (it.name == block.text) it.copy(name = "") else it }).takeIf {
      part &&
        !holdsTable(block, blocks, tables) &&
        around.none { NOT_THE_MAJOR.containsMatchIn(it.text) } &&
        around.none { EVERYONE.containsMatchIn(it.text) || NOT_COURSES.containsMatchIn(it.text) } &&
        own.none { NOT_ASKED.containsMatchIn(it.text) } &&
        own.any { asksWithoutTable(it.text) } &&
        (own.sumOf { it.text.length } <= SHORT || own.any { AMOUNT.containsMatchIn(it.text) })
    }
  }

  /** Whether [text], under a heading with no table, asks for courses or credits. */
  private fun asksWithoutTable(text: String): Boolean {
    val asks =
      Instructions.ask(text, after = false) ||
        ANY_COURSE.containsMatchIn(text) ||
        REQUIRED.containsMatchIn(text) ||
        CourseRow.parse(text, "") != null
    return asks && !ADVISED.containsMatchIn(text)
  }

  /**
   * The name of the last of the headings [around] a table or its words. One the program prints
   * again under another heading, such as "Language Courses" for each region, is told apart by that
   * heading. So is one under a lettered heading, "C. UPPER-LEVEL COURSES", which would otherwise
   * seem to be part of the letter before.
   */
  private fun named(around: List<Block>, all: Collection<List<Block>>): String {
    val block = around.last()
    val above = around.getOrNull(around.size - 2) ?: return block.text
    val again = all.any {
      it.lastOrNull()?.text == block.text && it.getOrNull(it.size - 2)?.text != above.text
    }
    return if ((again || LETTERED.containsMatchIn(above.text)) && around.size > 2) under(around)
    else block.text
  }

  /**
   * The last of the headings [around] after the one it's under, unless that isn't the program's.
   */
  private fun under(around: List<Block>): String {
    val (above, block) = around.takeLast(2).map { it.text }
    return if (above == block || EVERYONE.containsMatchIn(above)) block
    else "${above.removeSuffix(":")}: $block"
  }

  /**
   * The rule [above], a heading with no table of its own, gives the one table under [block], a
   * heading below it. "One course from each of the following areas:" is one from each heading's
   * table. "Select one course from the following:" is about the table when it is the only one.
   */
  private fun over(
    above: Block,
    blocks: List<Block>,
    paragraphs: List<Paragraph>,
    tables: List<List<TableLine>>,
    block: Block,
  ): GroupRule? {
    fun end(of: Block) =
      blocks.firstOrNull { it.line > of.line && it.size >= of.size }?.line ?: Int.MAX_VALUE
    fun within(of: Block) = tables.filter { it.first().line in of.line until end(of) }
    val below = blocks.filter { it.line > above.line && it.line < end(above) }
    val first = below.first().line
    if (within(block).size != 1 || within(above).any { it.first().line < first }) return null
    val said = paragraphs.filter { it.line in blocks.first().line until first }
    if (said.any { GroupRule.widens(it.text) }) return null
    val ask =
      said
        .filter { it.line > above.line }
        .singleOrNull { GroupRule.asks(it.text) || GroupRule.oneFromEach(it.text) }
        ?.text
        ?.trim() ?: return null
    if (GroupRule.oneFromEach(ask))
      return GroupRule.Courses(1).takeUnless {
        said.any { it.line > above.line && it.text != ask && COUNTED.containsMatchIn(it.text) } ||
          NOT_AN_AREA.containsMatchIn(block.text) ||
          GroupRule.qualifies(block.text)
      }
    if (below.size != 1 || !ONE_LIST.containsMatchIn(ask)) return null
    // "EUROPEAN HISTORY (3 CREDITS)" over a course of fewer credits can take two.
    val credits = CREDITS.find(above.text)?.groupValues?.get(1)?.toInt() ?: 0
    val fewest = within(block).single().mapNotNull { Credits.parse(it.credits)?.min }.minOrNull()
    return GroupRule.read(ask).takeIf { fewest == null || fewest >= credits }
  }

  /** The headings a line after [blocks] is under, largest first. */
  private fun around(blocks: List<Block>): List<Block> {
    val around = mutableListOf<Block>()
    for (block in blocks) {
      while (around.isNotEmpty() && around.last().size <= block.size) around.removeAt(
        around.size - 1
      )
      around += block
    }
    return around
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
        // "Music: Performance: Piano, BM" is an option of "Music: Performance, BM", which is a
        // major since "Music" has only a BA and a BS: an entry that prints a degree is an option
        // only of a major with that degree.
        val own = degree?.groupValues?.get(2)?.replace(".", "")
        val prefixes =
          base.indices.filter { base.startsWith(": ", it) }.reversed().map { base.take(it) }
        val parent = prefixes.firstNotNullOfOrNull { prefix ->
          programs.lastOrNull {
            it.kind == "major" &&
              (own == null || it.degree == own) &&
              it.name.substringBeforeLast(", ").equals(prefix, true)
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
            own ?: parent?.degree.orEmpty(),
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

  /** A run of consecutive heading lines of one size, joined. */
  internal data class Block(
    val line: Int,
    val page: Int,
    val size: Int,
    val text: String,
    /** The number of its last line. */
    val last: Int = line,
  )

  private fun headingBlocks(raw: RawPrograms): List<Block> {
    val blocks = mutableListOf<Block>()
    var last = -1
    var lastText = ""
    for (heading in raw.headings) {
      if (heading.line == last + 1 && blocks.lastOrNull()?.size == heading.size) {
        val block = blocks.removeAt(blocks.size - 1)
        // The Guide prints a section's tab and then its heading on consecutive lines, the same
        // words or one starting the other: "REQUIREMENTS" over "REQUIREMENTS FOR THE
        // CERTIFICATE", or "RESOURCES AND SCHOLARSHIPS" over a heading wrapped as "RESOURCES AND".
        val text =
          if (startsWithWords(heading.text, lastText))
            block.text.removeSuffix(lastText) + heading.text
          else "${block.text} ${heading.text}"
        blocks += block.copy(text = text, last = heading.line)
      } else {
        blocks += Block(heading.line, heading.page, heading.size, heading.text)
      }
      last = heading.line
      lastText = heading.text
    }
    return blocks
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
}
