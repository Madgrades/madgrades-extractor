package com.madgrades.extractor.programs

/**
 * How much of a requirement group its label asks for, as the Guide words it: every course, a number
 * of its courses ("Complete one of the following:") or a number of credits from it ("Select 9
 * credits from the following:"). A label that says none of these, such as "Capstone" or "Option
 * A:", has no rule.
 */
sealed interface GroupRule {
  /** The rule's name in the clean and tables layers. */
  val name: String

  /** How many courses or credits it asks for, or null for every course. */
  val count: Int?

  /** Every course of the group: "Complete the following:". */
  data object All : GroupRule {
    override val name = "all"
    override val count: Int? = null
  }

  /** [count] of the group's items: "Complete two:", "Select one of the following courses:". */
  data class Courses(override val count: Int) : GroupRule {
    override val name = "courses"
  }

  /** At least [count] credits from the group: "Complete at least 6 credits from:". */
  data class Credits(override val count: Int) : GroupRule {
    override val name = "credits"
  }

  companion object {
    private val WORDS =
      mapOf(
        "one" to 1,
        "two" to 2,
        "three" to 3,
        "four" to 4,
        "five" to 5,
        "six" to 6,
        "seven" to 7,
        "eight" to 8,
        "nine" to 9,
        "ten" to 10,
      )
    private const val NUMBER = "(one|two|three|four|five|six|seven|eight|nine|ten|\\d{1,2})"
    private const val WORD = "(one|two|three|four|five|six|seven|eight|nine|ten)"
    private const val VERB = "(?:complete|select|choose|take)"

    /**
     * "Select 9 credits", "Complete at least 6 credits", "choose 3-6 credits", "Select a minimum of
     * 6 additional MARKETNG credits", "Complete 5 elective credits". Up to three words may stand
     * between the number and "credits", but not a course or another number, as in "Complete at
     * least one course and three credits".
     */
    private val CREDITS =
      Regex(
        "\\b$VERB\\s+(?:at least\\s+|a minimum of\\s+|any\\s+)?$NUMBER(?:\\s*[-–]\\s*\\d+)?" +
          "(?:\\s+additional)?(?:\\s+(?!(?:courses?|and|or|$WORD)\\b)[a-z&]{1,8}){0,3}?\\s+credits?\\b"
      )

    /**
     * Credits a label asks for without a verb before them, at its start or after its name: "18
     * credits, chosen from:", "Directed Study—3 credits from:", "Two credits minimum required",
     * "(Minimum of 3 credits)". Elsewhere in a sentence, as in "a maximum of 6 credits from" or "to
     * reach the minimum of 45 credits", they cap the group or total the program. They are read
     * after a number of courses, so "Complete four courses for at least 12 credits from" stays
     * four.
     */
    private val CREDITS_UNLED =
      listOf(
        Regex("(?:^|[—–:]\\s*)$NUMBER\\s+credits?,?\\s+(?:chosen\\s+)?from\\b"),
        Regex("^$NUMBER\\s+credits?\\s+minimum\\b"),
        Regex("\\(\\s*minimum of\\s+$NUMBER\\s+credits?\\s*\\)"),
      )

    /**
     * "Complete all of the following:", "Complete the following courses:", "Data Modeling: complete
     * both", "Other Required Foundation Courses".
     */
    private val ALL =
      Regex(
        "^(?:$VERB\\s+)?(?:all|each)\\s+(?:of\\s+)?the following\\b|" +
          "\\b$VERB\\s+the following(?!\\s+(?:options|sequences))\\b|" +
          "\\b$VERB\\s+(?:both|all)\\s*(?:courses?\\s*)?(?:[:.)]|$)|" +
          "\\b$VERB\\s+all\\s+$WORD\\b|" +
          "^(?:[a-z]+\\s+){0,3}required\\s+(?:[a-z]+\\s+){0,3}courses?\\s*:?$|" +
          "^complete sequence:$"
      )

    /**
     * "Complete one of the following:", "Complete at least one from the following:", "Complete
     * two:", "(complete one)", "One of the following:", "Two Core ECON courses:", "Complete any two
     * of the following", "Complete a minimum of three", "(complete either)", "Human Geography (1
     * course)", "Perspectives (Two courses):", "(One course from the following)", "Introductory
     * Psychology—one course:", "3 courses required", "1 course from the following:", "Plus two
     * from:", "At least one of the following courses:", "Required 1 course". A label starting with
     * a bare digit is a footnote mark or a course number, so a digit starts one only before
     * "course".
     */
    private val COURSES =
      listOf(
        Regex("\\b$VERB\\s+(?:at least\\s+|(?:a\\s+)?minimum of\\s+|only\\s+|any\\s+)?$NUMBER\\b"),
        Regex(
          "^$WORD\\s+(?:of the following|(?:(?!(?:and|or|set)\\b)[a-z&/]+\\s+){0,4}courses?\\b)"
        ),
        Regex(
          "\\(\\s*(?:$VERB\\s+(?:only\\s+)?$NUMBER|$NUMBER\\s+(?:courses?|of the following))" +
            "(?:\\s+(?:required|from the following|of the following))?\\s*[,)]"
        ),
        Regex("\\b$NUMBER\\s+courses?\\s+(?:is|are)\\s+required\\b"),
        Regex("[—–-]\\s*$NUMBER\\s+courses?\\b"),
        Regex("^$NUMBER\\s+courses?\\s+(?:required|from)\\b"),
        Regex("^(?:plus|and)\\s+$WORD\\s+(?:from|of the following)\\b"),
        Regex("^at least\\s+$WORD\\s+of the following\\b"),
        Regex("\\brequired\\s+$NUMBER\\s+courses?\\b"),
      )

    /**
     * "(complete either)", "complete either course": one of the two. "Choose either the Fashion
     * Sequence or the Textiles" picks between sequences, not courses.
     */
    private val EITHER =
      Regex("\\bcomplete\\s+either(?:\\s+(?:course|of the following))?\\s*(?:[:.)]|$)")

    /** "Two courses from each of the five areas": a count of each list, not of the group. */
    private val OF_EACH = Regex("\\b(?:from|in|of|for|within) each\\b(?! of the following courses)")

    /** "You may take only one Shakespeare course": a cap, not a number asked for. */
    private val MAY = Regex("\\bmay\\s+(?:only\\s+)?$VERB\\b")

    /**
     * "a Senior Thesis sequence or additional courses from the Theme": a count shared with others.
     */
    private val OR_MORE = Regex("\\bor\\s+(?:additional|other|more)\\s+courses?\\s+from\\b")

    /**
     * The rule a group's [text] states, or null when it states none, or several that differ, such
     * as "Complete one course from Set A and two courses from Set B".
     */
    fun read(text: String): GroupRule? {
      val lower = text.lowercase().replace(Regex("\\s+"), " ").trim().replace(MAY, "may")
      if (OF_EACH.containsMatchIn(lower) || OR_MORE.containsMatchIn(lower)) return null
      val led = CREDITS.findAll(lower).map { it.range to Credits(count(it)) }.toList()
      // "Complete 6 credits" is also "Complete 6"; the credits say what of.
      val courses =
        COURSES.flatMap { it.findAll(lower) }
          .filter { match -> led.none { (range, _) -> match.range.first in range } }
          .map { Courses(count(it)) }
      val either = if (EITHER.containsMatchIn(lower)) listOf(Courses(1)) else emptyList()
      val counted = (led.map { it.second } + courses + either).distinct()
      val unled = CREDITS_UNLED.flatMap { it.findAll(lower) }.map { Credits(count(it)) }.distinct()
      val rules =
        counted.ifEmpty { unled }.ifEmpty { listOf(All).filter { ALL.containsMatchIn(lower) } }
      // "Select 0-4 credits" sets no minimum, so it states no rule.
      return rules.singleOrNull()?.takeUnless { it.count == 0 }
    }

    /** The number a match names: its first group that matched, as a word or digits. */
    private fun count(match: MatchResult): Int {
      val word = match.groupValues.drop(1).first { it.isNotEmpty() }
      return WORDS[word] ?: word.toInt()
    }
  }
}
