package com.madgrades.extractor.catalog

import com.madgrades.extractor.csv.CsvWriter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

/** What a run wrote and what failed. */
data class CatalogRunResult(val summary: String, val problems: List<String>)

/**
 * The clean step for the catalog: reads each edition's raw layer, as `catalog` wrote it, and writes
 * its tables. It reads nothing but those raw files.
 */
object CatalogRun {
  /** Cleans every edition folder in [raw] (such as `raw/guide-catalog`) into [output]. */
  fun clean(raw: Path, output: Path): CatalogRunResult {
    val editions =
      raw
        .listDirectoryEntries()
        .filter { Files.isDirectory(it) }
        .map { dir ->
          val issue = CatalogIssue.fromName(dir.fileName.toString())
          requireNotNull(issue) { "$dir: not named for an edition, like 2025-26.1" }
          issue to dir
        }
    val problems = mutableListOf<String>()
    val catalogs = mutableListOf<ParsedCatalog>()
    for ((issue, dir) in editions.sortedBy { it.first }) {
      val catalog = Catalog.build(issue, CourseEntryReader.parse(CatalogRaw.read(dir)), null)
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
            entry.column.toString(),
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
    val edges =
      listOf(listOf("code", "required_code", "kind")) +
        catalog.courses.flatMap { course ->
          (course.requisite.tree?.edges() ?: emptyMap()).map { (code, kind) ->
            listOf(course.entry.code, code, kind.label)
          }
        }
    CsvWriter.write(edges, dir.resolve("requisite_edges.csv").toFile())
    val requisiteRows =
      listOf(listOf("code", "text", "status", "tree", "exclusions")) +
        catalog.courses
          .filter { it.entry.requisites != null }
          .map { course ->
            val parsed = course.requisite
            listOf(
              course.entry.code,
              course.entry.requisites,
              parsed.status.label,
              parsed.tree?.toJson(),
              parsed.exclusions.joinToString(",", "[", "]") { JsonText.quote(it) },
            )
          }
    CsvWriter.write(requisiteRows, dir.resolve("requisites.csv").toFile())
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
      "column",
      "learning_outcomes",
    )
}
