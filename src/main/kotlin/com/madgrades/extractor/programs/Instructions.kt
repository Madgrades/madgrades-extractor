package com.madgrades.extractor.programs

/** Tells the sentences that ask something of a student from the rest of a program's prose. */
object Instructions {
  /** Longer paragraphs describe the program. */
  private const val LONGEST = 500

  private const val COUNT = "(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten)"

  private val ASKS =
    Regex(
      "\\b(?:complete|select|choose|take|earn)\\b.*\\b(?:$COUNT|all|both|each|following|either)\\b|" +
        "\\b$COUNT(?:\\s*[-–]\\s*\\d+)?(?: [\\w&/]+){0,3} (?:courses?|credits?)\\b",
      RegexOption.IGNORE_CASE,
    )

  private val FOOTNOTE = Regex("^\\d{1,2}(?: |$)|^\\*")

  /**
   * Whether [text] asks for courses or credits. A paragraph printed [after] a table can be one of
   * its footnotes, so there only one ending in a colon is about the next table.
   */
  fun ask(text: String, after: Boolean): Boolean =
    text.length <= LONGEST &&
      ASKS.containsMatchIn(text) &&
      (!after || text.trimEnd().endsWith(":") && !FOOTNOTE.containsMatchIn(text))
}
