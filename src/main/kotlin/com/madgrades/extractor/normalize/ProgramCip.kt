package com.madgrades.extractor.normalize

import com.madgrades.extractor.csv.CsvWriter
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.math.abs
import org.apache.commons.csv.CSVFormat

/**
 * Links each Guide major to its CIP code through the CDR major codes list, by rules alone:
 *
 * - names compare case-folded, "&" read as "and", dashes and other punctuation as spaces;
 * - a major `Name, BS` (or `Business: Accounting, BBA`) matches UW-Madison's (unit `MSN`) majors
 *   named `Name` that grant a `BS` under the bachelors level, and links when they share one CIP
 *   code;
 * - a named option takes the link of the nearest major before it named for its parent;
 * - each Guide edition uses the list of its own academic year, or else the nearest year's.
 *
 * Writes `program_cip/<edition>.csv`, a row for every major and option, unlinked ones with the
 * reason, and returns a line per edition with the share of majors linked.
 */
object ProgramCip {
  val COLUMNS =
    listOf(
      "program",
      "name",
      "kind",
      "degree",
      "cdr_edition_id",
      "cip_code",
      "major_code",
      "status",
      "reason",
    )

  private val EDITION = Regex("""^(\d{4})-(\d{2})\.(\d+)$""")

  fun write(clean: Path, output: Path): List<String> {
    val programs = clean.resolve("guide-programs")
    val cdr = clean.resolve("cdr-major-codes")
    if (!programs.isDirectory() || !cdr.isDirectory()) return emptyList()
    val lists =
      cdr.listDirectoryEntries("*.csv").associate { file ->
        val edition =
          requireNotNull(EDITION.matchEntire(file.name.removeSuffix(".csv"))) { "$file" }
        val year = edition.groupValues[1].toInt()
        (year to edition.groupValues[3].toInt()) to file
      }
    val report = mutableListOf<String>()
    for (dir in programs.listDirectoryEntries().filter { it.isDirectory() }.sortedBy { it.name }) {
      val edition = requireNotNull(EDITION.matchEntire(dir.name)) { "$dir" }
      val year = edition.groupValues[1].toInt()
      // The same year's latest list, or else the nearest year's, an earlier one on a tie.
      val nearest =
        lists.keys.minByOrNull { (y, n) -> abs(y - year) * 1000 + (if (y > year) 500 else 0) - n }
      val list = nearest?.let { lists.getValue(it) } ?: continue
      val listYear = "${nearest.first}-${((nearest.first + 1) % 100).toString().padStart(2, '0')}"
      val listId = "cdr-major-codes:ay:$listYear:${nearest.second}"
      val majors = HashMap<Pair<String, String>, MutableSet<Pair<String, String>>>()
      for (r in read(list)) {
        if (r.getValue("unit") != "MSN" || r.getValue("level") != "bachelors") continue
        majors
          .getOrPut(key(r.getValue("major_name")) to r.getValue("degree")) { mutableSetOf() }
          .add(r.getValue("cip_code") to r.getValue("major_code"))
      }
      val rows = mutableListOf<List<String>>()
      val links = mutableListOf<Pair<String, List<String>>>()
      var linked = 0
      var total = 0
      for (p in read(dir.resolve("programs.csv"))) {
        val kind = p.getValue("kind")
        if (kind != "major" && kind != "option") continue
        val name = p.getValue("name")
        val degree = p.getValue("degree")
        val cells =
          if (kind == "major") {
            total++
            val base = name.substringBeforeLast(", ")
            val found = majors[key(base) to degree].orEmpty()
            val cells =
              when (found.map { it.first }.toSet().size) {
                1 -> {
                  linked++
                  listOf(found.first().first, found.joinToString(" ") { it.second }, "linked", "")
                }
                0 -> listOf("", "", "unlinked", "no MSN bachelors major named so grants a $degree")
                else -> listOf("", "", "unlinked", "named majors have different CIP codes")
              }
            links += key(base) to cells
            cells
          } else {
            val parent = p.getValue("parent")
            val link = links.lastOrNull { it.first == key(parent) }?.second
            when {
              link == null -> listOf("", "", "unlinked", "no major before it named $parent")
              link[2] == "linked" -> listOf(link[0], link[1], "inherited", "")
              else -> listOf("", "", "unlinked", "its parent major is unlinked")
            }
          }
        rows += listOf(p.getValue("program"), name, kind, degree, listId) + cells
      }
      val file = output.resolve("program_cip/${dir.name}.csv")
      Files.createDirectories(file.parent)
      CsvWriter.write(
        listOf(listOf("edition_id", "period_id") + COLUMNS) +
          rows.map {
            listOf(
              "guide-catalog:ay:${year}-${edition.groupValues[2]}:${edition.groupValues[3]}",
              "ay:$year-${edition.groupValues[2]}",
            ) + it
          },
        file.toFile(),
      )
      val share = if (total == 0) 0.0 else 100.0 * linked / total
      report +=
        "${dir.name}: $linked of $total majors linked to a CIP code (${"%.1f".format(share)}%)"
    }
    return report
  }

  /** A name compared: case-folded, "&" as "and", dashes and punctuation as spaces. */
  fun key(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFKC)
      .uppercase()
      .replace("&", " AND ")
      .replace(Regex("""[^A-Z0-9]+"""), " ")
      .trim()

  private fun read(file: Path): List<Map<String, String>> {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    return Files.newBufferedReader(file).use { reader -> format.parse(reader).map { it.toMap() } }
  }
}
