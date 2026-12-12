package com.madgrades.extractor.programs

import com.madgrades.extractor.catalog.CatalogIssue
import com.madgrades.extractor.csv.CsvWriter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** The clean step for undergraduate Guide programs: raw/guide-programs/<edition>/ to clean/. */
object ProgramRun {
  /** Cleans each edition folder of [raw] into the same folder name under [output]. */
  fun clean(raw: Path, output: Path) {
    for (dir in raw.listDirectoryEntries().filter { it.isDirectory() }.sortedBy { it.name }) {
      requireNotNull(CatalogIssue.fromName(dir.name)) {
        "$dir: not named for an edition, like 2025-26.1"
      }
      val programs = ProgramParser.parse(ProgramRaw.read(dir))
      write(programs, output.resolve(dir.name))
      val located = programs.programs.count { it.line > 0 }
      val ruled = programs.groups.count { it.rule != null }
      val share = 100.0 * ruled / programs.groups.size.coerceAtLeast(1)
      println(
        "${dir.name}: ${programs.programs.size} programs, $located found in the text, " +
          "${programs.groups.size} requirement groups (${"%.1f".format(share)}% with a rule), " +
          "${programs.items.size} items"
      )
    }
  }

  fun write(programs: Programs, dir: Path) {
    Files.createDirectories(dir)
    CsvWriter.write(
      listOf(
        listOf(
          "program",
          "name",
          "kind",
          "degree",
          "qualifier",
          "parent",
          "option",
          "school",
          "page",
          "found",
        )
      ) +
        programs.programs.map {
          listOf(
            it.number.toString(),
            it.name,
            it.kind,
            it.degree,
            it.qualifier,
            it.parent,
            it.option,
            it.school,
            it.page.toString(),
            (it.line > 0).toString(),
          )
        },
      dir.resolve("programs.csv").toFile(),
    )
    CsvWriter.write(
      listOf(
        listOf(
          "program",
          "group",
          "section",
          "label",
          "rule",
          "rule_count",
          "credits_min",
          "credits_max",
          "page",
          "column",
        )
      ) +
        programs.groups.map {
          listOf(
            it.program.toString(),
            it.group.toString(),
            it.section,
            it.label,
            it.rule?.name.orEmpty(),
            it.rule?.count?.toString().orEmpty(),
            it.credits?.min?.let(::number).orEmpty(),
            it.credits?.max?.let(::number).orEmpty(),
            it.page.toString(),
            it.column.toString(),
          )
        },
      dir.resolve("requirement_groups.csv").toFile(),
    )
    CsvWriter.write(
      listOf(
        listOf(
          "program",
          "group",
          "item",
          "alternative",
          "courses",
          "title",
          "credits_min",
          "credits_max",
          "page",
          "column",
        )
      ) +
        programs.items.map {
          listOf(
            it.program.toString(),
            it.group.toString(),
            it.item.toString(),
            it.alternative.toString(),
            it.courses.joinToString(" & "),
            it.title,
            it.credits?.min?.let(::number).orEmpty(),
            it.credits?.max?.let(::number).orEmpty(),
            it.page.toString(),
            it.column.toString(),
          )
        },
      dir.resolve("requirement_items.csv").toFile(),
    )
    CsvWriter.write(
      listOf(listOf("program", "group", "subject", "from", "to")) +
        programs.ranges.map {
          listOf(
            it.program.toString(),
            it.group.toString(),
            it.subject,
            it.from.toString(),
            it.to?.toString().orEmpty(),
          )
        },
      dir.resolve("requirement_ranges.csv").toFile(),
    )
  }

  private fun number(value: Double) =
    if (value == Math.floor(value)) value.toInt().toString() else value.toString()
}
