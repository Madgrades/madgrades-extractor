package com.madgrades.extractor.catalog

/** A parsed requisite: an AND/OR tree whose leaves are the things a student must have. */
sealed interface Requisite {
  data class All(val args: List<Requisite>) : Requisite

  data class AnyOf(val args: List<Requisite>) : Requisite

  /**
   * A course, by the subject and number printed. [code] is the catalog entry it resolves to, such
   * as `COMP SCI/E C E 354` for `E C E 354`, or the printed code when no entry matches.
   */
  data class Course(
    val code: String,
    val printed: String,
    val concurrentOk: Boolean = false,
    val minGrade: String? = null,
    /** A term the course counts only if taken before, such as `Fall 2024`. */
    val beforeTerm: String? = null,
  ) : Requisite

  /** Taken in the same term. An empty [args] applies to the courses beside it. */
  data class Concurrent(val args: List<Requisite>) : Requisite

  /** [levels] are canonical (`graduate/professional` for `grad/prof`), as [ids] name them. */
  data class Standing(val levels: List<String>, val only: Boolean) : Requisite

  data class Consent(val of: String) : Requisite

  /**
   * [names] as printed; [ids] name each the same way wherever it is printed, from its longest
   * spelling in the edition (`Capstone Cert in Computer Science for Prof` is the program `Capstone
   * Certificate in Computer Sciences for Professionals`).
   */
  data class Program(
    val verb: String,
    val names: List<String>,
    val ids: List<String> = names.map { RequisiteIds.program(it) },
  ) : Requisite

  data class Placement(val targets: List<String>) : Requisite

  /** A general education requirement already met, such as `QR-A`. */
  data class GenEd(val code: String) : Requisite

  data class Audience(val text: String) : Requisite

  /**
   * [count] credits in [subject] as printed, such as `ECON` or `HISTORY, GEOG or ENVIR ST`, a count
   * met by credits in any of [subjects].
   */
  data class Credits(
    val count: Int,
    val subject: String,
    val subjects: List<String> = listOf(subject),
  ) : Requisite

  data object Equivalent : Requisite

  data object None : Requisite

  /** Text the grammar can't read. [mentions] lists the courses it names, which make no edges. */
  data class Unparsed(val text: String, val mentions: List<String>) : Requisite
}

/** How well a requisite was read. */
enum class ParseStatus(val label: String) {
  FULL("full"),
  PARTIAL("partial"),
  UNPARSED("unparsed"),
  NONE("none"),
}

/** How a course is needed: before, as one of several options, or in the same term. */
enum class EdgeKind(val label: String, val strength: Int) {
  REQUIRED("required", 3),
  ONE_OF("one_of", 2),
  CONCURRENT("concurrent", 1),
}

fun Requisite.children(): List<Requisite> =
  when (this) {
    is Requisite.All -> args
    is Requisite.AnyOf -> args
    is Requisite.Concurrent -> args
    else -> emptyList()
  }

/** The tree with [transform] applied to every node, children first. */
fun Requisite.map(transform: (Requisite) -> Requisite): Requisite =
  transform(
    when (this) {
      is Requisite.All -> Requisite.All(args.map { it.map(transform) })
      is Requisite.AnyOf -> Requisite.AnyOf(args.map { it.map(transform) })
      is Requisite.Concurrent -> Requisite.Concurrent(args.map { it.map(transform) })
      else -> this
    }
  )

fun Requisite.walk(): Sequence<Requisite> = sequence {
  yield(this@walk)
  for (child in children()) yieldAll(child.walk())
}

/**
 * Every course in the tree with how it is needed: required when only ANDs are above it, one_of
 * under any OR, concurrent under a concurrent-enrollment node. A course seen more than once keeps
 * the strongest kind.
 */
fun Requisite.edges(): Map<String, EdgeKind> {
  val best = linkedMapOf<String, EdgeKind>()
  fun visit(node: Requisite, underOr: Boolean, underConcurrent: Boolean) {
    when (node) {
      is Requisite.Course -> {
        val kind =
          when {
            underConcurrent -> EdgeKind.CONCURRENT
            underOr -> EdgeKind.ONE_OF
            else -> EdgeKind.REQUIRED
          }
        val previous = best[node.code]
        if (previous == null || kind.strength > previous.strength) best[node.code] = kind
      }
      is Requisite.Concurrent -> node.args.forEach { visit(it, underOr, true) }
      is Requisite.AnyOf -> node.args.forEach { visit(it, true, underConcurrent) }
      is Requisite.All -> node.args.forEach { visit(it, underOr, underConcurrent) }
      else -> {}
    }
  }
  visit(this, underOr = false, underConcurrent = false)
  return best
}

/** A compact one-line rendering for goldens and reports, e.g. `(MATH 221 OR MATH 275~)`. */
fun Requisite.render(): String =
  when (this) {
    is Requisite.All -> args.joinToString(" AND ", "(", ")") { it.render() }
    is Requisite.AnyOf -> args.joinToString(" OR ", "(", ")") { it.render() }
    is Requisite.Course ->
      code +
        (if (concurrentOk) "~" else "") +
        (minGrade?.let { "[>=$it]" } ?: "") +
        (beforeTerm?.let { "[<$it]" } ?: "")
    is Requisite.Concurrent -> args.joinToString(", ", "CONC[", "]") { it.render() }
    is Requisite.Standing -> "STANDING:" + levels.joinToString("|") + (if (only) "!" else "")
    is Requisite.Consent -> "CONSENT:$of"
    is Requisite.Program -> "PROGRAM:" + names.joinToString("|")
    is Requisite.Placement -> "PLACEMENT:" + targets.joinToString("|")
    is Requisite.GenEd -> "GENED:$code"
    is Requisite.Audience -> "AUDIENCE:$text"
    is Requisite.Credits -> "CREDITS:$count $subject"
    Requisite.Equivalent -> "EQUIV"
    Requisite.None -> "NONE"
    is Requisite.Unparsed -> "?{$text}"
  }

/** The tree as compact JSON, one object per node with a `type`. */
fun Requisite.toJson(): String {
  fun str(value: String) = JsonText.quote(value)
  fun list(values: List<String>) = values.joinToString(",", "[", "]") { str(it) }
  fun nodes(values: List<Requisite>) = values.joinToString(",", "[", "]") { it.toJson() }
  return when (this) {
    is Requisite.All -> """{"type":"and","args":${nodes(args)}}"""
    is Requisite.AnyOf -> """{"type":"or","args":${nodes(args)}}"""
    is Requisite.Course ->
      buildString {
        append("""{"type":"course","code":${str(code)},"printed":${str(printed)}""")
        if (concurrentOk) append(""","concurrent_ok":true""")
        if (minGrade != null) append(""","min_grade":${str(minGrade)}""")
        if (beforeTerm != null) append(""","before_term":${str(beforeTerm)}""")
        append("}")
      }
    is Requisite.Concurrent -> """{"type":"concurrent","args":${nodes(args)}}"""
    is Requisite.Standing ->
      """{"type":"standing","levels":${list(levels)},"only":$only,""" +
        """"ids":${list(levels.map { RequisiteIds.standing(it) })}}"""
    is Requisite.Consent ->
      """{"type":"consent","of":${str(of)},"id":${str(RequisiteIds.consent(of))}}"""
    is Requisite.Program ->
      """{"type":"program","verb":${str(verb)},"names":${list(names)},"ids":${list(ids)}}"""
    is Requisite.Placement ->
      """{"type":"placement","targets":${list(targets)},""" +
        """"ids":${list(targets.map { RequisiteIds.placement(it) })}}"""
    is Requisite.GenEd ->
      """{"type":"gened","code":${str(code)},"id":${str(RequisiteIds.genEd(code))}}"""
    is Requisite.Audience -> """{"type":"audience","text":${str(text)}}"""
    is Requisite.Credits ->
      """{"type":"credits","count":$count,"subject":${str(subject)}""" +
        (if (subjects.size > 1) ""","subjects":${list(subjects)}""" else "") +
        "}"
    Requisite.Equivalent -> """{"type":"equivalent"}"""
    Requisite.None -> """{"type":"none"}"""
    is Requisite.Unparsed ->
      """{"type":"unparsed","text":${str(text)},"mentions":${list(mentions)}}"""
  }
}

/** JSON string quoting, shared by the catalog's JSON Lines output. */
object JsonText {
  fun quote(value: String): String = buildString {
    append('"')
    for (c in value) {
      when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c == '\n' -> append("\\n")
        c == '\r' -> append("\\r")
        c == '\t' -> append("\\t")
        c < ' ' -> append("\\u%04x".format(c.code))
        else -> append(c)
      }
    }
    append('"')
  }
}
