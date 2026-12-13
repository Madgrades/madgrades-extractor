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

  /** Every course of the group: courses listed with no label, or "Complete the following:". */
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
     * both".
     */
    private val ALL =
      Regex(
        "^(?:$VERB\\s+)?(?:all|each)\\s+(?:of\\s+)?the following\\b|" +
          "\\b$VERB\\s+the following(?!\\s+(?:options|sequences))\\b|" +
          "\\b$VERB\\s+(?:both|all)\\s*(?:courses?\\s*)?(?:[:.)]|$)|" +
          "\\b$VERB\\s+all\\s+$WORD\\b"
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
        Regex("^$WORD\\s+(?:of the following|(?:[a-z&/ ]+\\s)?courses?\\b)"),
        Regex(
          "\\(\\s*(?:$VERB\\s+(?:only\\s+)?$NUMBER|$NUMBER\\s+(?:courses?|of the following))" +
            "(?:\\s+(?:required|from the following|of the following))?\\s*[,)]"
        ),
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
    private val EITHER = Regex("\\bcomplete\\s+either\\b")

    /**
     * The rule a group's [label] states, or null when it states none. Courses listed with no label
     * are all required, unless the [section] heading above them states a rule, as in "Foundation
     * Course (complete one of the following):".
     */
    fun read(label: String, section: String = ""): GroupRule? =
      if (label.isBlank()) stated(section) ?: All else stated(label)

    private fun stated(text: String): GroupRule? {
      val lower = text.lowercase().replace(Regex("\\s+"), " ").trim()
      CREDITS.find(lower)?.let {
        // "Select 0-4 credits" sets no minimum, so it states no rule.
        val credits = count(it)
        return if (credits > 0) Credits(credits) else null
      }
      COURSES.firstNotNullOfOrNull { it.find(lower) }
        ?.let {
          val courses = count(it)
          return if (courses > 0) Courses(courses) else null
        }
      CREDITS_UNLED.firstNotNullOfOrNull { it.find(lower) }
        ?.let {
          return Credits(count(it)).takeIf { credits -> credits.count > 0 }
        }
      if (EITHER.containsMatchIn(lower)) return Courses(1)
      return if (ALL.containsMatchIn(lower)) All else null
    }

    /** The number a match names: its first group that matched, as a word or digits. */
    private fun count(match: MatchResult): Int {
      val word = match.groupValues.drop(1).first { it.isNotEmpty() }
      return WORDS[word] ?: word.toInt()
    }
  }
}
