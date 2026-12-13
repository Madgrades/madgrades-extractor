package com.madgrades.extractor.catalog

/**
 * One line of a course's designations, such as `Gen Ed - Quantitative Reasoning Part B`. [code] is
 * a short code for the ones students filter on (`QR-B`, `COMM-A`, `H`), and [sectionSpecific] marks
 * designations whose text says they apply only to some sections. Honors Optional isn't one: the
 * catalog prints no such limit on it (MATH 567, page 2342 of the 2026-27 edition).
 */
data class Designation(
  val category: String,
  val value: String,
  val code: String?,
  val sectionSpecific: Boolean,
)

object Designations {
  /** `Category - value`: the category is a short label before the first spaced hyphen. */
  val CATEGORY = Regex("""^([A-Z][A-Za-z&%0-9.]*(?: [A-Za-z&%0-9.]+){0,3}) - (.+)$""")

  private val COMM_QR = Regex("""(Quantitative Reasoning|Communication)(?: Part)? ([AB])\b""")

  private val SOME_SECTIONS =
    Regex("""(?i)\b(?:some|certain|specific|select(?:ed)?|designated) sections?\b""")

  fun parse(line: String): Designation {
    val match = CATEGORY.find(line) ?: return Designation("", line, null, sectionSpecific(line))
    val category = match.groupValues[1]
    val value = match.groupValues[2]
    return Designation(category, value, code(category, value), sectionSpecific(line))
  }

  private fun sectionSpecific(line: String): Boolean = SOME_SECTIONS.containsMatchIn(line)

  private fun code(category: String, value: String): String? =
    when (category) {
      // The Guide printed `Gen Ed - Communication Part A` through 2025-26 and
      // `Comm QR - Communication A` from 2026-27.
      "Gen Ed",
      "Comm QR" ->
        COMM_QR.find(value)?.let {
          (if (it.groupValues[1] == "Communication") "COMM-" else "QR-") + it.groupValues[2]
        }
      "Honors" -> Regex("""\(([H!%])\)""").find(value)?.groupValues?.get(1)
      "Breadth" -> breadth(value)
      "Level" ->
        value.substringBefore(' ').takeIf { it in setOf("Elementary", "Intermediate", "Advanced") }
      "Ethnic St" -> "ETHNIC"
      "Frgn Lang" -> Regex("""^(\d)""").find(value)?.let { "FL-${it.groupValues[1]}" }
      else -> null
    }

  private fun breadth(value: String): String? {
    val names =
      listOf(
        "Humanities" to "H",
        "Literature" to "L",
        "Social Science" to "S",
        "Biological Sci" to "B",
        "Physical Sci" to "P",
        "Natural Science" to "N",
      )
    if (value.startsWith("Either") || value.contains(" or ")) {
      // "Either Humanities or Social Science" (through 2025-26) and "Humanities or Social Science"
      // (from 2026-27) are one choice of two.
      val choices = names.filter { (name, _) -> value.contains(name) }.map { it.second }
      return if (choices.size >= 2) choices.joinToString("|") else null
    }
    return names.firstOrNull { (name, _) -> value.startsWith(name) }?.second
  }
}
