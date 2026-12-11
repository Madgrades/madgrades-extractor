package com.madgrades.extractor.dapir

/** Which terms a top-100 list counts: one term, or fall and spring together. */
enum class Scope(val label: String) {
  FALL("fall"),
  SPRING("spring"),
  COMBINED("combined"),
}

/**
 * One row of DAPIR's "100 Largest Courses". [subject] is as printed: a title-case name to 2011-12,
 * a capitalised name to 2018-19, then the abbreviation, joined with `; ` for a cross-listed course
 * ("BIOLOGY; BOTANY; ZOOLOGY"). [subjectCode] is the registrar's numeric code, printed to 2018-19.
 */
data class Top100Row(
  val academicYear: String,
  val scope: Scope,
  val termCode: Int?,
  val rank: Int,
  val subjectCode: String?,
  val subject: String,
  val number: String,
  val title: String,
  val enrollment: Int,
)

data class Top100(val rows: List<Top100Row>, val problems: List<String>)

/** Reads one academic year's workbook: a sheet each for fall, spring, and the two combined. */
object Top100Reader {
  private val TITLE = Regex("""(?i)\b(fall|spring) (\d{4})\b""")

  /** Fewer or more than 100 rows: 2010-11 has 99, and ties make some lists longer. */
  private val ROWS = 99..105

  fun read(academicYear: String, sheets: List<Sheet>): Top100 {
    val problems = mutableListOf<String>()
    val rows = mutableListOf<Top100Row>()
    val first = academicYear.take(4).toInt()
    val seen = mutableListOf<Scope>()
    for (sheet in sheets) {
      val header =
        sheet.rows.indexOfFirst { row -> row.any { it?.trim().equals("Enrollment", true) } }
      if (header < 0) continue
      val title =
        sheet.rows.take(header).flatten().filterNotNull().firstOrNull { TITLE.containsMatchIn(it) }
      val terms = title?.let {
        TITLE.findAll(it)
          .map { m -> m.groupValues[1].lowercase() to m.groupValues[2].toInt() }
          .toList()
      }
      if (terms.isNullOrEmpty()) {
        problems += "$academicYear ${sheet.name}: no term in the title"
        continue
      }
      val expected = mapOf("fall" to first, "spring" to first + 1)
      for ((season, year) in terms) {
        if (expected[season] != year)
          problems += "$academicYear ${sheet.name}: $season $year is not in $academicYear"
      }
      val scope =
        when (terms.map { it.first }.toSet()) {
          setOf("fall") -> Scope.FALL
          setOf("spring") -> Scope.SPRING
          else -> Scope.COMBINED
        }
      seen += scope
      val termCode =
        when (scope) {
          Scope.FALL -> (first + 1 - 1900) * 10 + 2
          Scope.SPRING -> (first + 1 - 1900) * 10 + 4
          Scope.COMBINED -> null
        }
      val columns = sheet.rows[header].map { it?.trim()?.lowercase() ?: "" }
      fun column(name: String) = columns.indexOf(name).takeIf { it >= 0 }
      val rank = column("rank")
      val code = column("subject code")
      val subject = column("subject name")
      val number = column("course number")
      val courseTitle = column("course title")
      val enrollment = column("enrollment")!!
      if (subject == null || number == null || courseTitle == null) {
        problems += "$academicYear ${sheet.name}: unexpected header $columns"
        continue
      }
      var count = 0
      for ((offset, row) in sheet.rows.drop(header + 1).withIndex()) {
        fun cell(index: Int?) = index?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
        val students = cell(enrollment)?.toDoubleOrNull() ?: continue
        count++
        val where = "$academicYear ${sheet.name} row ${header + offset + 2}"
        val printedRank = cell(rank)?.toDoubleOrNull()?.toInt()
        if (rank != null && printedRank == null) problems += "$where: no rank"
        rows +=
          Top100Row(
            academicYear = academicYear,
            scope = scope,
            termCode = termCode,
            rank = printedRank ?: count,
            subjectCode = cell(code)?.removeSuffix(".0"),
            subject = cell(subject) ?: "".also { problems += "$where: no subject" },
            number =
              cell(number)?.removeSuffix(".0")
                ?: "".also { problems += "$where: no course number" },
            title = cell(courseTitle) ?: "",
            enrollment = students.toInt(),
          )
      }
      if (count !in ROWS) problems += "$academicYear ${sheet.name}: $count rows"
    }
    for (scope in Scope.values()) {
      val count = seen.count { it == scope }
      if (count != 1) problems += "$academicYear: $count ${scope.label} lists"
    }
    return Top100(rows, problems)
  }
}
