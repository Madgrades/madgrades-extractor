package com.madgrades.extractor.cdr

import com.madgrades.extractor.catalog.CatalogLine
import com.madgrades.extractor.catalog.CatalogText
import com.madgrades.extractor.catalog.Word
import com.madgrades.extractor.csv.CsvWriter
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import org.apache.commons.csv.CSVFormat
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters

/**
 * The Universities of Wisconsin's Institutional List of CDR Major Codes: each major's CDR code, its
 * 2020 CIP code and the degrees it grants at each level.
 */
object MajorCodes {
  /** The degree level columns, by the header word each sits under, in the order printed. */
  val LEVELS =
    linkedMapOf(
      "Associate" to "associate",
      "Bachelors" to "bachelors",
      "Masters" to "masters",
      "Specialist" to "education_specialist",
      "Practice" to "doctorate_practice",
      "Doctorate" to "doctorate",
      "Professional" to "professional",
    )

  val RAW_COLUMNS =
    listOf("page", "unit", "cip_code", "major_code", "major_name", "abbreviation") + LEVELS.values

  private val ROW = Regex("""^[A-Z]{3} \d{6} \d{5} """)
  private val EDITION = Regex("""^(\d{4}-\d{2})\.(\d+)$""")

  /** A degree sits under a header starting at most this far right of it. */
  private const val SLACK = 8f

  /**
   * Reads the list's rows as printed: the unit, codes, name and abbreviation, and the degree
   * letters under each level's header, found on each page's header lines.
   */
  fun readRaw(lines: List<CatalogLine>): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var levels = emptyList<Pair<String, Float>>()
    var abbreviation = Float.MAX_VALUE
    for (line in lines) {
      for (word in line.words) {
        if (word.text == "Abbrev") abbreviation = word.x
      }
      val found = line.words.filter { it.text in LEVELS.keys && it.text != "Doctorate" }
      val doctorate = line.words.filter { it.text == "Doctorate" }
      // "Doctorate" heads two columns: the clinical one, under "Clinical/Professional", whose words
      // sit on lines of their own, and the research one, on the line with "Associate".
      if (found.any { it.text == "Associate" }) {
        levels =
          (levels.filter { it.first in setOf("Specialist", "Practice") } +
              (found + doctorate).map { it.text to it.x })
            .sortedBy { it.second }
      } else if (found.isNotEmpty()) {
        val texts = found.map { it.text }.toSet()
        levels =
          (levels.filter { it.first !in texts } + found.map { it.text to it.x }).sortedBy {
            it.second
          }
      }
      if (!ROW.containsMatchIn(line.text)) continue
      val words = line.words
      val name = words.drop(3).filter { it.x < abbreviation - SLACK }
      val rest = words.drop(3 + name.size)
      val firstLevel = levels.firstOrNull()?.second ?: Float.MAX_VALUE
      val abbrev = rest.filter { it.x < firstLevel - SLACK }
      val degrees = rest.drop(abbrev.size)
      val cells = levels.map { it.first }.associateWith { mutableListOf<String>() }
      for (degree in degrees) {
        val level = levels.lastOrNull { it.second <= degree.x + SLACK }?.first ?: continue
        cells.getValue(level).add(degree.text)
      }
      rows +=
        listOf(
          line.source.page.toString(),
          words[0].text,
          words[1].text,
          words[2].text,
          join(name),
          join(abbrev),
        ) + LEVELS.keys.map { cells[it]?.joinToString(" ").orEmpty() }
    }
    return rows
  }

  private fun join(words: List<Word>) = words.joinToString(" ") { it.text }

  fun writeRaw(rows: List<List<String>>, file: Path) {
    Files.createDirectories(file.parent)
    CsvWriter.write(listOf(RAW_COLUMNS) + rows, file.toFile())
  }

  /**
   * Cleans each raw `<edition>.csv` in [raw] into [output]: one row per major and degree, its CIP
   * code dotted as `05.0201`. Returns problems: an edition not named for its year, a CIP code that
   * isn't six digits.
   */
  fun clean(raw: Path, output: Path): List<String> {
    val problems = mutableListOf<String>()
    Files.createDirectories(output)
    for (file in raw.listDirectoryEntries("*.csv").sortedBy { it.name }) {
      val name = file.name.removeSuffix(".csv")
      val edition = EDITION.matchEntire(name)
      if (edition == null) {
        problems += "$file: not named for an edition, like 2025-26.1.csv"
        continue
      }
      val rows = mutableListOf<List<String>>()
      for (r in records(file)) {
        val cip = r.getValue("cip_code")
        if (!Regex("""\d{6}""").matches(cip)) problems += "$name: CIP code $cip"
        for (level in LEVELS.values) {
          for (degree in r.getValue(level).split(" ").filter { it.isNotEmpty() }) {
            rows +=
              listOf(
                edition.groupValues[1],
                r.getValue("unit"),
                "${cip.take(2)}.${cip.drop(2)}",
                r.getValue("major_code"),
                r.getValue("major_name"),
                r.getValue("abbreviation"),
                level,
                degree,
                r.getValue("page"),
              )
          }
        }
      }
      CsvWriter.write(
        listOf(CLEAN_COLUMNS) + rows,
        output.resolve("$name.csv").toFile(),
      )
    }
    return problems
  }

  val CLEAN_COLUMNS =
    listOf(
      "academic_year",
      "unit",
      "cip_code",
      "major_code",
      "major_name",
      "abbreviation",
      "level",
      "degree",
      "page",
    )

  private fun records(path: Path): List<Map<String, String>> {
    val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    return Files.newBufferedReader(path).use { reader -> format.parse(reader).map { it.toMap() } }
  }
}

/** `madgrades-extractor cdr-major-codes`: reads the CDR major codes list into its raw layer. */
@Command(
  name = "cdr-major-codes",
  mixinStandardHelpOptions = true,
  description =
    [
      "Reads Institutional Lists of CDR Major Codes, each named for its edition like " +
        "2025-26.1.pdf, into <edition>.csv: each row as printed, its degrees under each level."
    ],
)
class MajorCodesCommand : Callable<Int> {
  @Parameters(paramLabel = "PDF", description = ["Lists named like 2025-26.1.pdf."])
  private lateinit var inputs: List<File>

  @Option(
    names = ["-o", "--output-dir"],
    description = ["Directory to write each edition's CSV to."],
    defaultValue = ".",
  )
  private lateinit var output: File

  override fun call(): Int {
    for (pdf in inputs) {
      val name = pdf.name.removeSuffix(".pdf")
      require(Regex("""^\d{4}-\d{2}\.\d+$""").matches(name)) {
        "$pdf: not named for an edition, like 2025-26.1.pdf"
      }
      val rows = MajorCodes.readRaw(CatalogText.read(pdf, columns = false))
      MajorCodes.writeRaw(rows, output.toPath().resolve("$name.csv"))
      println("$name: ${rows.size} majors")
    }
    return 0
  }
}
