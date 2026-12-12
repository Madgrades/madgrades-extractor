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

    /** "Select 9 credits", "Complete at least 6 credits", "choose 3-6 credits". */
    private val CREDITS =
      Regex(
        "\\b$VERB\\s+(?:at least\\s+|a minimum of\\s+)?$NUMBER(?:\\s*[-–]\\s*\\d+)?" +
          "(?:\\s+additional)?\\s+credits?\\b"
      )

    /**
     * "Complete all of the following:", "Complete the following courses:", "Data Modeling: complete
     * both".
     */
    private val ALL =
      Regex(
        "^(?:$VERB\\s+)?(?:all|each)\\s+(?:of\\s+)?the following\\b|" +
          "\\b$VERB\\s+the following(?!\\s+(?:options|sequences))\\b|" +
          "\\b$VERB\\s+(?:both|all)\\s*(?:courses?\\s*)?(?:[:.]|$)"
      )

    /**
     * "Complete one of the following:", "Complete at least one from the following:", "Complete
     * two:", "(complete one)", "One of the following:", "Two Core ECON courses:". A label starting
     * with a bare digit is a footnote mark or a course number, so only a word starts one.
     */
    private val COURSES =
      listOf(
        Regex("\\b$VERB\\s+(?:at least\\s+)?$NUMBER\\b"),
        Regex("^$WORD\\s+(?:of the following|(?:[a-z&/ ]+\\s)?courses?\\b)"),
      )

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
        val credits = count(it.groupValues[1])
        return if (credits > 0) Credits(credits) else null
      }
      COURSES.firstNotNullOfOrNull { it.find(lower) }
        ?.let {
          val courses = count(it.groupValues[1])
          return if (courses > 0) Courses(courses) else null
        }
      return if (ALL.containsMatchIn(lower)) All else null
    }

    private fun count(word: String) = WORDS[word] ?: word.toInt()
  }
}
