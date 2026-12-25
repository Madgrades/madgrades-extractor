package com.madgrades.extractor.programs

/** Tells the sentences that ask something of a student from the rest of a program's prose. */
object Instructions {
  /** Longer paragraphs describe the program. */
  const val LONGEST = 500

  private const val COUNT = "(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten)"

  private val ASKS =
    Regex(
      "\\b(?:complete|select|choose|take|earn)\\b.*\\b(?:$COUNT|all|both|each|following|either)\\b|" +
        "\\b$COUNT(?:\\s*[-–]\\s*\\d+)?(?: [\\w&/]+){0,3} (?:courses?|credits?)\\b|" +
        "^(?:complete|select|choose|take)\\b.*\\bcourses?:$",
      RegexOption.IGNORE_CASE,
    )

  /** A name of one of several lists to pick from, on a line of its own: "Sequence 2". */
  private val ONE_OF_SEVERAL =
    Regex("^(?:Sequence|Option|Track|Path|Plan|Set) (?:[A-Z]|\\d|One|Two|Three|Four)\\b.{0,40}$")

  private val FOOTNOTE = Regex("^\\d{1,2}(?: |$)|^\\*")

  /**
   * Whether [text] asks for courses or credits. A paragraph printed [after] a table can be one of
   * its footnotes, so there only one ending in a colon, or naming the next list, is about the next
   * table.
   */
  fun ask(text: String, after: Boolean): Boolean =
    ONE_OF_SEVERAL.matches(text) ||
      text.length <= LONGEST &&
        ASKS.containsMatchIn(text) &&
        (!after || text.trimEnd().endsWith(":") && !FOOTNOTE.containsMatchIn(text))
}
