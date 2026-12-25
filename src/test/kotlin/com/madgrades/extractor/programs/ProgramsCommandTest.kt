package com.madgrades.extractor.programs

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

class ProgramsCommandTest {
  @TempDir lateinit var temp: Path

  private val fixture = Paths.get("src/test/resources/programs/fixtures/2026-27.2-p105.pdf")

  @Test
  fun `writes each edition's raw folder, which clean reads into programs`() {
    val pdf = Files.copy(fixture, temp.resolve("2026-27.2.pdf"))
    val raw = temp.resolve("raw")

    val code =
      CommandLine(MadgradesExtractor()).execute("programs", "-o", raw.toString(), pdf.toString())

    assertThat(code).isEqualTo(0)
    assertThat(raw.resolve("2026-27.2").listDirectoryEntries().map { it.name })
      .containsExactly("toc.csv", "headings.csv", "prose.csv", "table_lines.csv", "marks.csv")
    ProgramRun.clean(raw, temp.resolve("clean"))
    assertThat(temp.resolve("clean/2026-27.2").listDirectoryEntries().map { it.name })
      .containsExactly(
        "programs.csv",
        "requirement_groups.csv",
        "requirement_items.csv",
        "requirement_ranges.csv",
      )
  }

  @Test
  fun `refuses a PDF not named for its edition`() {
    val pdf = Files.copy(fixture, temp.resolve("undergrad.pdf"))
    val code =
      CommandLine(MadgradesExtractor())
        .execute("programs", "-o", temp.resolve("raw").toString(), pdf.toString())
    assertThat(code).isNotEqualTo(0)
  }

  @Test
  fun `clean refuses a folder not named for its edition`() {
    Files.createDirectories(temp.resolve("raw/undergrad"))
    assertThrows<IllegalArgumentException> {
      ProgramRun.clean(temp.resolve("raw"), temp.resolve("clean"))
    }
  }

  @Test
  fun `reads credits cells`() {
    assertThat(Credits.parse("3")).isEqualTo(Credits(3.0, 3.0))
    assertThat(Credits.parse("41-50")).isEqualTo(Credits(41.0, 50.0))
    assertThat(Credits.parse("0.5")?.toString()).isEqualTo("0.5")
    assertThat(Credits.parse("3-4")?.toString()).isEqualTo("3-4")
    assertThat(Credits.parse("Varies")).isNull()
  }
}
