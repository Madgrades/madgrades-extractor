package com.madgrades.extractor.extract.tables

import java.util.regex.Pattern

/** Utility methods for working with tabular data. */
object TableUtils {

  private val WHITESPACE = Pattern.compile("\\s+")

  /**
   * Propagates values downward through a column.
   *
   * <p>Empty cells in the target column are replaced with the most recent non-empty value
   * encountered earlier in the table.
   *
   * @param table the table to modify
   * @param targetIndex the column index whose values should be cascaded
   */
  fun cascadeDown(table: List<MutableList<String?>>, targetIndex: Int) {
    var cascadeTarget: String? = ""
    for (row in table) {
      val currTarget = row[targetIndex]
      if (currTarget == null || currTarget.isEmpty()) {
        row[targetIndex] = cascadeTarget
      } else {
        cascadeTarget = currTarget
      }
    }
  }

  /**
   * Propagates values upward through a column within matching groups.
   *
   * <p>Empty cells in the target column are replaced with the most recent non-empty value
   * encountered later in the table, when the value in the common column matches. When {@code
   * subGroupIndex} is provided, propagation also stops once the sub-group value changes (rows
   * matching {@code isSummaryRow} start a new cascade and adopt the sub-group value of the first
   * non-summary row immediately above them).
   *
   * @param table the table to modify
   * @param targetIndex the column index whose values should be cascaded
   * @param commonIndex the column index used to determine grouping
   * @param subGroupIndex optional column index used to bound propagation within a group
   * @param isSummaryRow predicate identifying summary rows (e.g. Course Total) that carry a target
   *   value for the sub-group above them
   */
  fun cascadeUp(
    table: List<MutableList<String?>>,
    targetIndex: Int,
    commonIndex: Int,
    subGroupIndex: Int? = null,
    isSummaryRow: (List<String?>) -> Boolean = { false },
  ) {
    var cascadeTarget: String? = ""
    var cascadeCommonVal: String? = ""
    var cascadeSubGroupVal: String? = null
    for (i in table.size - 1 downTo 0) {
      val row = table[i]
      val currTarget = row[targetIndex]
      val currCommonVal = row[commonIndex]
      val currSubGroupVal = subGroupIndex?.let { row[it] }

      if (isSummaryRow(row)) {
        cascadeTarget = currTarget ?: ""
        cascadeCommonVal = currCommonVal
        cascadeSubGroupVal = null
        continue
      }

      val targetEmpty = currTarget.isNullOrEmpty()
      val commonMatches = currCommonVal == cascadeCommonVal
      val subGroupMatches =
        subGroupIndex == null || cascadeSubGroupVal == null || currSubGroupVal == cascadeSubGroupVal

      if (targetEmpty && commonMatches && subGroupMatches) {
        if (subGroupIndex != null && cascadeSubGroupVal == null) {
          cascadeSubGroupVal = currSubGroupVal
        }
        row[targetIndex] = cascadeTarget
      } else {
        cascadeTarget = currTarget ?: ""
        cascadeCommonVal = currCommonVal
        cascadeSubGroupVal = currSubGroupVal
      }
    }
  }

  /**
   * Collapses a row into a normalized string representation.
   *
   * <p>Concatenates all cell values in the row and removes all whitespace characters. This is
   * primarily used when matching extracted rows against validation or skip-pattern regular
   * expressions where spacing differ based on the extractor. Removing all whitespace should
   * normalize the data to a common format among extractors.
   *
   * @param row the row to collapse
   * @return the concatenated row contents with all whitespace removed
   */
  fun collapseRowToString(row: List<String?>): String {
    return WHITESPACE.matcher(row.joinToString("")).replaceAll("")
  }

  /**
   * Removes all whitespace characters from a string.
   *
   * <p>Eliminates contiguous and non-contiguous whitespace, including spaces, tabs, and line
   * breaks, by replacing matches of the {@code \s+} regular expression with an empty string. This
   * is useful for normalizing text before comparison, validation, or pattern matching where
   * whitespace differences are not significant.
   *
   * @param string the string to normalize
   * @return the input string with all whitespace removed
   */
  fun removeWhitespace(string: String): String {
    return WHITESPACE.matcher(string).replaceAll("")
  }

  /**
   * Merges line-wrapped cell data where the primary row contents align horizontally with the top
   * portion of the wrapped cell.
   *
   * <p>This method scans adjacent pairs of rows. If a row and the row immediately below it both
   * contain data at the specified column within a defined sublist window, and all other sibling
   * cells in the lower row are blank, the text from the lower cell is appended to the upper cell
   * separated by a newline character. The extraneous lower row is then removed from the table.
   *
   * @param table the table containing the rows to merge
   * @param rowIndex the master column index where line wrapping occurred
   * @param sublistIndexStart the inclusive start index of the structural row window
   * @param sublistIndexEnd the exclusive end index of the structural row window
   */
  fun mergeInlineWrapped(
    table: MutableList<MutableList<String?>>,
    rowIndex: Int,
    sublistIndexStart: Int,
    sublistIndexEnd: Int,
  ) {
    val relativeRowIndex = rowIndex - sublistIndexStart
    var i = table.size - 2
    while (i >= 0) {
      val topRow = table[i].subList(sublistIndexStart, sublistIndexEnd)
      val bottomRow = table[i + 1].subList(sublistIndexStart, sublistIndexEnd)
      val topTarget = topRow[relativeRowIndex]
      val bottomTarget = bottomRow[relativeRowIndex]
      if (
        !isBlank(topTarget) &&
          !isBlank(bottomTarget) &&
          isOtherCellsBlank(bottomRow, relativeRowIndex)
      ) {
        topRow[relativeRowIndex] = topTarget + "\n" + bottomTarget
        table.removeAt(i + 1)
      }
      i--
    }
  }

  /**
   * Merges line-wrapped cell data where the primary row contents are centered horizontally between
   * an upper and lower wrapped cell segment.
   *
   * <p>This method scans a sliding three-row window. If the middle row's target cell is blank but
   * the matching cells in both the preceding (top) and succeeding (bottom) rows contain data, and
   * all other sibling cells within the sublist window for both the top and bottom rows are blank,
   * the top and bottom strings are merged into the middle cell separated by a newline character.
   * The trailing and leading structural rows are then removed from the table.
   *
   * @param table the table containing the rows to merge
   * @param rowIndex the master column index where line wrapping occurred
   * @param sublistIndexStart the inclusive start index of the structural row window
   * @param sublistIndexEnd the exclusive end index of the structural row window
   */
  fun mergeSandwichedWrapped(
    table: MutableList<MutableList<String?>>,
    rowIndex: Int,
    sublistIndexStart: Int,
    sublistIndexEnd: Int,
  ) {
    val relativeRowIndex = rowIndex - sublistIndexStart
    var i = table.size - 2
    while (i >= 1) {
      val topRow = table[i - 1].subList(sublistIndexStart, sublistIndexEnd)
      val middleRow = table[i].subList(sublistIndexStart, sublistIndexEnd)
      val bottomRow = table[i + 1].subList(sublistIndexStart, sublistIndexEnd)

      val topTarget = topRow[relativeRowIndex]
      val middleTarget = middleRow[relativeRowIndex]
      val bottomTarget = bottomRow[relativeRowIndex]

      if (
        isBlank(middleTarget) &&
          !isBlank(topTarget) &&
          !isBlank(bottomTarget) &&
          isOtherCellsBlank(topRow, relativeRowIndex) &&
          isOtherCellsBlank(bottomRow, relativeRowIndex)
      ) {
        middleRow[relativeRowIndex] = topTarget + "\n" + bottomTarget
        table.removeAt(i + 1)
        table.removeAt(i - 1)
        i--
      }
      i--
    }
  }

  /**
   * Evaluates whether all cells within a row slice are blank, excluding a specified target column
   * index.
   *
   * @param row the row slice to evaluate
   * @param targetIndex the relative index within the slice to skip during validation
   * @return true if every cell in the slice except the target index is blank; false otherwise
   */
  private fun isOtherCellsBlank(row: List<String?>, targetIndex: Int): Boolean {
    for (j in row.indices) {
      if (j != targetIndex && !isBlank(row[j])) {
        return false
      }
    }
    return true
  }

  /**
   * Finds the first match of a precompiled pattern and returns the first captured group.
   *
   * <p>The supplied pattern must contain at least one capturing group. If a match is found, the
   * contents of group {@code 1} are trimmed and returned. If no match is found, {@code null} is
   * returned.
   *
   * @param pattern the precompiled pattern containing a capturing group
   * @param content the text to search
   * @return the trimmed contents of the first captured group, or {@code null} if no match is found
   */
  fun findFirstMatch(pattern: Pattern, content: String): String? {
    val subjectMatcher = pattern.matcher(content)
    return if (subjectMatcher.find()) subjectMatcher.group(1).javaTrim() else null
  }

  /**
   * Determines whether a string is blank.
   *
   * @param value the string to evaluate
   * @return {@code true} if the string is {@code null} or {@code value.trim().isEmpty()} evaluates
   *   to {@code true}; {@code false} otherwise
   */
  private fun isBlank(value: String?): Boolean {
    return value == null || value.javaTrim().isEmpty()
  }
}

/**
 * Trims like Java's {@code String.trim()}: removes leading and trailing characters up to and
 * including U+0020. Kotlin's {@code trim()} also removes other Unicode whitespace, which would
 * change the extractor's output.
 */
internal fun String.javaTrim(): String = trim { it <= ' ' }
