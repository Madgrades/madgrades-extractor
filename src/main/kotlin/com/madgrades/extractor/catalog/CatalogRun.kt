package com.madgrades.extractor.catalog

import com.madgrades.extractor.csv.CsvWriter
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import org.apache.commons.csv.CSVFormat

/** What a run wrote and what failed. */
data class CatalogRunResult(val summary: String, val problems: List<String>)

/** Reads each edition in order, checks it against the one before, and writes its tables. */
object CatalogRun {
  fun run(
    pdfs: List<Pair<CatalogIssue, File>>,
    known: KnownCourses?,
    output: Path,
  ): CatalogRunResult {
    val problems = mutableListOf<String>()
    val catalogs = mutableListOf<ParsedCatalog>()
    for ((issue, pdf) in pdfs) {
      val entries = CourseEntryReader.read(CatalogText.read(pdf))
      val catalog = Catalog.build(issue, entries, known)
      problems += catalog.problems.map { "${issue.name}: $it" }
      catalogs += catalog
      write(catalog, output.resolve(issue.name))
    }
    val coverage = CatalogCoverage.report(catalogs)
    Files.createDirectories(output)
    output.resolve("coverage.md").toFile().writeText(coverage)
    val summary =
      catalogs.joinToString("\n") { catalog ->
        val counts = CatalogCoverage.counts(catalog)
        "${catalog.issue.name}: ${catalog.courses.size} courses, " +
          "${counts.full} of ${counts.withRequisites} requisites read fully"
      }
    return CatalogRunResult(summary, problems)
  }

  /** Writes one edition's tables into [dir]. */
  fun write(catalog: ParsedCatalog, dir: Path) {
    Files.createDirectories(dir)
    val courses =
      listOf(COURSE_COLUMNS) +
        catalog.courses.map { course ->
          val entry = course.entry
          listOf(
            entry.code,
            entry.title,
            entry.credits.min.toString(),
            entry.credits.max.toString(),
            entry.description,
            entry.requisites,
            course.requisite.status.label,
            entry.repeatable,
            entry.lastTaught,
            Catalog.termCode(entry.lastTaught)?.toString(),
            course.sections.joinToString(";"),
            entry.firstPage.toString(),
            entry.learningOutcomes,
          )
        }
    CsvWriter.write(courses, dir.resolve("courses.csv").toFile())
    val listings =
      listOf(listOf("code", "subject", "number")) +
        catalog.courses.flatMap { course ->
          course.entry.listings.map {
            listOf(course.entry.code, it, course.entry.number.toString())
          }
        }
    CsvWriter.write(listings, dir.resolve("listings.csv").toFile())
    val designations =
      listOf(listOf("code", "category", "value", "designation_code", "section_specific")) +
        catalog.courses.flatMap { course ->
          course.designations.map {
            listOf(course.entry.code, it.category, it.value, it.code, it.sectionSpecific.toString())
          }
        }
    CsvWriter.write(designations, dir.resolve("designations.csv").toFile())
    val requisites =
      catalog.courses.joinToString("") { course ->
        val parsed = course.requisite
        buildString {
          append("{\"code\":").append(JsonText.quote(course.entry.code))
          append(",\"text\":").append(course.entry.requisites?.let { JsonText.quote(it) } ?: "null")
          append(",\"status\":").append(JsonText.quote(parsed.status.label))
          append(",\"tree\":").append(parsed.tree?.toJson() ?: "null")
          append(",\"exclusions\":")
            .append(parsed.exclusions.joinToString(",", "[", "]") { JsonText.quote(it) })
          append(",\"edges\":")
          append(
            (parsed.tree?.edges() ?: emptyMap()).entries.joinToString(",", "[", "]") { (code, kind)
              ->
              "{\"code\":${JsonText.quote(code)},\"kind\":${JsonText.quote(kind.label)}}"
            }
          )
          append("}\n")
        }
      }
    dir.resolve("requisites.jsonl").toFile().writeText(requisites)
  }

  private val COURSE_COLUMNS =
    listOf(
      "code",
      "title",
      "credits_min",
      "credits_max",
      "description",
      "requisites",
      "requisite_status",
      "repeatable",
      "last_taught",
      "last_taught_term",
      "sections",
      "page",
      "learning_outcomes",
    )
}

/** Reads a normalize output's subjects and every course ever offered, for cross-checks. */
object KnownCoursesReader {
  fun read(tables: Path): KnownCourses {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    val abbreviations = mutableMapOf<String, String>()
    Files.newBufferedReader(tables.resolve("subjects.csv")).use { reader ->
      for (record in format.parse(reader)) abbreviations[record["subject_code"]] =
        record["abbreviation"]
    }
    val courses = mutableSetOf<String>()
    val offerings =
      tables.resolve("offerings").toFile().listFiles { file -> file.name.endsWith(".csv") }
    for (file in offerings.orEmpty().sortedBy { it.name }) {
      file.bufferedReader().use { reader ->
        for (record in format.parse(reader)) {
          val subject = abbreviations[record["subject_code"]] ?: continue
          courses += "$subject ${record["course_number"].toInt()}"
        }
      }
    }
    return KnownCourses(abbreviations.values.toSet(), courses)
  }
}
