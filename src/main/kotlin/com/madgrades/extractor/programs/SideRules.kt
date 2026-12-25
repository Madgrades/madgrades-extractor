package com.madgrades.extractor.programs

/** A rule printed beside a program's tables, about the line of number [line]. */
internal data class SideRule(
  val line: Int,
  val page: Int,
  val column: Int,
  val text: String,
  /** Whether it is a footnote. */
  val marked: Boolean,
  /** The lines it is about. */
  val lines: List<Int> = listOf(line),
  /** The line it is printed on. */
  val printed: Int = line,
)

/**
 * Finds the rules a program prints in its footnotes and between its tables, such as "A grade of C
 * or higher is required" or "No more than 3 credits of SOC WORK 699 may count". They limit what the
 * tables list, so they are kept in the Guide's words, and a footnote with the rows it marks.
 */
internal object SideRules {
  /** Words that limit what counts, or say what more is needed. */
  private val LIMITS =
    Regex(
      "\\b(?:must|(?:is|are|be) (?:not )?required|requires?|cannot|(?:may|can) (?:not|only)|" +
        "(?:will|do|does|is|are) not (?:be |count|apply|meet|satisf|fulfill|include|allowed|accept)|no more than|at (?:most|least)|(?:max|min)imum|" +
        "double[- ]count|count (?:only|once|for|towards?|in)|counted|counts|upper[- ]level|grade of|" +
        "in[- ]residence|prohibited|satisf(?:y|ies)|fulfills?)\\b",
      RegexOption.IGNORE_CASE,
    )

  /** Words of advice, or about something other than the program's courses. */
  private val ADVICE =
    Regex(
      "\\brecommend|\\bencouraged\\b|\\binterest(?:ed)? in\\b|\\bView as list|" +
        "\\bconsult\\b|\\bpetition\\b|\\bfocuses on\\b|\\bexplore\\b",
      RegexOption.IGNORE_CASE,
    )

  /** Advice in a footnote, or one that only names a page. Another says something of its rows. */
  private val RECOMMENDED =
    Regex("^(?:See|Please refer|Consult)\\b|\\brecommend|\\bencouraged\\b", RegexOption.IGNORE_CASE)

  /** Words that point at a sentence, which tell nothing without it. */
  private val POINTS = Regex("^(?:This|These|Those|It|They|Such|Transcripted)\\b")

  /** The start of a note that leaves out what it is about: "Can only meet one requirement". */
  private val NO_SUBJECT =
    Regex(
      "^(?:Can|Cannot|May|Must|Will|Does|Counts?|Meets?|Fulfills?|Offered|Maximum|Only|If taken)\\b"
    )

  /** Longer texts explain the program. */
  private const val LONGEST = 600

  /** A footnote is about its rows, however long. */
  private const val LONGEST_NOTE = 1500

  /** The longest words of a row or heading that name what a footnote is about. */
  private const val LONGEST_NAME = 160

  /** The words over a list, which can run on into its first item. */
  private val LIST = Regex(":(?: •[^•]*)?$")

  private val ITEM = Regex("^(\\d)\\. ")

  /** The most rows a footnote can name. */
  private const val MOST_ROWS = 24

  /** The rules among [paragraphs] that are no footnotes, a list's items told with what's above. */
  fun beside(
    paragraphs: List<ProgramParser.Paragraph>,
    marks: List<MarkLine>,
  ): List<SideRule> {
    val starts = marks.filter { it.start }.map { it.of }.toSet()
    val lists = mutableListOf<MutableList<ProgramParser.Paragraph>>()
    for (p in paragraphs.filter { it.line !in starts && it.name.isEmpty() }) {
      val above = lists.lastOrNull()?.last()?.words.orEmpty()
      if (
        p.words.startsWith("•") && (above.startsWith("•") || above.endsWith(":")) || next(above, p)
      )
        lists.last() += p
      else lists += mutableListOf(p)
    }
    return lists.mapNotNull { list ->
      val text = list.joinToString(" ") { it.words }
      val first = list.first()
      SideRule(first.line, first.page, first.column, text, marked = false).takeIf {
        text.length <= LONGEST &&
          LIMITS.containsMatchIn(text) &&
          !ADVICE.containsMatchIn(text) &&
          !text.first().isLowerCase() &&
          !text.endsWith(":")
      }
    }
  }

  /**
   * The rules among the footnotes of [paragraphs], each after the names of the rows of [tables] or
   * the heading of [blocks] it marks: "PSYCH 202, PSYCH 210: A grade of C or higher is required".
   * One whose mark isn't found could be about anything, and is left out, as is one [asked] already.
   */
  fun footnotes(
    paragraphs: List<ProgramParser.Paragraph>,
    asked: Set<Int>,
    marks: List<MarkLine>,
    tables: List<List<TableLine>>,
    blocks: List<ProgramParser.Block>,
  ): List<SideRule> {
    val notes = marks.filter { it.start }
    val rows = tables.flatten().associateBy { it.line }
    fun sentence(line: Int) = paragraphs.firstOrNull { line in it.line..it.last }?.text
    fun marked(line: Int) =
      rows[line]?.let { row(it, tables) }
        ?: blocks.firstOrNull { line in it.line..it.last }?.text
        ?: ""
    return notes.mapNotNull { note ->
      val at = paragraphs.indexOfFirst { it.line == note.of && it.line !in asked }
      if (at < 0) return@mapNotNull null
      val p = paragraphs[at]
      val end = blocks.firstOrNull { it.line > p.line }?.line ?: Int.MAX_VALUE
      val after = paragraphs.drop(at + 1).takeWhile { it.line < end }
      val list =
        if (LIST.containsMatchIn(p.words)) after.takeWhile { it.words.startsWith("•") }
        else
          (listOf(p) + after)
            .zipWithNext()
            .takeWhile { (a, b) -> next(a.words, b) }
            .map { it.second }
      val text = (listOf(p) + list).joinToString(" ") { it.words }
      if (text.length > LONGEST_NOTE || RECOMMENDED.containsMatchIn(text)) return@mapNotNull null
      val since = notes.lastOrNull { it.line < note.line && it.text == note.text }?.line ?: 0
      val names =
        marks
          .filter { !it.start && it.line in since until note.line && note.text in numbers(it.text) }
          .map { it.of to marked(it.of) }
      // The words of a section with no table aren't kept, so what a mark there is on isn't known.
      val first =
        names.firstOrNull { (line, name) -> name.isNotEmpty() || sentence(line) != null }?.first
          ?: return@mapNotNull null
      // A note of a whole section is told under its heading.
      val section = blocks.lastOrNull { it.line <= first }?.text?.removeSuffix(":")
      val named =
        names
          .map { (_, name) -> name.trimEnd('.', ':') }
          .filter { it.isNotEmpty() }
          .distinct()
          .takeUnless { it.singleOrNull().equals(section, ignoreCase = true) }
          // One on a sentence too is about more than the rows, unless it needs their words.
          .takeUnless {
            names.any { it.second.isEmpty() } &&
              !text.first().isLowerCase() &&
              !POINTS.containsMatchIn(text) &&
              !NO_SUBJECT.containsMatchIn(text)
          }
          .orEmpty()
      if (named.size > MOST_ROWS || named.any { it.length > LONGEST_NAME }) return@mapNotNull null
      // A note on a sentence is told after it. "This includes only those courses" needs its words.
      val of =
        if (names.any { it.second.isNotEmpty() } || !POINTS.containsMatchIn(text)) named
        else
          names
            .mapNotNull { (line, _) -> sentence(line)?.removePrefix("• ") }
            .distinct()
            .takeIf { it.all { sentence -> sentence.length <= LONGEST_NAME } }
            .orEmpty()
      if (of.isEmpty() && names.any { it.second.isEmpty() } && POINTS.containsMatchIn(text))
        return@mapNotNull null
      val about = if (of.isEmpty()) "" else of.joinToString(", ") { it.trimEnd('.', ':') } + ": "
      SideRule(
        first,
        p.page,
        p.column,
        about + text,
        marked = true,
        names.map { it.first }.filter { it >= first },
        p.line,
      )
    }
  }

  /** Whether [p] is the item of a numbered list after [above], which can hold the words over it. */
  private fun next(above: String, p: ProgramParser.Paragraph): Boolean {
    val number = ITEM.find(p.words)?.groupValues?.get(1)?.toInt() ?: return false
    return Regex("(?:^|: )${number - 1}\\. ").containsMatchIn(above)
  }

  private fun numbers(mark: String) = mark.split(Regex("[, ]+"))

  /** The course or words of the row that holds [line]. */
  private fun row(line: TableLine, tables: List<List<TableLine>>): String {
    val table = tables.first { line in it }
    val at = table.indexOf(line)
    val first = (at downTo 0).first { it == 0 || table[it].start }
    val last = (at + 1 until table.size).firstOrNull { table[it].start } ?: table.size
    val row = table.subList(first, last)
    val code = row.joinToString(" ") { it.code }.replace(Regex(" ?/ ?"), "/").trim()
    val title = row.joinToString(" ") { it.title }.trim()
    val course = CourseRow.parse(code, title)
    return if (course == null) row.joinToString(" ") { "${it.code} ${it.title}".trim() }
    else code.removePrefix("or ").removePrefix("& ")
  }
}
