package com.madgrades.extractor.programs

/**
 * A table row that is courses: [courses] taken together, as "BIOCORE 381 & BIOCORE 383" prints, and
 * [joined], "or" for an alternative of the row above, "&" for one taken with it, or null.
 */
internal data class CourseRow(val joined: String?, val courses: List<String>, val title: String) {
  companion object {
    const val SUBJECT = """[A-Z][A-Z&\-]*(?: [A-Z&\-]+)*"""
    private const val CODE = """(?:$SUBJECT ?/ ?)*$SUBJECT \d{1,3}"""

    /**
     * A course code cell, its number ending where its digits do: a row printed with no space before
     * the title, like "or COMP SCI 538Introduction to...", is still a course.
     */
    private val ROW = Regex("""^(?:(&|or|OR) )?($CODE(?: & $CODE)*)(?!\d) ?(.*)$""")

    /**
     * Text after a code's number that shows the number goes on: "3.500 GPA" or "ART HIST 100-699"
     * printed across the code and title cells is a sentence or a range, not a course.
     */
    private val GOES_ON = Regex("""^(?:[.\-–]\d|[.,;:)])""")

    /** Words after a code that make the row a sentence, such as "ASIAN 699 or any course from". */
    private val SENTENCE = Regex("""^(?:or|and(?! [A-Z])|if|is|may|must|will|when|as)\b""")

    /**
     * A title whose first letter is followed by a digit, such as "I0ntroduction to Speech
     * Composition" after "COM ARTS 10": a number's last digit set so tight against the title that
     * it reads after the title's first letter.
     */
    private val SPLIT_DIGIT = Regex("""^([A-Z])(\d) ?([a-z].*)$""")

    /**
     * What a title can start with that isn't its words: a footnote's star, or the rest of a code
     * the code cell has no room for, as in "LITTRANS 324" with "/SCAND ST 436 Topics in ...".
     */
    private val NOT_TITLE = Regex("""^(?:\* |/ ?$CODE )""")

    /** A code that goes on in the next line: "or LAND ARC/". */
    private val CUT = Regex("""^(?:(?:&|or|OR) )?(?:$SUBJECT ?/ ?)+$""")

    /** Whether a line with these [code] and [title] cells is a course's row, or its first line. */
    fun starts(code: String, title: String) = CUT.matches(code) || parse(code, title) != null

    /** The courses a row's [code] and [title] cells print, or null when they aren't courses. */
    fun parse(code: String, title: String): CourseRow? {
      val match = ROW.matchEntire(code) ?: return null
      val (joined, codes, rest) = match.destructured
      if (GOES_ON.containsMatchIn(rest.ifEmpty { title }) || SENTENCE.containsMatchIn(rest))
        return null
      val courses = codes.split(Regex(" & (?=$CODE)"))
      val (last, name) = splitNumber(courses.last(), "$rest $title".trim())
      return CourseRow(
        joined.lowercase().ifEmpty { null },
        courses.dropLast(1) + last,
        name.replace(NOT_TITLE, ""),
      )
    }

    /** [code] and [title] with a last digit [SPLIT_DIGIT] finds in the title moved to the code. */
    private fun splitNumber(code: String, title: String): Pair<String, String> {
      val split = SPLIT_DIGIT.matchEntire(title)
      if (split == null || code.substringAfterLast(' ').length >= 3) return code to title
      val (letter, digit, rest) = split.destructured
      return "$code$digit" to "$letter$rest"
    }
  }
}
