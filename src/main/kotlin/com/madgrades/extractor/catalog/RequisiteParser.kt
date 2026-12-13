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
 * - otherwise mixed connectors group left to right, so "A or B and C" is (A or B) and C, which is
 *   how UW writes them;
 * - "Not open to students with credit for ..." is returned as exclusions, never part of the tree.
 * - "(A) and (B), graduate/professional standing, or declared in C" is (A and B), standing, or C
 *   when the list goes on with no courses, as UW's engineering and math requisites mean it;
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

  private fun compact(subject: String) = subject.filter { it.isLetter() }

  /** Every course code the text mentions, with subjects carried to bare numbers. */
  fun mentions(text: String): List<String> {
    val found = linkedSetOf<String>()
    var current: String? = null
    var pos = 0
    while (pos < text.length) {
      val boundary = pos == 0 || !text[pos - 1].isLetterOrDigit()
      val ref = refPattern.matchAt(text, pos)
      if (ref != null && boundary) {
        current = ref.groupValues[1].split("/").first().trim()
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
    if (raw.isNullOrBlank())
      return ParsedRequisite(null, emptyList(), ParseStatus.NONE, emptyList())
    var text = raw.replace(WHITESPACE, " ").trim().trimEnd('.')
    text = text.replace(Regex("""/\s+(?=\w)"""), "/")
    text = text.replace('[', '(').replace(']', ')')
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
      exclusions = mentions(notOpen.groupValues[1])
      if (exclusions.isEmpty()) {
        restriction = Requisite.Audience(notOpen.value.trim().trimStart('.').trim().trimEnd('.'))
      }
      val after = text.substring(notOpen.range.last + 1)
      text = (text.substring(0, notOpen.range.first) + if (after.isNotEmpty()) ". $after" else "")
      text = text.trim().trimEnd('.')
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
    // A bare number takes the subject of the course before it.
    var current: String? = null
    return tokens.map { token ->
      when {
        token.kind == Kind.REF -> token.also { current = it.subjects.first() }
        token.kind == Kind.NUM && current != null ->
          token.copy(kind = Kind.REF, subjects = listOf(current!!))
        token.kind == Kind.NUM -> token.copy(kind = Kind.UNK)
        else -> token
      }
    }
  }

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
      for (part in PROGRAM_SPLIT.split(name).map { it.trim() }.filter { it.isNotEmpty() }) {
        if (names.isNotEmpty() && DEGREE_SUFFIX.matches(part)) {
          names[names.size - 1] = names.last() + ", " + part
        } else {
          names += part
        }
      }
      val verb = match.groupValues[1].lowercase().let { if (it == "decl in") "declared in" else it }
      val atom = Requisite.Program(verb, names)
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
      val operands = mutableListOf(operand())
      val separators = mutableListOf<Separator>()
      while (true) {
        var token = peek() ?: break
        if (token.kind == Kind.RP) break
        if (token.kind == Kind.TERM) {
          index++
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
          code = canonical(token.subjects.first(), token.number),
          printed = "${token.subjects.joinToString("/")} ${token.number}",
        )
        .also { if (token.text.trim().all { it.isDigit() }) bare += it }

    private fun concurrent(): Requisite {
      val next = peek()
      if (next == null || (next.kind != Kind.REF && next.kind != Kind.LP)) {
        return Requisite.Concurrent(emptyList())
      }
      var target = operand()
      // "concurrent enrollment in A or B" takes the run of courses.
      while (peek()?.kind == Kind.OR && peek(1)?.kind == Kind.REF) {
        index++
        target = combine(Op.OR, listOf(target, operand()))
      }
      return Requisite.Concurrent(listOf(target))
    }

    private fun placement(): Requisite {
      val targets = mutableListOf<String>()
      while (peek()?.kind == Kind.REF) {
        val token = tokens[index]
        targets += canonical(token.subjects.first(), token.number)
        index++
        if (
          peek()?.kind == Kind.OR &&
            peek(1)?.kind == Kind.REF &&
            peek(1)!!.text.all { it.isDigit() }
        ) {
          index++
        } else {
          break
        }
      }
      return Requisite.Placement(targets)
    }
  }

  /** Groups a flat run of operands and separators into a tree. */
  private fun resolve(operands: List<Requisite>, separators: List<Separator>): Requisite {
    if (separators.isEmpty()) return operands.single()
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
          ops[ops.size - 1] = combine(Op.OR, listOf(previous, next)).also { tight += it }
        } else if (
          // Likewise "or ZOOLOGY/BIOLOGY 101 and 102" is one alternative, unless the number is
          // itself the first of "274 or 284".
          separator == Separator(Op.AND, false) &&
            separators.getOrNull(k - 1) == Separator(Op.OR, false) &&
            !(separators.getOrNull(k + 1) == Separator(Op.OR, false) &&
              operands.getOrNull(k + 2).let { it != null && it in bare }) &&
            next is Requisite.Course &&
            next in bare &&
            previous is Requisite.Course &&
            previous !in bare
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
        return combine(op, parts)
      }
    }
    // 2. Comma lists: a run of bare commas closed by a word takes that word.
    val units = mutableListOf(operands[0])
    val words = mutableListOf<Separator>()
    var i = 0
    while (i < separators.size) {
      val op = separators[i].op
      if (op == null) {
        var j = i
        while (j < separators.size && separators[j].op == null) j++
        val closing = if (j < separators.size) separators[j].op!! else Op.AND
        val end = minOf(j, separators.size - 1)
        var first = units.removeAt(units.size - 1)
        val rest = operands.subList(i + 1, end + 2)
        // "(A) and (B), graduate/professional standing, or member of Engineering Guest Students"
        // lists the AND of the groups beside other kinds of requirement: (A and B), standing, or
        // member. A list that goes on with courses stays the last group's.
        if (first in grouped && rest.all { it.walk().none { node -> node is Requisite.Course } }) {
          while (words.lastOrNull() == Separator(Op.AND, false) && units.last() in grouped) {
            words.removeAt(words.size - 1)
            first = combine(Op.AND, listOf(units.removeAt(units.size - 1), first))
          }
        }
        val members = listOf(first) + rest
        units += combine(closing, members)
        i = end + 1
        continue
      }
      words += separators[i]
      units += operands[i + 1]
      i++
    }
    // 3. Left to right.
    var tree = units[0]
    for ((word, unit) in words.zip(units.drop(1))) tree = combine(word.op!!, listOf(tree, unit))
    return tree
  }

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
          combine(Op.OR, args)
        } else {
          val rest = args.filter { !(it is Requisite.Concurrent && it.args.isEmpty()) }
          if (rest.isEmpty()) Requisite.Concurrent(emptyList())
          else combine(Op.OR, rest.map { markLastConcurrentOk(it) })
        }
      }
      else -> node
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
    val PROGRAM_SPLIT = Regex(""",?\s+or\s+|,\s*(?:or\s+|and\s+)?""")
    val PROGRAM_SEPARATOR = Regex(""",?\s+(and|or)\s+|,\s*""")
    val DEGREE_SUFFIX =
      Regex(
        """B\.?[AS]\.?|BBA|BSE|BSN|BM|M\.?[AS]\.?|MFA|ME|MSPE|Ph\.?D\.?|certificate|program|""" +
          """doctoral minor""",
        I,
      )
    val PRIOR_ALTERNATIVE =
      Regex(
        """\s*\(\s*(?:or\s+)?((?:[A-Z][A-Z&\-]*(?: [A-Z&\-]+)*\s+)?)""" +
          """(\d{1,3}(?:$SUBJECT_LIST_SEPARATOR\d{1,3})*)\s+(?:taken\s+)?""" +
          """(?:prior to|before)\s+((?:fall|spring|summer)\s+\d{4})\s*\)""",
        I,
      )
    val DOES_NOT_FULFILL =
      Regex("""\.?\s*[^.]*\bdoes not (?:fulfill|satisfy) the requisite\.?""", I)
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
