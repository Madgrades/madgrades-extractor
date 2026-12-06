package com.madgrades.extractor.extract.tables

/** Patterns for the collapsed text of lines common to every report format. */
object SharedPatterns {

  // --- Blacklist ---
  const val UNIVERSITY_REGEX = "UniversityofWisconsin-?Madison"
  const val PAGE_REGEX = "PAGE(?:NUMBER)?:?\\d+OF\\d+"

  // --- Whitelist ---
  const val SECTION_REGEX = "[A-Z\\d]{1,3}"
}
