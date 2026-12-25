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
    private const val NUMBER =
      "(one|two|three|four|five|six|seven|eight|nine|ten|\\d{1,2}(?![.]?\\d))"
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
        "\\b$VERB\\s+(?:at least\\s+|(?:a\\s+)?minimum of\\s+|any\\s+)?$NUMBER(?:\\s*[-–]\\s*\\d+)?" +
          "(?:\\s+additional)?(?:\\s+(?!(?:courses?|and|or|$WORD)\\b)[a-z&/-]{1,16}){0,3}?\\s+credits?\\b"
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
     * both", "Other Required Foundation Courses", "Required Studio Courses - Graphic Design
     * Option", "Complete these lecture courses:".
     */
    private val ALL =
      Regex(
        "^(?:$VERB\\s+)?(?:all|each)\\s+(?:of\\s+)?the following\\b|" +
          "\\b$VERB\\s+the following(?!\\s+(?:options|sequences|requirements))\\b|" +
          "\\b$VERB\\s+(?:both|all)\\s*(?:courses?\\s*)?(?:[:.)]|$)|" +
          "\\b$VERB\\s+all\\s+$WORD\\b|" +
          "^(?:(?!(?:in|of|for|from)\\b)[a-z]+\\s+){0,5}required\\s+" +
          "(?:(?!elective)[a-z]+\\s+){0,3}courses?" +
          "(?:\\s+-\\s+(?!.*\\b(?:$VERB|an?|any|or|$WORD)\\b)[a-z ]+\\s+option)?\\s*:?$|" +
          "\\b(?:complete|take)\\s+these(?:\\s+(?!elective)[a-z]+)?\\s+courses:$|" +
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
        Regex("\\(\\s*$NUMBER\\s+required\\s*\\)"),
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

    /** "An economics course must be taken ... and selected from the following list:". */
    private val ONE_LISTED =
      Regex(
        "^an? (?:(?!(?:and|or|of|$WORD)\\b)[a-z]+ ){1,3}course must be taken " +
          "(?:as part of the [a-z ]+ electives(?: requirement)? and selected )?" +
          "from the following list:$"
      )

    /**
     * A name with the whole of its rule in brackets after it: "Engr Comm 1 (choose one)", "Part 2
     * (1 course)", "300-level ART HIST (three required)". A number in the name counts nothing.
     */
    private val NAMED =
      Regex(
        "^([^():.,;]{3,50}) " +
          "\\((?:$VERB $NUMBER(?: courses?| of the following)?|$NUMBER (?:courses?|required|courses? required))\\):?$"
      )

    /** "Capstone Course (required)", which asks for its course when it has only one. */
    private val REQUIRED_ONE = Regex("^(?!.*(?:elective|option))[^():.,;]{3,50} \\(required\\):?$")

    /** "You may take only one Shakespeare course": a cap, not a number asked for. */
    private val MAY = Regex("\\bmay\\s+(?:only\\s+)?$VERB\\b")

    /**
     * Phrases that change nothing about how many of the listed courses to take, though they hold
     * words that otherwise do. They are set aside before looking for [UNSURE] words.
     */
    private val KNOWN =
      listOf(
          "(?:to )?include at least $WORD [^:.]*?courses?",
          "at least",
          "introduction to",
          "only $WORD",
          "(?:a )?minimum of",
          "(?:all )?(?:students|majors|you)(?: in [a-z &]+?)? (?:must|are required to)",
          "(?:is|are) required",
          "must be from",
          "(?:or|and) (?:above|higher|better|more|below)",
          "with a grade of [a-d]{1,2}",
          "(?:for|and|at|with)(?: a)?(?: total of| minimum of| at least)? $NUMBER credits?(?: total)?",
          "from at least $WORD subjects",
          "of the following $WORD(?= courses?\\s*[:.)]*$)",
          "(?:at|in|of) the \\d00",
          "after completing [a-z ]*\\d{3} and [a-z ]*\\d{3},",
          "by placement or by completing the course",
        )
        .map { Regex("\\b$it(?![a-z\\d])") }

    /**
     * Words that make a sentence's number something other than how many of the listed courses to
     * take: a choice beyond the list ("or one from below and one elective"), a total it adds up to
     * ("to reach 24 credits"), a part of it ("including:"), one of many ("one course per area"),
     * advice or a condition. A sentence with one states no rule, since a wrong one is worse.
     */
    private val UNSURE =
      Regex(
        "\\b(?:or|and|plus|then)\\s+(?:$WORD|\\d{1,2}(?!\\d|-)|$VERB|courses?|from|these|those|" +
          "an?|any|other|another|more|additional|approved|equivalent)\\b|" +
          "\\b(?:to|if|unless|until|when|while|before|after|during|who|whose|that|which|than|but|" +
          "is|are|was|be|been|will|would|may|might|can|cannot|could|should|must|have|has|had|do|" +
          "does|did|not|no|nor|never|none|neither|only|also|except|exceptions?|excluding|without|" +
          "with|plus|minus|beyond|besides|above|per|every|either|otherwise|instead|includ[a-z]*|" +
          "maximum|most|more|less|fewer|up|some|several|half|twice|once|times|hours|semesters|" +
          "one semester|different|optional|typically|usually|normally|often|counts?|such|like|" +
          "examples?|sample|partial|popular|tracks?|areas|groups?|categories|category|sets?|themes?|" +
          "(?:recommend|suggest|encourag|prefer|fulfil|satisf|substitut|petition|waive)[a-z]*)\\b|" +
          "\\b(?:any|the) [a-z&]+ department\\b|\\bfocus area:?$|\\bemphasis:?$|\\ba (?:semester|year)\\b|" +
          "\\bin (?:residence|the major|the program|the degree)\\b|" +
          "\\bfollowing(?: [a-z]+)? (?:or|/) |\\b(?:outside|previously|conditionally|prerequisite)\\b|" +
          "\\beach (?!of the following)|\\bin addition\\b|\\b(?:from|in|of) $WORD\\b|" +
          "\\d\\s*[-–]\\s*\\d+\\s+(?:courses?|classes)\\b"
      )

    /** A number of courses or credits. A second one, as in "one lecture, two labs", is unsure. */
    private val AMOUNT =
      Regex("\\b(?:$WORD|(?<!-)\\d{1,2}(?![\\d.-]))(?! of the)\\b|\\b$NUMBER of the\\b")

    /** Words anywhere in a label that open its choice to more, or total the whole program. */
    private val WIDER =
      Regex(
        "\\bany (?!of\\b)(?:[a-z&]+ ){1,4}courses? numbered\\b|" +
          "\\balso (?:select|choose|complete|take|counts?)\\b|\\bother (?:[a-z]+ )?departments?\\b|" +
          "\\bcan be accepted\\b|\\bcumulative\\b|\\bsubstitut|\\bpetition|\\bexhaustive\\b|" +
          "\\bor (?:an )?equivalent\\b|\\bsee advisor\\b|\\balternative|" +
          "\\bsuch as\\b|\\bexamples include|\\bpartial list\\b|\\bwebsite\\b|\\bfor example\\b|\\bsuggested courses\\b|\\bwill be considered\\b|" +
          "\\b(?:additional|other|more) courses? (?:from|may|can|are|will)\\b|^or (?:an?|any|other|higher)\\b"
      )

    /** "Select two additional courses from the following" adds to the lists above, not to this. */
    private val MORE_LISTED =
      Regex("\\b$VERB (?:at least )?$WORD additional courses? from the following\\b")

    private val ONE_FROM_EACH =
      Regex(
        "^(?:$VERB |$NUMBER credits and |of the $NUMBER required [a-z ]+ courses, )?" +
          "(?:at least )?(?:one|1) course from each " +
          "(?:of the following )?(?:areas?|categor(?:y|ies)|groups?)(?: \\(a unique course must be taken to satisfy each area\\))?:$"
      )

    /** "(Circa 1400–Circa 1800)", "(Post 1945)": years, not an amount. */
    private val PERIOD = Regex("\\((?:circa|post) [^()]*\\)")

    private val SENTENCE_END = Regex("(?<=[a-z\\d)][.?!]) (?=[A-Z])")
    private val ASIDE = Regex("\\([^()]*\\)")

    /**
     * The rule a group's [text] states, or null when it states none, or several that differ, such
     * as "Complete one course from Set A and two courses from Set B", or when its words leave it
     * unsure what the number counts.
     */
    fun read(text: String): GroupRule? {
      val label = text.replace(Regex("\\s+"), " ").trim()
      if (widens(label)) return null
      if (ONE_LISTED.matches(label.lowercase())) return Courses(1)
      if (requiredOne(label)) return All
      NAMED.matchEntire(label.lowercase())?.let {
        val name = it.groupValues[1]
        if (stated(name).isEmpty() && !UNSURE.containsMatchIn(name))
          return Courses(count(it, from = 2))
      }
      val stated =
        label.split(SENTENCE_END).associateWith { stated(it) }.filterValues { it.isNotEmpty() }
      if (stated.keys.any { unsure(it) }) return null
      // "Select 0-4 credits" sets no minimum, so it states no rule.
      return stated.values.flatten().distinct().singleOrNull()?.takeUnless { it.count == 0 }
    }

    /**
     * Whether an introduction's [text] asks for one course from each of the lists that follow, each
     * under a heading of its own: "15 credits and one course from each of the following areas:".
     */
    fun oneFromEach(text: String) = ONE_FROM_EACH.matches(text.lowercase())

    /** Whether [text] is a name marked "(required)", which is one course's. */
    fun requiredOne(text: String) = REQUIRED_ONE.matches(text.lowercase())

    /** Whether a heading's [text] says how much its table asks for, or leaves it unsure. */
    fun qualifies(text: String) =
      text.lowercase().let {
        val name = PERIOD.replace(it, "")
        UNSURE.containsMatchIn(name) || AMOUNT.containsMatchIn(name)
      }

    /** Whether a note's [text] lets courses count that aren't in the list it's about. */
    fun widens(text: String) = WIDER.containsMatchIn(MORE_LISTED.replace(text.lowercase(), " "))

    /** Whether [text] asks for some of what it's over, sure or not. */
    fun asks(text: String) = stated(text).isNotEmpty()

    /** Whether [sentence], but for asides that state no rule, has words that make it [UNSURE]. */
    private fun unsure(sentence: String): Boolean {
      val said =
        ASIDE.replace(sentence) { if (stated(it.value).isEmpty()) "" else it.value }
          .lowercase()
          .replace(Regex("^(?:and|plus|then) "), "")
      val rest =
        KNOWN.fold(EITHER.replace(said, "").replace(MAY, "")) { it, known ->
          known.replace(it, " ")
        }
      return UNSURE.containsMatchIn(rest) || AMOUNT.findAll(rest).count() > 1
    }

    /** The rules one [sentence] states. */
    private fun stated(sentence: String): List<GroupRule> {
      val lower = sentence.lowercase().trim().replace(MAY, "may")
      val led = CREDITS.findAll(lower).map { it.range to Credits(count(it)) }.toList()
      // "Complete 6 credits" is also "Complete 6"; the credits say what of.
      val courses =
        COURSES.flatMap { it.findAll(lower) }
          .filter { match -> led.none { (range, _) -> match.range.first in range } }
          .map { Courses(count(it)) }
      val either = if (EITHER.containsMatchIn(lower)) listOf(Courses(1)) else emptyList()
      val all = listOf(All).filter { ALL.containsMatchIn(lower) }
      val counted = (led.map { it.second } + courses + either + all).distinct()
      return counted.ifEmpty {
        CREDITS_UNLED.flatMap { it.findAll(lower) }.map { Credits(count(it)) }.distinct()
      }
    }

    /** The number a match names: its first group that matched, as a word or digits. */
    private fun count(match: MatchResult, from: Int = 1): Int {
      val word = match.groupValues.drop(from).first { it.isNotEmpty() }
      return WORDS[word] ?: word.toInt()
    }
  }
}
