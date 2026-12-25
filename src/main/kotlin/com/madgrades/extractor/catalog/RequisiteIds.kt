package com.madgrades.extractor.catalog

import java.text.Normalizer

/**
 * Stable ids for a requisite's parts other than courses, so the same standing, consent, placement,
 * general education requirement or program has one id on every course that prints it:
 * `standing:junior`, `consent:instructor`, `placement:math-221`, `gened:qr-a`,
 * `program:data-science-bs`.
 */
object RequisiteIds {
  fun standing(level: String) = "standing:" + slug(level)

  fun consent(of: String) = "consent:" + slug(of)

  fun placement(target: String) = "placement:" + slug(target)

  fun genEd(code: String) = "gened:" + slug(code)

  /** What ends a program's name when it is one more of its degrees. */
  internal const val DEGREE =
    """(?:B\.?[AS]\.?|BBA|BSE|BSN|BM|M\.?[AS]\.?|MFA|MBA|MM|DMA|ME|MEng|MSPE|Ed\.?S\.?|""" +
      """Ph\.?D\.?|certificate|program|doctoral minor)"""

  /** "Music: Performance MM or DMA" and "Music: Performance, MM, DMA" are the same program. */
  fun program(name: String) = "program:" + slug(name.replace(OR_DEGREE, " "))

  private val OR_DEGREE = Regex("""\s+or\s+(?=${DEGREE}(?:,|\s|$))""", RegexOption.IGNORE_CASE)

  /** [text] in lowercase letters and digits between hyphens, without accents or dots. */
  fun slug(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKD)
      .replace(Regex("\\p{M}"), "")
      .lowercase()
      .replace(".", "")
      .replace(Regex("[^a-z0-9]+"), "-")
      .trim('-')

  /**
   * Each of [names] with the longest of them it abbreviates, word by word: a name abbreviates
   * another with as many words when each of its words starts the other's word in the same place,
   * ignoring case and dots (`Cert` starts `Certificate`, `Prof` starts `Professionals`). A name
   * that abbreviates none is its own.
   */
  fun longestSpellings(names: Collection<String>): Map<String, String> {
    fun words(name: String) = name.lowercase().replace(".", "").split(Regex("\\s+"))
    val byLength = names.distinct().groupBy { words(it).size }
    return names.distinct().associateWith { name ->
      val mine = words(name)
      byLength
        .getValue(mine.size)
        .filter { other -> words(other).zip(mine).all { (long, short) -> long.startsWith(short) } }
        .maxWith(compareBy<String> { it.length }.thenBy { it })
    }
  }
}
