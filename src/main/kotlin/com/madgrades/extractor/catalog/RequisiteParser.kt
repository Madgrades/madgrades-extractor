package com.madgrades.extractor.catalog

import java.util.Collections
import java.util.IdentityHashMap

/** A requisite's text read into a tree, with its exclusions and how fully it was read. */
data class ParsedRequisite(
  val tree: Requisite?,
  val exclusions: List<String>,
  val status: ParseStatus,
  val unparsed: List<String>,
)

/**
 * Reads UW-Madison requisite text, following the Registrar's requisite style guide:
 * - a list "A, B, or C" is one OR, and "A, B, and C" one AND;
 * - a bare course number takes the subject of the course before it;
 * - ", and" or ", or" that doesn't close a comma list joins two larger clauses;
 * - "A and B or graduate standing" is (A and B) or the standing;
 * - other mixed connectors, such as "A or B and C" or "A and B or C", and any other wording that
 *   careful readers group differently, are left unread so the page shows the Guide's own words;
 * - "Not open to students with credit for ..." is returned as exclusions, never part of the tree.
 * - "A and (B), graduate/professional standing, or declared in C" is (A and B), standing, or C when
 *   the list goes on with no courses, as UW's engineering and math requisites mean it;
 * - a restriction such as "Not open to students declared in Art BS" or "no concurrent enrollment
 *   with GEN BUS 110" is kept as printed, and one after a period, semicolon or comma applies to the
 *   whole requisite.
 *
 * [subjects] are the catalog's subject codes, matched before the generic uppercase pattern so a
 * code with spaces (`E C E`) splits from its number correctly. [aliases] maps each listing of a
 * cross-listed course (`E C E 354`) to its entry's code (`COMP SCI/E C E 354`).
 */
class RequisiteParser(subjects: Set<String>, private val aliases: Map<String, String>) {
  private val refPattern: Regex

  /** Courses printed as a bare number, taking the subject before them. Compared by identity. */
  private val bare = Collections.newSetFromMap(IdentityHashMap<Requisite, Boolean>())

  /**
   * Courses counted only before a term, which like a bare number are an alternative to the course
   * before them: "E C E 315 and COMP SCI 300 (or COMP SCI 302 or 367 prior to Fall 2018)". Compared
   * by identity.
   */
  private val priorAlternatives = Collections.newSetFromMap(IdentityHashMap<Requisite, Boolean>())

  /** Operands printed in parentheses. Compared by identity. */
  private val grouped = Collections.newSetFromMap(IdentityHashMap<Requisite, Boolean>())

  /** Programs printed "declared in A, or B", whose ", or" may close a longer list. By identity. */
  private val commaOrPrograms = Collections.newSetFromMap(IdentityHashMap<Requisite, Boolean>())

  /** Whether the text's grouping can be read more than one way, so no reading is given. */
  private var doubtful = false

  /**
   * Subjects by their letters alone, so `AAE 215` and `EMA 201`, as requisites sometimes print
   * them, read as `A A E 215` and `E M A 201`.
   */
  private val compactSubjects: Map<String, String> =
    subjects
      .filter { it.isNotBlank() }
      .groupBy { compact(it) }
      .filterValues { it.size == 1 }
      .mapValues { it.value.single() }
  private val catalogCodes = aliases.values.toSet()
  private val numberPattern = Regex("""(\d{3})(?!\d)""")

  init {
    val known =
      subjects
        .filter { it.isNotBlank() }
        .sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it) }
    val subject = if (known.isEmpty()) GENERIC_SUBJECT else "(?:$known|$GENERIC_SUBJECT)"
    refPattern = Regex("""($subject(?:\s*/\s*$subject)*)\s+(\d{1,3})(?!\d)""")
  }

  fun canonical(subject: String, number: String): String {
    val key = "$subject ${number.toInt()}"
    aliases[key]?.let {
      return it
    }
    val letters = compact(subject)
    if (letters.isEmpty()) return key
    val known = compactSubjects[letters] ?: return key
    val respaced = "$known ${number.toInt()}"
    return aliases[respaced] ?: respaced
  }

  /**
   * A bare number after a cross-listed course, "STAT/MATH 309, 409", may be under any of its
   * listings, so the first the catalog has is the course.
   */
  private fun canonical(subjects: List<String>, number: String): String =
    subjects
      .map { canonical(it, number) }
      .let { codes ->
        codes.firstOrNull { it in catalogCodes } ?: codes.first()
      }

  private fun compact(subject: String) = subject.filter { it.isLetter() }

  /** Every course code the text mentions, with subjects carried to bare numbers. */
  fun mentions(text: String): List<String> {
    val found = linkedSetOf<String>()
    var current: List<String>? = null
    var pos = 0
    while (pos < text.length) {
      val boundary = pos == 0 || !text[pos - 1].isLetterOrDigit()
      val ref = refPattern.matchAt(text, pos)
      if (ref != null && boundary) {
        current = ref.groupValues[1].split("/").map { it.trim() }
        found += canonical(current, ref.groupValues[2])
        pos = ref.range.last + 1
        continue
      }
      val number = numberPattern.matchAt(text, pos)
      if (number != null && current != null && boundary) {
        found += canonical(current, number.groupValues[1])
        pos = number.range.last + 1
        continue
      }
      pos++
    }
    return found.toList()
  }

  fun parse(raw: String?): ParsedRequisite {
    bare.clear()
    grouped.clear()
    priorAlternatives.clear()
    commaOrPrograms.clear()
    doubtful = false
    if (raw.isNullOrBlank())
      return ParsedRequisite(null, emptyList(), ParseStatus.NONE, emptyList())
    var text = raw.replace(WHITESPACE, " ").trim().trimEnd('.')
    text = text.replace(Regex("""/\s+(?=\w)"""), "/")
    text = text.replace('[', '(').replace(']', ')')
    // "X does not fulfill the requisite" is a note, not a requirement.
    text = DOES_NOT_FULFILL.replace(text, "").trim()
    // "Not open to special students or students with credit for ..." is two restrictions.
    text = SPECIAL_OR_CREDIT.replace(text, "$1. Not open to students with")
    var exclusions = emptyList<String>()
    // A restriction naming no course, such as "Not open to students with credit for an ECON course
    // numbered 301 or greater", is kept as printed.
    var restriction: Requisite? = null
    // One naming a course the grammar can't read, "who have taken Economics 464", stays unread.
    val notOpen =
      NOT_OPEN.find(text)?.takeIf {
        mentions(it.groupValues[1]).isNotEmpty() || !NAMED_COURSE.containsMatchIn(it.groupValues[1])
      }
    if (notOpen != null) {
      // "credit for E C E 739 prior to Fall 2024" excludes only that term's course, so it is kept
      // as printed. In "CNSR SCI 357 (or CNSR SCI 657 prior to Fall 2026)" 357 is still excluded.
      val clause = notOpen.groupValues[1]
      val untimed =
        clause.replace(PARENTHESIZED) { if (PRIOR.containsMatchIn(it.value)) "" else it.value }
      if (!PRIOR.containsMatchIn(untimed)) exclusions = mentions(untimed)
      if (exclusions.isEmpty() || untimed != clause) {
        restriction = Requisite.Audience(notOpen.value.trim().trimStart('.').trim().trimEnd('.'))
      }
      val after = text.substring(notOpen.range.last + 1)
      text = (text.substring(0, notOpen.range.first) + if (after.isNotEmpty()) ". $after" else "")
      text = text.trim().trimEnd('.')
    }
    // "A A E 101 (215 prior to Fall 2024)": the old number is an alternative, taken before then, as
    // is each of a list right after a course, "ASIALANG 104 (E ASIAN 104 or 320 prior to Summer
    // 2019)". A list after a connective, "and (COMP SCI 400 or 367 prior to Fall 2018)", is a group
    // whose term may be only its last course's, so the parser reads it as printed.
    text =
      PRIOR_ALTERNATIVE.replace(text) { match ->
        val numbers = Regex("""\d{1,3}""").findAll(match.groupValues[2]).toList()
        val afterCourse = match.range.first > 0 && text[match.range.first - 1].isDigit()
        if (numbers.size > 1 && !afterCourse) return@replace match.value
        val term = match.groupValues[3]
        val subject = match.groupValues[1].uppercase()
        numbers.joinToString("") {
          val code = if (it.range.first == 0) subject + it.value else it.value
          " or $code prior to $term"
        }
      }
    val restrictions = listOfNotNull(restriction).toMutableList()
    text = liftRestrictions(text, restrictions)
    if (text.isEmpty() && restrictions.isNotEmpty()) {
      val tree = if (restrictions.size == 1) restrictions.single() else Requisite.All(restrictions)
      return ParsedRequisite(tree, exclusions, ParseStatus.FULL, emptyList())
    }
    if (text.isEmpty()) return ParsedRequisite(null, exclusions, ParseStatus.NONE, emptyList())
    if (text.equals("none", ignoreCase = true)) {
      return ParsedRequisite(Requisite.None, exclusions, ParseStatus.NONE, emptyList())
    }
    // "MATH 234. Or consent of instructor" goes on with the sentence before it.
    text = text.replace(SENTENCE_OR, ", or ")
    val trees =
      SENTENCE_BREAK.split(text)
        .filter { it.isNotBlank() }
        .map { sentence ->
          val parser = TreeParser(tokenize(sentence))
          var tree = parser.expression()
          // A stray ")" ends the expression early; AND whatever follows it.
          while (parser.index < parser.tokens.size) {
            parser.index++
            if (parser.index < parser.tokens.size)
              tree = combine(Op.AND, listOf(tree, parser.expression()))
          }
          tree
        }
    val sentences = trees + restrictions
    val tree =
      normalize(if (sentences.size == 1) sentences.single() else combine(Op.AND, sentences))
    if (doubtful) {
      val printed = raw.replace(WHITESPACE, " ").trim()
      val whole = Requisite.Unparsed(printed, mentions(text))
      return ParsedRequisite(whole, exclusions, ParseStatus.UNPARSED, listOf(printed))
    }
    val unparsed = tree.walk().filterIsInstance<Requisite.Unparsed>().map { it.text }.toList()
    val parsedAny =
      tree.walk().any {
        it !is Requisite.Unparsed && it !is Requisite.All && it !is Requisite.AnyOf
      }
    val status =
      when {
        unparsed.isEmpty() -> ParseStatus.FULL
        parsedAny -> ParseStatus.PARTIAL
        else -> ParseStatus.UNPARSED
      }
    return ParsedRequisite(tree, exclusions, status, unparsed)
  }

  /**
   * Moves each clause that keeps students out, such as "no concurrent enrollment with GEN BUS 110"
   * after a semicolon, from [text] to [into] as printed, since it applies whatever the clauses
   * beside it say: "A; no concurrent enrollment with B" is A and the restriction, not A or it.
   */
  private fun liftRestrictions(text: String, into: MutableList<Requisite>): String {
    var rest = text
    while (true) {
      val match = RESTRICTION.find(rest) ?: return rest
      val clauseStart = match.groups[1]!!.range.first
      val program = PROGRAM.matchAt(rest, match.range.last + 1)
      val end =
        when {
          match.groups[2] != null -> program?.let { programEnd(rest, it.range.last + 1) }
          else -> CLAUSE_END.find(rest, match.range.last + 1)?.range?.first ?: rest.length
        } ?: return rest
      val after = rest.substring(end).trim().trimStart('.', ';', ',').trim()
      // "..., or consent of instructor" goes on with an alternative, so the restriction is read
      // where it stands.
      if (Regex("""^(?:or|and)\b""", RegexOption.IGNORE_CASE).containsMatchIn(after)) return rest
      into += Requisite.Audience(rest.substring(clauseStart, end).trim().trimEnd('.'))
      val before = rest.substring(0, match.range.first).trim()
      rest = listOf(before, after).filter { it.isNotEmpty() }.joinToString(". ")
    }
  }

  internal enum class Kind {
    REF,
    NUM,
    ATOM,
    CONC,
    /** "(or concurrent enrollment in X)" after X: X may be taken at the same time. */
    CONC_OK,
    PLACE,
    GRADE,
    TERM,
    LP,
    RP,
    COMMA,
    AND,
    OR,
    UNK,
  }

  internal data class Token(
    val kind: Kind,
    val text: String,
    val atom: Requisite? = null,
    val subjects: List<String> = emptyList(),
    val number: String = "",
    /** A number printed without its subject. */
    val isBare: Boolean = false,
    val concurrentOk: Boolean = false,
  )

  internal fun tokenize(text: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var pos = 0
    loop@ while (pos < text.length) {
      val c = text[pos]
      val concurrentOk = if (c == '(') CONCURRENT_OK.matchAt(text, pos) else null
      if (concurrentOk != null) {
        val named = concurrentOk.groupValues[1].trim()
        val target = refPattern.matchEntire(named)
        tokens +=
          when {
            named.isEmpty() -> Token(Kind.CONC_OK, concurrentOk.value)
            target == null -> Token(Kind.UNK, concurrentOk.value)
            else ->
              Token(
                Kind.CONC_OK,
                concurrentOk.value,
                subjects = target.groupValues[1].split("/").map { it.trim() },
                number = target.groupValues[2],
              )
          }
        pos = concurrentOk.range.last + 1
        continue
      }
      when {
        c.isWhitespace() || c == '.' -> {
          pos++
          continue@loop
        }
        c == '(' -> tokens += Token(Kind.LP, "(")
        c == ')' -> tokens += Token(Kind.RP, ")")
        c == ',' -> tokens += Token(Kind.COMMA, ",")
        c == ';' -> {
          // UW writes ";" between alternatives: "A and B; graduate standing; or declared in C".
          tokens += Token(Kind.COMMA, ";")
          // With no "or" or "and" after a later ";", the text doesn't say which these are.
          val rest = text.substring(pos)
          val closing = SEMICOLON_WORD.find(rest)
          if (closing != null && closing.range.first > 0 && closing.value.endsWith("and", true))
            doubtful = true
          if (rest.trim() != ";" && !SEMICOLON_WORD.containsMatchIn(rest)) doubtful = true
          // "EMA 202; MATH 234; or consent of instructor" lists what is needed, not alternatives.
          if (
            SEMICOLON_WORD.matchAt(rest, 0) == null &&
              refPattern.containsMatchIn(rest) &&
              SEMICOLON_WORD.containsMatchIn(rest)
          ) {
            doubtful = true
          }
          if (Regex("""\s*(or|and)\b""", RegexOption.IGNORE_CASE).matchAt(text, pos + 1) == null) {
            tokens += Token(Kind.OR, ";")
          }
        }
      }
      if (c == '(' || c == ')' || c == ',' || c == ';') {
        pos++
        continue
      }
      val boundary = pos == 0 || !text[pos - 1].isLetterOrDigit()
      if (boundary && text.regionMatches(pos, "and/or", 0, 6, ignoreCase = true)) {
        tokens += Token(Kind.OR, "and/or")
        pos += 6
        continue
      }
      val connective = CONNECTIVE.matchAt(text, pos)
      if (connective != null && boundary) {
        val kind =
          if (connective.groupValues[1].equals("and", ignoreCase = true)) Kind.AND else Kind.OR
        tokens += Token(kind, connective.value)
        pos = connective.range.last + 1
        continue
      }
      // "Completion of CNSR SCI 275" starting a clause is the course itself.
      val completion = COMPLETION_OF.matchAt(text, pos)
      if (
        completion != null &&
          boundary &&
          (tokens.lastOrNull()?.kind ?: Kind.COMMA) in CLAUSE_BREAKS &&
          (refPattern.matchAt(text, completion.range.last + 1) != null ||
            CREDITS.matchAt(text, completion.range.last + 1) != null)
      ) {
        pos = completion.range.last + 1
        continue
      }
      val phrase = phrase(text, pos)
      if (phrase != null) {
        phrase.first?.let { tokens += it }
        pos = phrase.second
        continue
      }
      val ref = refPattern.matchAt(text, pos)
      if (ref != null) {
        val subjects = ref.groupValues[1].split("/").map { it.trim() }
        tokens += Token(Kind.REF, ref.value, subjects = subjects, number = ref.groupValues[2])
        pos = ref.range.last + 1
        continue
      }
      val number = numberPattern.matchAt(text, pos)
      if (number != null) {
        tokens += Token(Kind.NUM, number.value, number = number.groupValues[1])
        pos = number.range.last + 1
        continue
      }
      val word = WORD.matchAt(text, pos)?.value ?: text[pos].toString()
      val last = tokens.lastOrNull()
      if (last != null && last.kind == Kind.UNK) {
        tokens[tokens.size - 1] = last.copy(text = last.text + " " + word)
      } else {
        tokens += Token(Kind.UNK, word)
      }
      pos += word.length
    }
    return markConcurrent(carrySubjects(tokens))
  }

  /**
   * Gives a bare number the subject of the course before it. An old number, "NURSING 605 (or PHM
   * PRAC 605 prior to Fall 2026), 811", lends its subject only to old numbers beside it.
   */
  private fun carrySubjects(tokens: List<Token>): List<Token> {
    var current: List<String>? = null
    var old: List<String>? = null
    // The subject each open parenthesis was read under, to notice one changed inside it.
    val outer = ArrayDeque<List<String>?>()
    var changedInGroup = false
    return tokens.mapIndexed { i, token ->
      val isOld = tokens.getOrNull(i + 1)?.kind == Kind.TERM
      when (token.kind) {
        Kind.LP -> token.also { outer.addLast(current) }
        Kind.RP ->
          token.also {
            val before = outer.removeLastOrNull()
            if (before != null && before != current) changedInGroup = true
          }
        Kind.REF -> {
          if (isOld) old = token.subjects
          if (!isOld || current == null) {
            current = token.subjects
            changedInGroup = false
          }
          if (!isOld) old = null
          token
        }
        Kind.NUM -> {
          val subjects = if (isOld) old ?: current else current
          if (subjects == null) {
            token.copy(kind = Kind.UNK)
          } else {
            // In "(222 and COMP SCI 240), (222 and 320)" the subject of 320 isn't clear.
            if (changedInGroup && !(isOld && old != null)) doubtful = true
            token.copy(kind = Kind.REF, subjects = subjects, isBare = true)
          }
        }
        else -> token
      }
    }
  }

  /**
   * Reads each "or concurrent enrollment" that follows the courses it covers by marking those
   * courses, so the tree has one node for a course that may be taken before or alongside.
   */
  private fun markConcurrent(input: List<Token>): List<Token> {
    val out = mutableListOf<Token>()
    var i = 0
    while (i < input.size) {
      val token = input[i]
      val run = if (token.kind == Kind.CONC) courseRun(input, i + 1) else emptyList()
      if (run.isNotEmpty() && !closedByOr(input, run)) doubtful = true
      if (token.kind != Kind.CONC || (out.lastOrNull()?.kind != Kind.OR && run.size < 2)) {
        out += token
        i++
        continue
      }
      val end = if (run.isEmpty()) i + 1 else run.last() + 1
      val before = out.dropLastWhile { it.kind == Kind.OR || it.kind == Kind.COMMA }
      val afterComma = out.getOrNull(out.size - 2)?.kind == Kind.COMMA
      val covered =
        if (out.lastOrNull()?.kind != Kind.OR) emptyList()
        else if (run.isEmpty()) coveredByBare(before, afterComma, input.getOrNull(end))
        else coveredByName(before, run.map { input[it] })
      if (covered.isEmpty()) {
        out += token
        i++
        if (run.size > 1) {
          // "concurrent enrollment in A, 102, or 103" allows any of them at the same time.
          out += Token(Kind.LP, "(")
          out += input.subList(run.first(), end)
          out += Token(Kind.RP, ")")
          i = end
        }
        continue
      }
      while (out.size > before.size) out.removeAt(out.size - 1)
      for (k in covered) out[k] = out[k].copy(concurrentOk = true)
      // "A, B, or concurrent enrollment in B" loses the "or" that closed its list.
      val closedList = run.isNotEmpty() || covered.size > 1
      if (
        closedList &&
          input.getOrNull(end)?.kind.let { it == null || it == Kind.RP } &&
          out.last().kind == Kind.REF &&
          out.getOrNull(out.size - 2)?.kind == Kind.COMMA
      ) {
        out.add(out.size - 1, Token(Kind.OR, "or"))
        // "A and B, 102, or concurrent enrollment in 102" may be A with either course.
        val list = out.takeLastWhile { it.kind != Kind.LP }
        if (list.any { it.kind == Kind.AND }) doubtful = true
      } else if (closedList && before.size > 2 && before[before.size - 2].kind == Kind.COMMA) {
        // "A, B, or concurrent enrollment in B, and C" has lost the word its list needs.
        doubtful = true
      }
      i = end
    }
    return out
  }

  /** The courses of "A, 102, or 103" from [start]: a course, then bare numbers in its list. */
  private fun courseRun(tokens: List<Token>, start: Int): List<Int> {
    if (tokens.getOrNull(start)?.kind != Kind.REF) return emptyList()
    val run = mutableListOf(start)
    while (true) {
      var next = run.last() + 1
      while (tokens.getOrNull(next)?.kind.let { it == Kind.COMMA || it == Kind.OR }) next++
      if (next == run.last() + 1 || tokens.getOrNull(next)?.isBare != true) return run
      // "505 or concurrent enrollment in 505, or 705 or concurrent enrollment in 705" are two.
      if (
        tokens.getOrNull(next + 1)?.kind == Kind.OR && tokens.getOrNull(next + 2)?.kind == Kind.CONC
      )
        return run
      run += next
    }
  }

  /** Whether a [run] of courses is one course or a list joined by "or" and nothing after it. */
  private fun closedByOr(tokens: List<Token>, run: List<Int>): Boolean {
    val next = tokens.drop(run.last() + 1).dropWhile { it.kind == Kind.COMMA }.take(2)
    if (next.size == 2 && next[0].kind == Kind.AND && next[1].isBare) return false
    return run.size == 1 || tokens[run.last() - 1].kind == Kind.OR
  }

  /** In "A, B, or concurrent enrollment in B", the places in [before] of the courses [named]. */
  private fun coveredByName(before: List<Token>, named: List<Token>): List<Int> {
    if (before.lastOrNull()?.kind != Kind.REF && before.lastOrNull()?.kind != Kind.RP)
      return emptyList()
    val places = mutableMapOf<String, Int>()
    for (k in before.indices.reversed()) {
      val token = before[k]
      if (token.kind == Kind.REF) places.putIfAbsent(codeOf(token), k)
      else if (token.kind !in LIST_KINDS) break
    }
    return named.map { places[codeOf(it)] ?: return emptyList() }
  }

  /**
   * The courses a bare "or concurrent enrollment" covers: the course or "A or B" just before it, or
   * the whole list when it closes one, "A, B, C, or concurrent enrollment".
   */
  private fun coveredByBare(before: List<Token>, afterComma: Boolean, next: Token?): List<Int> {
    if (before.lastOrNull()?.kind != Kind.REF) return emptyList()
    val covered = mutableListOf(before.size - 1)
    var k = before.size - 2
    while (k > 0 && before[k].kind == Kind.OR && before[k - 1].kind == Kind.REF) {
      covered += k - 1
      k -= 2
    }
    val connector = before.getOrNull(k)?.kind
    val closesList =
      connector == Kind.COMMA ||
        (connector == Kind.OR || connector == Kind.AND && afterComma) &&
          before.getOrNull(k - 1)?.kind == Kind.COMMA
    if (!closesList) {
      // "A and B, or concurrent enrollment" may cover both, as may "A, B, and C or concurrent
      // enrollment".
      if (connector == Kind.AND) {
        val listed = before.getOrNull(k - 1)?.kind == Kind.COMMA
        val longList =
          before.getOrNull(k - 2)?.isBare == true ||
            before.getOrNull(k - 3)?.kind == Kind.COMMA && before.getOrNull(k - 2)?.kind == Kind.REF
        if (afterComma || listed && longList) doubtful = true
      }
      return covered
    }
    if (!afterComma && connector == Kind.COMMA) {
      // "Declared in A, B or concurrent enrollment" is about B alone.
      val earlier = before.getOrNull(k - 1)
      if (earlier?.kind != Kind.REF || earlier.concurrentOk) return covered
      // "A, B or concurrent enrollment" is about both when it ends there, and unclear in a longer
      // list.
      if (next != null && next.kind != Kind.RP) doubtful = true
    }
    while (k >= 0 && before[k].kind != Kind.LP) {
      // "A and B, C, or concurrent enrollment" may be A with either course.
      if (before[k].kind == Kind.TERM || before[k].kind == Kind.AND) doubtful = true
      if (before[k].kind == Kind.REF) covered += k
      else if (before[k].kind != Kind.AND && before[k].kind !in LIST_KINDS) return emptyList()
      k--
    }
    return covered
  }

  private fun codeOf(token: Token) = canonical(token.subjects, token.number)

  /**
   * Matches a phrase at [pos]: the token it makes (null for one that only qualifies) and its end.
   */
  private fun phrase(text: String, pos: Int): Pair<Token?, Int>? {
    NONE_WORD.matchAt(text, pos)?.let {
      return Token(Kind.ATOM, it.value, Requisite.None) to it.range.last + 1
    }
    GENED.matchAt(text, pos)?.let {
      val code =
        if (it.groupValues[1].isNotEmpty()) "QR-${it.groupValues[2].uppercase()}"
        else "COMM-${it.groupValues[4].uppercase()}"
      return Token(Kind.ATOM, it.value, Requisite.GenEd(code)) to it.range.last + 1
    }
    STANDING.matchAt(text, pos)?.let { match ->
      val levels =
        STANDING_LEVEL.findAll(match.groupValues[1])
          .map { canonicalLevel(it.value.lowercase()) }
          .toList()
      val atom = Requisite.Standing(levels, match.groupValues[2].isNotEmpty())
      return Token(Kind.ATOM, match.value, atom) to match.range.last + 1
    }
    CONSENT.matchAt(text, pos)?.let {
      val of = it.groupValues[1].ifEmpty { it.groupValues[2] }.lowercase()
      return Token(Kind.ATOM, it.value, Requisite.Consent(of)) to it.range.last + 1
    }
    CONCURRENT.matchAt(text, pos)?.let {
      return Token(Kind.CONC, it.value) to it.range.last + 1
    }
    PLACEMENT.matchAt(text, pos)?.let {
      return Token(Kind.PLACE, it.value) to it.range.last + 1
    }
    // "Not open to students declared in Art BS or Art BFA" keeps students out, so it is shown as
    // printed rather than read as a program to be declared in.
    NOT_OPEN_TO_STUDENTS.matchAt(text, pos)?.let { lead ->
      val program = PROGRAM.matchAt(text, lead.range.last + 1) ?: return@let
      val end = programEnd(text, program.range.last + 1)
      val printed = text.substring(pos, end).trim()
      return Token(Kind.ATOM, printed, Requisite.Audience(printed)) to end
    }
    PROGRAM.matchAt(text, pos)?.let { match ->
      val start = match.range.last + 1
      val end = programEnd(text, start)
      val name = text.substring(start, end).trim().replace(LEADING_ARTICLE, "")
      val names = mutableListOf<String>()
      // A name's own commas aren't separators.
      val joined =
        JOINED_NAME.replace(name) {
          it.value.replace(',', NAME_COMMA).replace(" or ", NAME_OR)
        }
      val parts =
        PROGRAM_SPLIT.split(joined).map {
          it.trim().replace(NAME_COMMA, ',').replace(NAME_OR, " or ")
        }
      // Each part's separator before it: "Communication Arts MA or PhD" keeps its "or".
      val separators = listOf("") + PROGRAM_SPLIT.findAll(joined).map { it.value }
      for ((part, separator) in parts.zip(separators).filter { (part, _) -> part.isNotEmpty() }) {
        if (names.isNotEmpty() && DEGREE_SUFFIX.matches(part)) {
          names[names.size - 1] += separator.replace(Regex("\\s+"), " ").trimEnd() + " " + part
        } else {
          names += part
        }
      }
      val verb = match.groupValues[1].lowercase().let { if (it == "decl in") "declared in" else it }
      val atom = Requisite.Program(verb, names)
      // "declared in A with senior standing" is two conditions.
      if (WITH_CONDITION.containsMatchIn(name) || numberPattern.containsMatchIn(name))
        doubtful = true
      if (names.size > 1 && CLOSING_OR.containsMatchIn(name)) commaOrPrograms += atom
      return Token(Kind.ATOM, text.substring(pos, end), atom) to end
    }
    AUDIENCE.matchAt(text, pos)?.let {
      return Token(Kind.ATOM, it.value, Requisite.Audience(it.value)) to it.range.last + 1
    }
    ONE_OF.matchAt(text, pos)?.let {
      // "one of: (A, B, or C)" is the same OR; "two of" can't be expressed.
      val token = if (it.value.lowercase().startsWith("one")) null else Token(Kind.UNK, it.value)
      return token to it.range.last + 1
    }
    CREDITS.matchAt(text, pos)?.let {
      val subjects = it.groupValues[2].split(Regex(SUBJECT_LIST_SEPARATOR))
      val atom = Requisite.Credits(it.groupValues[1].toInt(), it.groupValues[2], subjects)
      return Token(Kind.ATOM, it.value, atom) to it.range.last + 1
    }
    GRADE.matchAt(text, pos)?.let {
      return Token(Kind.GRADE, it.groupValues[1].uppercase()) to it.range.last + 1
    }
    EQUIVALENT.matchAt(text, pos)?.let {
      return Token(Kind.ATOM, it.value, Requisite.Equivalent) to it.range.last + 1
    }
    // A term qualifier on the course before it.
    PRIOR.matchAt(text, pos)?.let {
      val term = it.groupValues[1].replaceFirstChar { c -> c.uppercase() } + " " + it.groupValues[2]
      return Token(Kind.TERM, term) to it.range.last + 1
    }
    return null
  }

  /** Does [rest] start something other than more of a program's name? */
  private fun startsClause(rest: String): Boolean {
    val trimmed = rest.replace(Regex("""^(?:the|an?)\s+(?=[A-Z])"""), "")
    // "Declared in Anthropology MA, PHD, or doctoral minor" names one more degree of the program.
    if (DOCTORAL_MINOR.matchAt(trimmed, 0) != null) return false
    if (trimmed.isEmpty() || !trimmed[0].isUpperCase()) return true
    if (CLAUSE_PHRASES.any { it.matchAt(trimmed, 0) != null }) return true
    if (refPattern.matchAt(trimmed, 0) != null) return true
    return CLAUSE_STARTS.any { trimmed.lowercase().startsWith(it) }
  }

  /**
   * A program name runs to a parenthesis with digits, a semicolon, a sentence end or the end of the
   * text. A comma, "and" or "or" ends it only when what follows isn't more program names, so
   * "Declared in Music: Education BM, Music: Performance BM, or Music BA" is one list.
   */
  private fun programEnd(text: String, start: Int): Int {
    var i = start
    while (i < text.length) {
      val c = text[i]
      if (c == '(') {
        val close = text.indexOf(')', i)
        if (close > 0 && !text.substring(i, close).any { it.isDigit() }) {
          i = close + 1
          continue
        }
        return i
      }
      if (c == ')' || c == ';' || c == '[' || c == ']') return i
      if (
        c == '.' &&
          (i + 1 == text.length || text[i + 1] == ' ') &&
          !Regex("""(?:^|[\s.])[A-Za-z]$""").containsMatchIn(text.substring(maxOf(0, i - 2), i))
      ) {
        return i
      }
      val separator = PROGRAM_SEPARATOR.matchAt(text, i)
      if (separator != null && (c == ',' || separator.groupValues[1].isNotEmpty())) {
        if (startsClause(text.substring(separator.range.last + 1))) return i
        i = separator.range.last + 1
        continue
      }
      i++
    }
    return text.length
  }

  private enum class Op {
    AND,
    OR,
  }

  private data class Separator(val op: Op?, val comma: Boolean)

  internal inner class TreeParser(val tokens: List<Token>) {
    var index = 0

    private fun peek(offset: Int = 0): Token? = tokens.getOrNull(index + offset)

    fun expression(): Requisite {
      val groupStart = index
      val operands = mutableListOf(operand())
      val separators = mutableListOf<Separator>()
      while (true) {
        var token = peek() ?: break
        if (token.kind == Kind.RP) break
        if (token.kind == Kind.TERM) {
          index++
          // "(POLI SCI 106 or 186 taken prior to Fall 2017)" may be about both.
          val group = tokens.subList(groupStart, index - 1)
          val alone = peek().let { it == null || it.kind == Kind.RP }
          val oneSubject = group.count { it.kind == Kind.REF && !it.isBare } == 1
          val pair = group.takeLast(3)
          val closePair =
            pair.size == 3 && pair[0].kind == Kind.REF && pair[1].kind == Kind.OR && pair[2].isBare
          if (
            groupStart > 0 &&
              group.size > 1 &&
              (closePair || alone && oneSubject && group.all { it.kind in RUN_KINDS })
          ) {
            doubtful = true
          }
          operands[operands.size - 1] =
            beforeTerm(operands.last(), token.text).also {
              if (it is Requisite.Course) priorAlternatives += it
            }
          continue
        }
        if (token.kind == Kind.CONC_OK) {
          index++
          operands[operands.size - 1] = concurrentOk(operands.last(), token)
          continue
        }
        var comma = false
        if (token.kind == Kind.COMMA) {
          comma = true
          index++
          token = peek() ?: break
          if (token.kind == Kind.RP) break
        }
        var op: Op? = null
        if (token.kind == Kind.AND || token.kind == Kind.OR) {
          op = if (token.kind == Kind.AND) Op.AND else Op.OR
          index++
          token = peek() ?: break
          if (token.kind == Kind.RP) break
        }
        if (!comma && op == null) {
          // Operands side by side, such as "knowledge of ... COMP SCI 577", read as one phrase.
          operands[operands.size - 1] = juxtapose(operands.last(), operand())
          continue
        }
        // "(PHYSICS 201 and 202) or concurrent enrollment" may be about both.
        if (
          op == Op.OR &&
            token.kind == Kind.CONC &&
            peek(1)?.kind != Kind.REF &&
            operands.last() is Requisite.All &&
            operands.last() in grouped
        ) {
          doubtful = true
        }
        separators += Separator(op, comma)
        operands += operand()
      }
      return resolve(operands, separators)
    }

    fun operand(): Requisite {
      val token = peek() ?: return Requisite.Unparsed("", emptyList())
      index++
      return when (token.kind) {
        Kind.LP ->
          expression().also {
            if (peek()?.kind == Kind.RP) index++
            grouped += it
          }
        Kind.REF -> course(token)
        Kind.ATOM -> token.atom ?: Requisite.Unparsed(token.text, emptyList())
        Kind.CONC -> concurrent()
        Kind.PLACE -> placement()
        Kind.GRADE -> {
          val next = operand()
          // "grade of C in A and B" may be about both.
          val following = tokens.drop(index).firstOrNull { it.kind !in CONNECTIVES }
          if (
            next is Requisite.Course && (peek(1)?.kind == Kind.REF || following?.isBare == true)
          ) {
            doubtful = true
          }
          withMinGrade(next, token.text)
            ?: juxtapose(
              Requisite.Unparsed("a grade of ${token.text} or better in", emptyList()),
              next,
            )
        }
        Kind.TERM -> Requisite.Unparsed("prior to ${token.text}", emptyList())
        Kind.CONC_OK -> Requisite.Unparsed(token.text, emptyList())
        Kind.AND,
        Kind.OR,
        Kind.COMMA -> operand()
        Kind.RP -> Requisite.Unparsed(")", emptyList())
        Kind.UNK,
        Kind.NUM -> Requisite.Unparsed(token.text, emptyList())
      }
    }

    /**
     * [node] with [grade] as each course's minimum, for a course or a group of only courses, such
     * as "grade of C in (PSYCH 210, STAT 324, or STAT 340)", or null for anything else.
     */
    private fun withMinGrade(node: Requisite, grade: String): Requisite? =
      when (node) {
        is Requisite.Course -> node.copy(minGrade = grade)
        is Requisite.AnyOf ->
          node.args
            .map { withMinGrade(it, grade) }
            .takeIf { null !in it }
            ?.let { args ->
              Requisite.AnyOf(args.filterNotNull())
            }
        is Requisite.All ->
          node.args
            .map { withMinGrade(it, grade) }
            .takeIf { null !in it }
            ?.let { args ->
              Requisite.All(args.filterNotNull())
            }
        else -> null
      }

    /** [node] counted only before [term]: a course, or each course of the last AND under it. */
    private fun beforeTerm(node: Requisite, term: String): Requisite =
      when (node) {
        is Requisite.Course -> node.copy(beforeTerm = term)
        is Requisite.AnyOf ->
          Requisite.AnyOf(node.args.dropLast(1) + beforeTerm(node.args.last(), term))
        else -> juxtapose(node, Requisite.Unparsed("prior to $term", emptyList()))
      }

    /**
     * [node] marked as allowed at the same time, when it is the course "(or concurrent enrollment
     * in X)" names, or any course when it names none.
     */
    private fun concurrentOk(node: Requisite, token: Token): Requisite {
      val target = token.subjects.firstOrNull()?.let { canonical(it, token.number) }
      return if (node is Requisite.Course && (target == null || target == node.code)) {
        node.copy(concurrentOk = true)
      } else {
        juxtapose(node, Requisite.Unparsed(token.text, emptyList()))
      }
    }

    private fun course(token: Token): Requisite.Course =
      Requisite.Course(
          code = codeOf(token),
          printed = printedOf(token),
          concurrentOk = token.concurrentOk,
        )
        .also { if (token.isBare) bare += it }

    /** A bare number is under the one listing its code names, when it names one. */
    private fun printedOf(token: Token): String {
      val listing =
        token.subjects.firstOrNull { token.isBare && canonical(it, token.number) == codeOf(token) }
      return "${listing ?: token.subjects.joinToString("/")} ${token.number}"
    }

    private fun concurrent(): Requisite {
      val next = peek()
      if (next == null || (next.kind != Kind.REF && next.kind != Kind.LP)) {
        return Requisite.Concurrent(emptyList())
      }
      var target = operand()
      // "concurrent enrollment in A or B" takes the run of courses.
      while (peek()?.kind == Kind.OR && peek(1)?.kind == Kind.REF) {
        // "concurrent enrollment in A or MATH 222" may mean taking MATH 222 first.
        doubtful = true
        index++
        target = combine(Op.OR, listOf(target, operand()))
      }
      // "concurrent enrollment in A and CHEM 103", or in "A, CHEM 103, or ...", may be about both.
      if ((peek()?.kind == Kind.AND || peek()?.kind == Kind.COMMA) && peek(1)?.kind == Kind.REF) {
        doubtful = true
      }
      return Requisite.Concurrent(listOf(target))
    }

    private fun placement(): Requisite {
      val run = courseRun(tokens, index)
      if (run.isEmpty()) return Requisite.Placement(emptyList())
      // "placement into MATH 221, 222, or 234" doesn't say whether the numbers are placements or
      // courses, nor does "placement into SPANISH 226 or SPANISH 311".
      val next = tokens.drop(run.last() + 1)
      if (run.zipWithNext().any { (a, b) -> b - a > 2 }) doubtful = true
      if (next.firstOrNull()?.kind == Kind.OR && next.getOrNull(1)?.kind == Kind.REF)
        doubtful = true
      if (run.any { tokens[it].concurrentOk }) doubtful = true
      val targets = run.map { codeOf(tokens[it]) }
      index = run.last() + 1
      return Requisite.Placement(targets)
    }
  }

  /**
   * Whether the "and" at [k] joins one alternative of a list, as in "ZOOLOGY 101 and 102, BOTANY
   * 130, or BIOCORE 381".
   */
  private fun pairsInList(
    k: Int,
    operands: List<Requisite>,
    separators: List<Separator>,
  ): Boolean {
    val before = separators.getOrNull(k - 1)
    if (before?.op == Op.OR) return true
    if (before != null && !before.comma) return false
    val after = separators.getOrNull(k + 1) ?: return false
    // "PHYSICS 201, CHEM 103 and 104, or MATH 221" may or may not need PHYSICS 201 with the pair.
    if (before == Separator(null, true) && after == Separator(Op.OR, true)) doubtful = true
    val closing = separators.drop(k + 1).firstOrNull { it.op != null }?.op
    if (after != Separator(null, true) || closing != Op.OR) return false
    // "MATH 112 and 113, 114, or 171" could pair 112 with 113 or with any of them.
    if (operands[k + 2] in bare) doubtful = true
    return true
  }

  /** Groups a flat run of operands and separators into a tree. */
  private fun resolve(operands: List<Requisite>, separators: List<Separator>): Requisite {
    if (separators.isEmpty()) return operands.single()
    // "A or equivalent, B or equivalent" doesn't say whether both are needed.
    if (operands.count { it == Requisite.Equivalent } > 1) doubtful = true
    // 0. "MATH 217 or 221" binds tighter than a neighbouring "and": a bare number after a plain
    //    "or" is an alternative to the course before it, so "PHYSICS 103 and MATH 217 or 221" is
    //    103 and (217 or 221).
    if (separators.any { it.op == Op.AND }) {
      val ops = mutableListOf(operands[0])
      val seps = mutableListOf<Separator>()
      val tight = Collections.newSetFromMap(IdentityHashMap<Requisite, Boolean>())
      for ((k, pair) in separators.zip(operands.drop(1)).withIndex()) {
        val (separator, next) = pair
        val previous = ops.last()
        if (
          separator == Separator(Op.OR, false) &&
            next is Requisite.Course &&
            (next in bare || next in priorAlternatives) &&
            (previous is Requisite.Course || previous in tight)
        ) {
          val paired =
            separators.getOrNull(k - 1) == Separator(Op.AND, false) &&
              separators.getOrNull(k + 1) == Separator(Op.AND, false) &&
              operands.getOrNull(k + 2).let { it != null && it in bare }
          // "MATH 221 and 222 or 275 and 276" is likely two pairs.
          if (previous in bare && paired) doubtful = true
          // "PHYSICS 201, 207 or 247 and MATH 222" may be a list of three.
          if (
            previous in bare && next in bare && separators.getOrNull(k - 1) == Separator(null, true)
          )
            doubtful = true
          ops[ops.size - 1] = combine(Op.OR, listOf(previous, next)).also { tight += it }
        } else if (separator == Separator(Op.OR, false) && next in priorAlternatives) {
          // "GEOG 371 and graduate standing (or FW ECOL 371 prior to Summer 2026)" doesn't put the
          // old number beside the course it replaced.
          doubtful = true
          ops += next
          seps += separator
        } else if (
          // Likewise "or ZOOLOGY/BIOLOGY 101 and 102" is one alternative, unless the number is
          // itself the first of "274 or 284".
          separator == Separator(Op.AND, false) &&
            !(separators.getOrNull(k + 1) == Separator(Op.OR, false) &&
              operands.getOrNull(k + 2).let { it != null && it in bare }) &&
            next is Requisite.Course &&
            next in bare &&
            previous is Requisite.Course &&
            previous !in bare &&
            pairsInList(k, operands, separators)
        ) {
          ops[ops.size - 1] = combine(Op.AND, listOf(previous, next)).also { tight += it }
        } else {
          ops += next
          seps += separator
        }
      }
      if (ops.size < operands.size) return resolve(ops, seps)
    }
    // 1. Major separators: ", and" or ", or" that doesn't close a comma list.
    val major =
      separators.indices.filter { i ->
        val s = separators[i]
        s.comma && s.op != null && !(i > 0 && separators[i - 1] == Separator(null, true))
      }
    val mixedWords = separators.mapNotNull { it.op }.toSet().size > 1
    if (major.isNotEmpty() && (major.size < separators.size || mixedWords)) {
      for (op in listOf(Op.OR, Op.AND)) {
        val cuts = major.filter { separators[it].op == op }
        if (cuts.isEmpty()) continue
        val parts = mutableListOf<Requisite>()
        var start = 0
        for (cut in cuts) {
          parts += resolve(operands.subList(start, cut + 1), separators.subList(start, cut))
          start = cut + 1
        }
        parts +=
          resolve(
            operands.subList(start, operands.size),
            separators.subList(start, separators.size),
          )
        // "Junior standing and A, or B": the standing may go with B too.
        if (
          op == Op.OR &&
            parts.drop(1).any { it.hasCourse() } &&
            (parts.first() as? Requisite.All)?.args?.first()?.isStudentStatus() == true
        ) {
          doubtful = true
        }
        // "Declared in A, and KINES 314 or graduate standing": the standing may replace both.
        if (
          op == Op.AND &&
            parts.first() is Requisite.Program &&
            separators.last() == Separator(Op.OR, false) &&
            operands.last().let { it.isStudentStatus() && it !is Requisite.Consent }
        ) {
          doubtful = true
        }
        return combine(op, parts)
      }
    }
    // 2. Comma lists: a run of bare commas closed by a word takes that word.
    // "MATH 319 or 320, ZOOLOGY 470 or 570" may need one of each pair.
    val pairs = separators.indices.filter { separators[it] == Separator(Op.OR, false) }
    if (
      pairs.zipWithNext().any { (a, b) ->
        b == a + 2 &&
          separators[a + 1] == Separator(null, true) &&
          operands[b] is Requisite.Course &&
          operands[b] !in bare &&
          operands[a + 1] !in priorAlternatives &&
          operands[b + 1] !in priorAlternatives
      }
    ) {
      doubtful = true
    }
    val units = mutableListOf(operands[0])
    val words = mutableListOf<Separator>()
    var i = 0
    while (i < separators.size) {
      val op = separators[i].op
      if (op == null) {
        var j = i
        while (j < separators.size && separators[j].op == null) j++
        val closing =
          when {
            j < separators.size -> separators[j].op!!
            // "ACCT I S 302, declared in Accounting MSB, or the Exchange program": the program
            // list's own ", or" closes this one too.
            operands.last() in commaOrPrograms ->
              Op.OR.also {
                if ((operands.last() as Requisite.Program).names.size > 2) doubtful = true
              }
            else -> Op.AND
          }
        val end = minOf(j, separators.size - 1)
        var first = units.removeAt(units.size - 1)
        val rest = operands.subList(i + 1, end + 2)
        // "A and (B), graduate/professional standing, or member of Engineering Guest Students"
        // lists the AND of the courses beside other kinds of requirement: (A and B), standing, or
        // member. A list that goes on with courses stays the last operand's.
        val goesOnWithCourses = rest.any { it.hasCourse() }
        if (closing == Op.OR && !goesOnWithCourses) {
          while (words.lastOrNull() == Separator(Op.AND, false)) {
            words.removeAt(words.size - 1)
            first = combine(Op.AND, listOf(units.removeAt(units.size - 1), first))
          }
        }
        val members = listOf(first) + rest
        if (closing == Op.OR) {
          // "Sophomore standing, A or B" may need the standing with one of the courses.
          if (
            j < separators.size &&
              !separators[j].comma &&
              first.isStudentStatus() &&
              rest.all { it is Requisite.Course }
          )
            doubtful = true
          // "Satisfied QR-A and A, B, or graduate standing": the standing may replace both.
          val mixed = goesOnWithCourses && rest.any { it.isStudentStatus() }
          if (mixed && words.lastOrNull()?.op == Op.AND) doubtful = true
          // "A, (B or C), or graduate standing" has parentheses an "or" list wouldn't need.
          val groups = members.dropLast(1).filter { it in grouped && it is Requisite.AnyOf }
          if (groups.isNotEmpty() && members.count { it.hasCourse() } > 1) doubtful = true
        }
        units += combine(closing, members)
        // "A, B and C or D", with a course D, is written for both groupings too.
        if (
          closing == Op.AND &&
            j < separators.size &&
            separators.getOrNull(end + 1)?.op == Op.OR &&
            operands[end + 2].hasCourse()
        ) {
          doubtful = true
        }
        // "A, B, and declared in C or graduate standing": the standing may replace only the
        // program.
        if (
          closing == Op.AND &&
            j < separators.size &&
            separators.getOrNull(end + 1) == Separator(Op.OR, false) &&
            !operands[end + 1].hasCourse() &&
            operands[end + 2].let { it.isStudentStatus() && it !is Requisite.Consent }
        ) {
          doubtful = true
        }
        // "A, B, or C and D" could be any of the three with D, or C with D.
        if (closing == Op.OR && separators.getOrNull(end + 1) == Separator(Op.AND, false))
          doubtful = true
        // A list left open is read as "and" only for a condition beside courses or conditions.
        if (closing == Op.AND && j == separators.size && goesOnWithCourses) doubtful = true
        // "MATH 221 or MATH 222, CHEM 103, and PHYSICS 201" is likely (221 or 222) and the rest.
        if (closing == Op.AND && words.any { it.op == Op.OR }) doubtful = true
        // "Senior standing, declared in A, and B, C, or D" nests one list in another.
        if (
          closing == Op.AND &&
            separators.getOrNull(end + 1) == Separator(null, true) &&
            operands.drop(end + 2).any { it.hasCourse() }
        ) {
          doubtful = true
        }
        i = end + 1
        continue
      }
      words += separators[i]
      units += operands[i + 1]
      i++
    }
    // 3. Left to right, which is how UW writes courses: "A or B and C" is (A or B) and C. Among
    // conditions, "graduate standing or junior standing and satisfied QR-B" could be either, as
    // could "RP SE 300 and declared in A or classified as B".
    val firstOr = words.indexOfFirst { it.op == Op.OR }
    val firstAnd = words.indexOfFirst { it.op == Op.AND }
    if (firstOr >= 0 && firstAnd >= 0) {
      // Only "A and B or graduate standing" reads one way: UW writes "A or B and C" and "A and B
      // or C" for both groupings.
      val alternatives = units.drop(firstOr + 1)
      if (firstOr < firstAnd || !alternatives.all { it.isStudentStatus() }) doubtful = true
      if (!units[firstOr].hasCourse() && alternatives.first() !is Requisite.Consent) doubtful = true
    }
    if (units.any { it == Requisite.Equivalent } && (firstAnd >= 0 || units.size < operands.size)) {
      doubtful = true
    }
    var tree = units[0]
    for ((word, unit) in words.zip(units.drop(1))) tree = combine(word.op!!, listOf(tree, unit))
    return tree
  }

  private fun Requisite.isStudentStatus() =
    this is Requisite.Consent ||
      this is Requisite.Standing ||
      this is Requisite.Program ||
      this is Requisite.Audience

  private fun Requisite.hasCourse() = walk().any { it is Requisite.Course }

  private fun combine(op: Op, args: List<Requisite>): Requisite {
    val flat = args.flatMap { arg ->
      when {
        op == Op.AND && arg is Requisite.All -> arg.args
        op == Op.OR && arg is Requisite.AnyOf -> arg.args
        else -> listOf(arg)
      }
    }
    return when {
      flat.size == 1 -> flat.single()
      op == Op.AND -> Requisite.All(flat)
      else -> Requisite.AnyOf(flat)
    }
  }

  private fun textOf(node: Requisite): String =
    when (node) {
      is Requisite.Unparsed -> node.text
      is Requisite.Course -> node.printed
      is Requisite.All -> node.args.joinToString(" and ") { textOf(it) }
      is Requisite.AnyOf -> node.args.joinToString(" or ") { textOf(it) }
      else -> node.render()
    }

  private fun juxtapose(a: Requisite, b: Requisite): Requisite {
    val mentions =
      (listOf(a, b).flatMap { node ->
          node.walk().filterIsInstance<Requisite.Course>().map { it.code }
        } + listOf(a, b).flatMap { (it as? Requisite.Unparsed)?.mentions ?: emptyList() })
        .distinct()
    return Requisite.Unparsed("${textOf(a)} ${textOf(b)}".trim(), mentions)
  }

  /** OR(A, concurrent enrollment) becomes A marked concurrent_ok, then flattens. */
  private fun normalize(node: Requisite): Requisite =
    when (node) {
      is Requisite.All -> combine(Op.AND, node.args.map { normalize(it) })
      is Requisite.Concurrent -> Requisite.Concurrent(node.args.map { normalize(it) })
      is Requisite.AnyOf -> {
        val args = node.args.map { normalize(it) }
        val bare = args.filter { it is Requisite.Concurrent && it.args.isEmpty() }
        if (bare.isEmpty()) {
          combine(Op.OR, mergeConcurrent(args))
        } else {
          val rest = args.filter { !(it is Requisite.Concurrent && it.args.isEmpty()) }
          if (rest.isEmpty()) Requisite.Concurrent(emptyList())
          else combine(Op.OR, rest.map { markLastConcurrentOk(it) })
        }
      }
      else -> node
    }

  /** "A, concurrent enrollment in A, or B" is A, which may be taken at the same time, or B. */
  private fun mergeConcurrent(args: List<Requisite>): List<Requisite> {
    val alongside =
      args.filterIsInstance<Requisite.Concurrent>().mapNotNull {
        (it.args.singleOrNull() as? Requisite.Course)?.code
      }
    val merged =
      alongside.intersect(args.filterIsInstance<Requisite.Course>().map { it.code }.toSet())
    return args.mapNotNull { arg ->
      when {
        arg is Requisite.Course && arg.code in merged -> arg.copy(concurrentOk = true)
        arg is Requisite.Concurrent &&
          (arg.args.singleOrNull() as? Requisite.Course)?.code in merged -> null
        else -> arg
      }
    }
  }

  /**
   * In "(A or B) and C or concurrent enrollment", the concurrent option belongs to C, the course
   * just before it, so only an AND's last operand is marked.
   */
  private fun markLastConcurrentOk(node: Requisite): Requisite =
    if (node is Requisite.All)
      Requisite.All(node.args.dropLast(1) + markConcurrentOk(node.args.last()))
    else markConcurrentOk(node)

  private fun markConcurrentOk(node: Requisite): Requisite =
    when (node) {
      is Requisite.Course -> node.copy(concurrentOk = true)
      is Requisite.All -> Requisite.All(node.args.map { markConcurrentOk(it) })
      is Requisite.AnyOf -> Requisite.AnyOf(node.args.map { markConcurrentOk(it) })
      is Requisite.Concurrent -> Requisite.Concurrent(node.args.map { markConcurrentOk(it) })
      // "Satisfied Communications A or concurrent enrollment" has no course to mark.
      is Requisite.GenEd -> node.also { doubtful = true }
      else -> node
    }

  private companion object {
    const val GENERIC_SUBJECT = """[A-Z][A-Z&\-]*(?: [A-Z&\-]+)*"""
    const val STANDING_WORDS =
      "(?:graduate/professional|grad/prof(?:essional|snl)?|graduate|professional|senior|junior|" +
        "sophomore|first[- ]year|freshman|special student)"
    val I = RegexOption.IGNORE_CASE
    val WHITESPACE = Regex("""\s+""")
    val WORD = Regex("""[^\s,();]+""")
    val CONNECTIVE = Regex("""(and|or)\b""", I)
    val NONE_WORD = Regex("""none\b""", I)
    val GENED =
      Regex(
        """satisfied\s+(?:the\s+)?(?:(quantitative reasoning|QR)\s*(?:\(QR\))?\s*-?\s*([AB])|""" +
          """(communications?|comm)\s*(?:\(comm\))?\s*-?\s*([AB]))(?:\s+requirement)?""",
        I,
      )
    val STANDING =
      Regex(
        """($STANDING_WORDS(?:(?:\s*,\s*(?:or\s+)?|\s+or\s+)$STANDING_WORDS)*)""" +
          """\s+(?:student\s+)?standing(\s+only)?""",
        I,
      )
    val STANDING_LEVEL = Regex(STANDING_WORDS, I)
    val CONSENT =
      Regex(
        """(?:consent of (?:the\s+)?(instructor|department|program|advisor)|(instructor|department) consent)""",
        I,
      )
    val CONCURRENT =
      Regex(
        """(?:concurrent enrollment|concurrently enrolled|concurrent registration|""" +
          """concur enroll(?:ment)?\b)(?:\s+in)?""",
        I,
      )
    val CONCURRENT_OK = Regex("""\(\s*or concurrent enrollment(?:\s+in\s+([^()]*))?\)""", I)
    val PLACEMENT = Regex("""placement\s+(?:into|in)""", I)
    val PROGRAM = Regex("""(declared(?: in)?|decl in|classified as|member of|enrolled in)\s+""", I)
    val AUDIENCE =
      Regex(
        """(?:not open to (?:graduate/professional|graduate|special|undergraduate|""" +
          """first-year freshman) students|(?<!not )open to undergraduates(?: only)?|""" +
          // Restrictions on taking a course alongside others, or before an English placement.
          """(?:students may not be concurrently enrolled|no concurrent enrollment) """ +
          """(?:with|in) [^.;]*?(?=$CLAUSE_END_LOOKAHEAD)|""" +
          """students required to take the [\w ]+? cannot enroll until [^.;]*? is satisfied|""" +
          """first[- ]year(?: transfer)? students(?: only)?|""" +
          // What a placement test let a student skip, "MATH 112 and placed out of MATH 113".
          """placed out of [A-Z]+(?: [A-Z&]+)* \d{3}\b|""" +
          """(?:graduate|undergraduate) students only(?:\s*\([^)]*\))?|open to [a-z/ -]+ students only)""",
        I,
      )
    val NOT_OPEN_TO_STUDENTS = Regex("""not open to students\s+""", I)
    val COMPLETION_OF = Regex("""completion of\s+""", I)
    val CLAUSE_BREAKS = setOf(Kind.AND, Kind.OR, Kind.COMMA, Kind.LP)
    val ONE_OF = Regex("""(?:one|two|three) of:?""", I)
    /**
     * "3 credits in HISTORY, GEOG or ENVIR ST": one count across a list of subjects. A subject
     * after the first can't be followed by a number, so "credits in ECON or ECON 301" ends at the
     * first.
     */
    val CREDITS =
      Regex(
        """(\d+)\s+(?i:credits)\s+(?i:in|of)\s+($GENERIC_SUBJECT(?![\w/])(?!\s*\d)""" +
          """(?:$SUBJECT_LIST_SEPARATOR""" +
          """$GENERIC_SUBJECT(?![\w/])(?!\s*\d))*)(?![\w/])"""
      )
    const val SUBJECT_LIST_SEPARATOR = """(?:\s*,\s*(?:or\s+)?|\s+or\s+)"""
    val GRADE =
      Regex(
        """(?:a\s+)?(?:minimum\s+)?grade of\s+([A-F]{1,2})(?:\s+or\s+(?:better|higher|above))?\s+in""",
        I,
      )
    val EQUIVALENT = Regex("""equivalent\b""", I)
    val PRIOR = Regex("""(?:taken\s+)?(?:prior to|before)\s+(fall|spring|summer)\s+(\d{4})""", I)
    val CLAUSE_PHRASES =
      listOf(
        GENED,
        STANDING,
        CONSENT,
        CONCURRENT,
        PLACEMENT,
        PROGRAM,
        AUDIENCE,
        ONE_OF,
        CREDITS,
        GRADE,
        PRIOR,
      )
    val CLAUSE_STARTS =
      listOf(
        "satisfied",
        "graduate",
        "junior",
        "senior",
        "sophomore",
        "consent",
        "declared",
        "classified",
        "member",
        "not open",
        "placement",
        "concurrent",
      )

    /** Standing levels by their abbreviations, as some requisites print them. */
    fun canonicalLevel(level: String): String =
      when (level) {
        "grad/prof",
        "grad/professional",
        "grad/profsnl" -> "graduate/professional"
        "first year" -> "first-year"
        else -> level
      }

    val DOCTORAL_MINOR = Regex("""doctoral minor\b""", I)
    val LEADING_ARTICLE = Regex("""^(the|an|a)\s+""", I)
    /** Between programs, but not inside "Mathematics VISP (undergraduate or graduate)". */
    val PROGRAM_SPLIT = Regex("""(?:,?\s+or\s+|,\s*(?:or\s+|and\s+)?)(?![^()]*\))""")
    val SENTENCE_OR = Regex("""(?<=[a-z\d)])\.\s+[Oo]r\s""")
    const val NAME_COMMA = '\u0000'
    const val NAME_OR = "\u0001"
    val JOINED_NAME =
      Regex(
        """Arabic, Persian, and Turkish|Finance, Investment,? and Banking|""" +
          """Applied Mathematics, (?:Physics and Engineering|Engineering and Physics)|""" +
          """Global Cultures, Languages,? and Education|MSW, (?:Madison|Eau Claire)|""" +
          """Professional or Personal Enrichment"""
      )
    val SEMICOLON_WORD = Regex(""";\s*(?:or|and)\b""", I)
    val WITH_CONDITION =
      Regex(
        """\bwith (?:senior|junior|sophomore|freshman|graduate)\b(?:.*\bstanding\b|$)""",
        I,
      )
    val CLOSING_OR = Regex(""",\s*or\s""", I)
    val CONNECTIVES = setOf(Kind.COMMA, Kind.AND, Kind.OR)
    val RUN_KINDS = setOf(Kind.REF, Kind.COMMA, Kind.OR)
    val LIST_KINDS = setOf(Kind.COMMA, Kind.OR, Kind.LP, Kind.RP)
    val PROGRAM_SEPARATOR = Regex(""",?\s+(and|or)\s+|,\s*""")
    val DEGREE_SUFFIX =
      Regex(
        """B\.?[AS]\.?|BBA|BSE|BSN|BM|M\.?[AS]\.?|MFA|MBA|MM|DMA|ME|MEng|MSPE|Ed\.?S\.?|Ph\.?D\.?|certificate|program|""" +
          """doctoral minor""",
        I,
      )
    val PARENTHESIZED = Regex("""\([^()]*\)""")
    val PRIOR_ALTERNATIVE =
      Regex(
        """\s*\(\s*(?:or\s+)?((?:[A-Z][A-Z&\-]*(?: [A-Z&\-]+)*\s+)?)""" +
          """(\d{1,3}(?:$SUBJECT_LIST_SEPARATOR\d{1,3})*)\s+(?:taken\s+)?""" +
          """(?:prior to|before)\s+((?:fall|spring|summer)\s+\d{4})\s*\)""",
        I,
      )
    val DOES_NOT_FULFILL =
      Regex("""[.;]?\s*[^.;]*\bdoes not (?:fulfill|satisfy) the (?:pre)?requisite\.?""", I)
    val NOT_OPEN =
      Regex(
        """\.?\s*(?:(?:Not open to|Not available to) students? (?:with credit (?:for|in)|""" +
          """who (?:have )?(?:credit for|completed|taken))|Not eligible to enroll if credit earned """ +
          """for)\s+(.*?)(?:\.\s+(?=[A-Z])|$)""",
        I,
      )
    /** A restriction starting the text or a clause after a period, semicolon or comma. */
    val RESTRICTION =
      Regex(
        """(?:^|[.;,]\s*)((not open to students )(?=declared|classified as|member of|enrolled in)|""" +
          """not open to (?:graduate/professional|graduate|special|undergraduate|""" +
          """first-year freshman) students\b|""" +
          """students may not be concurrently enrolled (?:with|in) |""" +
          """no concurrent enrollment (?:with|in) |""" +
          """students required to take the [\w ]+? cannot enroll until )""",
        I,
      )
    /**
     * Where a restriction's clause ends: a semicolon, a sentence end, or ", or" or ", and" before
     * another kind of clause ("..., or consent of instructor"), not before more course numbers.
     */
    const val CLAUSE_END_LOOKAHEAD = """;|\.(?:\s+[A-Z]|$)|,?\s+(?:or|and)\s+[a-z]|$"""
    val CLAUSE_END = Regex(CLAUSE_END_LOOKAHEAD)
    /** A course named some way the grammar can't read, such as `Economics 464` or `Soc 358`. */
    val NAMED_COURSE = Regex("""\b[A-Z][A-Za-z&/]*\s+\d{3}\b""")
    val SPECIAL_OR_CREDIT = Regex("""(Not open to special students) or students with""", I)
    val SENTENCE_BREAK = Regex("""(?<!\.[A-Z])(?<!\bPh\.D)\.\s+(?=[A-Z])""")
  }
}
