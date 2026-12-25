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
        """EXPLORING CLASSES|EXCLUSIONS|SAMPLE |RESIDENCE\b.*QUALITY)|\bHONORS\b""",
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
   * Words of what a program advises or a student can add to it, of where credits are earned, or of
   * a numbered list, whose parts a label would run together.
   */
  private val NOT_ASKED =
    Regex(
      "\\bto earn honors\\b|\\bdistinction in the major\\b|\\bstrongly recommend|\\bare encouraged\\b|" +
        "\\binterested in the\\b|\\boften choose\\b|\\bon the (?:UW.)?Madison campus\\b|(?:^| )1\\. |•",
      RegexOption.IGNORE_CASE,
    )

  /**
   * Headings of a university's or college's requirements, or of admission, not of the program's.
   */
  private val EVERYONE =
    Regex(
      "\\b(?:UNIVERSITY|GENERAL EDUCATION|COLLEGE|HOW TO GET IN|COHORT)\\b",
      RegexOption.IGNORE_CASE,
    )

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

  /** A number of courses or areas a paragraph speaks of. */
  private val COUNTED =
    Regex(
      "\\b(?:one|two|three|four|five|six|\\d)\\b.*\\b(?:courses?|areas?|groups?|categor(?:y|ies))\\b",
      RegexOption.IGNORE_CASE,
    )

  /** A choice of courses, not of options or sequences, from what comes next. */
  private val ONE_LIST =
    Regex(
      "\\bcourses? from the following(?: options| for a minimum of \\d+ credits)?:$",
      RegexOption.IGNORE_CASE,
    )

  private val CREDITS = Regex("\\((\\d+) CREDITS?\\)", RegexOption.IGNORE_CASE)

  fun parse(raw: RawPrograms): Programs {
    val programs = programs(raw)
    val blocks = headingBlocks(raw)
    val bounds = entryLines(raw).sorted()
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
        paragraphs(raw.prose.filter { it.line in within }),
        tables.filter { it.first().line in within },
      )
      groups += reader.groups
      items += reader.items
      ranges += reader.ranges
    }
    return Programs(programs, groups, items, ranges)
  }

  /** A paragraph of prose. */
  private data class Paragraph(val line: Int, val page: Int, val column: Int, val text: String)

  private fun paragraphs(prose: List<ProseLine>): List<Paragraph> {
    val paragraphs = mutableListOf<Paragraph>()
    for (line in prose) {
      if (line.start || paragraphs.isEmpty())
        paragraphs += Paragraph(line.line, line.page, line.column, line.text)
      else
        paragraphs +=
          paragraphs.removeAt(paragraphs.size - 1).let { it.copy(text = "${it.text} ${line.text}") }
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
  ) {
    val ends = tables.map { it.last().line }
    val told = HashSet<Int>()
    val paths = tables.associateWith { lines ->
      around(blocks.filter { it.line < lines.first().line })
    }
    val wordsOnly = wordsOnly(blocks, said, tables).toMutableList()
    // A heading's words are about the tables under it, not what a heading with no table says.
    val paragraphs = said.filter { p ->
      blocks.lastOrNull { it.line < p.line }.let { it == null || holdsTable(it, blocks, tables) }
    }
    val headings = blocks.indices.map { around(blocks.take(it + 1)) }
    // What [around]'s heading [i] asks, up to the next heading or the line [start].
    fun asks(around: List<Block>, i: Int, start: Int): List<Paragraph> {
      val block = around[i]
      // A paragraph after a table under the same heading is that table's, but for the last one.
      val from = maxOf(block.line, ends.lastOrNull { it < start } ?: 0)
      val until = around.getOrNull(i + 1)?.line ?: start
      return paragraphs.filter {
        it.line in from until until && Instructions.ask(it.text, after = from > block.line)
      }
    }
    fun note(section: String, asks: List<Paragraph>) =
      reader.note(section, asks.map { it.text }, asks.first().page, asks.first().column)
    // Tells what the headings around another ask, but for the program's own name, which introduces
    // the program.
    fun tellAround(around: List<Block>, start: Int) {
      for (i in 1 until around.size - 1) {
        val asks = asks(around, i, start)
        if (asks.isNotEmpty() && told.add(around[i].line))
          note(named(around.take(i + 1), headings), asks)
      }
    }
    fun tellBefore(line: Int) {
      while (wordsOnly.isNotEmpty() && wordsOnly.first().first.line < line) {
        val (block, own) = wordsOnly.removeAt(0)
        val around = around(blocks.filter { it.line <= block.line })
        tellAround(around, block.line)
        // One option's or area's part is told with its name.
        val above = around[around.size - 2].text
        note(if (REQUIREMENTS.containsMatchIn(above)) block.text else under(around), own)
      }
    }
    for (lines in tables) {
      val start = lines.first().line
      tellBefore(start)
      val around = paths.getValue(lines)
      // The first is the program's own name, which can be "Biology Core Curriculum Honors".
      if (around.drop(1).any { NOT_THE_MAJOR.containsMatchIn(it.text) }) continue
      tellAround(around, start)
      if (around.isNotEmpty()) {
        val block = around.last()
        val over = around.getOrNull(around.size - 2)?.takeIf { around.size > 2 }
        val first = reader.groups.size
        reader.table(
          block.text,
          asks(around, around.size - 1, start).map { it.text },
          lines,
          over?.let { over(it, blocks, paragraphs, tables, block) },
        )
        reader.rename(first, named(around, paths.values))
      } else reader.table("", emptyList(), lines)
    }
    tellBefore(Int.MAX_VALUE)
  }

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
   * The headings with no table that are part of a section with one, such as "ELECTIVES", and ask
   * for courses or credits, each with all its paragraphs. A list or a long text can't be told in a
   * label without losing how its parts belong together, so those are left out.
   */
  private fun wordsOnly(
    blocks: List<Block>,
    paragraphs: List<Paragraph>,
    tables: List<List<TableLine>>,
  ): List<Pair<Block, List<Paragraph>>> = blocks.mapIndexedNotNull { i, block ->
    // The first is the program's own name.
    val around = around(blocks.take(i + 1)).drop(1)
    val section = around.getOrNull(around.size - 2) ?: return@mapIndexedNotNull null
    val until = blocks.getOrNull(i + 1)?.line ?: Int.MAX_VALUE
    val own = paragraphs.filter { it.line in block.line until until }
    (block to own).takeIf {
      !holdsTable(block, blocks, tables) &&
        holdsTable(section, blocks, tables) &&
        around.none { NOT_THE_MAJOR.containsMatchIn(it.text) } &&
        around.none { EVERYONE.containsMatchIn(it.text) || NOT_COURSES.containsMatchIn(it.text) } &&
        own.none { NOT_ASKED.containsMatchIn(it.text) } &&
        !besideItsName(block.text, own.map { it.text }) &&
        own.sumOf { it.text.length } <= Instructions.LONGEST &&
        own.any { Instructions.ask(it.text, after = false) || ANY_COURSE.containsMatchIn(it.text) }
    }
  }

  /**
   * Whether [texts] are a table's row with its name, the same as the [heading], in a cell of its
   * own: its lines run into the text's, as in "Liberal Complete coursework as needed Studies to
   * reach".
   */
  private fun besideItsName(heading: String, texts: List<String>): Boolean {
    val name = heading.split(' ')
    val words = texts.joinToString(" ").split(' ')
    return name.size > 1 && words.first() == name.first() && words.last() == name.last()
  }

  /**
   * The name of the last of the headings [around] a table or its words. One the program prints
   * again under another heading, such as "Language Courses" for each region, is told apart by that
   * heading.
   */
  private fun named(around: List<Block>, all: Collection<List<Block>>): String {
    val block = around.last()
    val above = around.getOrNull(around.size - 2) ?: return block.text
    val again = all.any {
      it.lastOrNull()?.text == block.text && it.getOrNull(it.size - 2)?.text != above.text
    }
    return if (again && around.size > 2) under(around) else block.text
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
  private data class Block(val line: Int, val page: Int, val size: Int, val text: String)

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
        blocks += block.copy(text = text)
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
