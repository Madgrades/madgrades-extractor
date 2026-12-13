package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

class CatalogTest {
  private val fixtures: Path = Paths.get("src/test/resources/catalog/fixtures")

  @TempDir lateinit var temp: Path

  private fun read(edition: String, page: Int): CourseEntries =
    CourseEntryReader.read(CatalogText.read(fixtures.resolve("$edition-p$page.pdf").toFile(), page))

  @Test
  fun `editions are named for their academic year and number`() {
    assertThat(CatalogIssue.fromName("2025-26.1")).isEqualTo(CatalogIssue("2025-26", 1))
    assertThat(CatalogIssue.fromName("2017-18.3")).isEqualTo(CatalogIssue("2017-18", 3))
    assertThat(CatalogIssue.fromName("2025-27.1")).isNull()
    assertThat(CatalogIssue.fromName("2025-26-fall")).isNull()
    val issue = CatalogIssue("2025-26", 2)
    assertThat(issue.name).isEqualTo("2025-26.2")
    assertThat(issue.editionId).isEqualTo("guide-catalog:ay:2025-26:2")
    assertThat(issue.periodId).isEqualTo("ay:2025-26")
    assertThat(CatalogIssue("2025-26", 2)).isGreaterThan(CatalogIssue("2025-26", 1))
  }

  @Test
  fun `last taught becomes a term code`() {
    assertThat(Catalog.termCode("Fall 2017")).isEqualTo(1182)
    assertThat(Catalog.termCode("Spring 2017")).isEqualTo(1174)
    assertThat(Catalog.termCode("Summer 2025")).isEqualTo(1256)
    assertThat(Catalog.termCode("sometime")).isNull()
    assertThat(Catalog.termCode(null)).isNull()
  }

  @Test
  fun `designations get the codes students filter on`() {
    assertThat(Designations.parse("Gen Ed - Quantitative Reasoning Part A").code).isEqualTo("QR-A")
    assertThat(Designations.parse("Gen Ed - Communication Part B").code).isEqualTo("COMM-B")
    assertThat(Designations.parse("Breadth - Either Humanities or Social Science").code)
      .isEqualTo("H|S")
    assertThat(Designations.parse("Breadth - Natural Science").code).isEqualTo("N")
    assertThat(Designations.parse("Level - Advanced").code).isEqualTo("Advanced")
    assertThat(Designations.parse("Ethnic St - Counts toward Ethnic Studies requirement").code)
      .isEqualTo("ETHNIC")
    assertThat(Designations.parse("Frgn Lang - 2nd semester language course").code)
      .isEqualTo("FL-2")
    assertThat(Designations.parse("Grad 50% - Counts toward 50% graduate coursework").code).isNull()
    assertThat(Designations.parse("Honors - Honors Optional (%)").code).isEqualTo("%")
    assertThat(Designations.parse("no category here"))
      .isEqualTo(Designation("", "no category here", null, false))
  }

  @Test
  fun `only a line that names some sections is section specific`() {
    // The catalog prints no "some sections" on Honors Optional, so none is read into it.
    assertThat(Designations.parse("Honors - Honors Optional (%)").sectionSpecific).isFalse()
    assertThat(
        Designations.parse("Workplace - Workplace Experience in some sections").sectionSpecific
      )
      .isTrue()
  }

  @Test
  fun `2026-27 comm and qr lines get the same codes as the older gen ed lines`() {
    assertThat(Designations.parse("Comm QR - Communication A").code).isEqualTo("COMM-A")
    assertThat(Designations.parse("Comm QR - Communication B").code).isEqualTo("COMM-B")
    assertThat(Designations.parse("Comm QR - Quantitative Reasoning A").code).isEqualTo("QR-A")
    assertThat(Designations.parse("Comm QR - Quantitative Reasoning B").code).isEqualTo("QR-B")
  }

  @Test
  fun `a two-choice breadth gets both codes with or without either`() {
    for ((either, plain) in
      listOf(
        "Either Humanities or Social Science" to "Humanities or Social Science",
        "Either Biological Science or Social Science" to "Biological Science or Social Science",
        "Either Humanities or Natural Science" to "Humanities or Natural Science",
        "Either Social Science or Natural Science" to "Social Science or Natural Science",
      )) {
      assertThat(Designations.parse("Breadth - $plain").code)
        .isEqualTo(Designations.parse("Breadth - $either").code)
    }
    assertThat(Designations.parse("Breadth - Humanities or Social Science").code).isEqualTo("H|S")
    assertThat(Designations.parse("Breadth - Biological Science or Social Science").code)
      .isEqualTo("S|B")
  }

  @Test
  fun `core gened lines have no code`() {
    assertThat(Designations.parse("Core GenEd - Communication & Literacy").code).isNull()
    assertThat(Designations.parse("Core GenEd - Mathematics & Quantitative Reasoning").code)
      .isNull()
  }

  @Test
  fun `copies that disagree keep the fuller one and are listed`() {
    // ASIAN/RELIG ST 444 prints under RELIG ST without its Learning Outcomes.
    val asian = read("2025-26-fall", 255)
    val religSt = read("2025-26-fall", 2662)
    val entries =
      CourseEntries(
        asian.entries + religSt.entries,
        emptyMap(),
        asian.unassignedLines + religSt.unassignedLines,
        asian.totalLines + religSt.totalLines,
        emptyList(),
      )

    val catalog = Catalog.build(CatalogIssue("2025-26", 1), entries, known = null)

    val sufism = catalog.courses.single { it.entry.code == "ASIAN/RELIG ST 444" }
    assertThat(sufism.entry.learningOutcomes).isNotNull()
    assertThat(sufism.sections).containsExactly("ASIAN", "RELIG ST")
    assertThat(catalog.disagreements).isEmpty()
    assertThat(catalog.problems).isEmpty()
  }

  @Test
  fun `known courses report unknown subjects and unresolved requisites`() {
    val known = KnownCourses(setOf("COMP SCI"), setOf("COMP SCI 302"))

    val catalog = Catalog.build(CatalogIssue("2025-26", 1), read("2025-26-fall", 665), known)
    assertThat(catalog.unknownSubjects).isNotEmpty()
    assertThat(catalog.unknownSubjects).doesNotContain("COMP SCI")
    assertThat(catalog.unresolved.keys).doesNotContain("COMP SCI 302")
    assertThat(CatalogCoverage.report(listOf(catalog)))
      .contains("Subjects Madgrades has no sections for")
  }

  @Test
  fun `count changes between editions are listed for review`() {
    val one = Catalog.build(CatalogIssue("2025-26", 1), read("2025-26-fall", 22), null)
    val none =
      Catalog.build(
        CatalogIssue("2025-26", 2),
        CourseEntries(emptyList(), emptyMap(), 0, 0, emptyList()),
        null,
      )
    assertThat(Catalog.compareCounts(one, one)).isEmpty()
    assertThat(Catalog.compareCounts(one, none)).isEmpty()
    val bigger =
      Catalog.build(
        CatalogIssue("2025-26", 2),
        read("2025-26-fall", 22).let { it.copy(entries = it.entries + it.entries + it.entries) },
        null,
      )
    assertThat(Catalog.compareCounts(one, bigger)).isEmpty()
    assertThat(Catalog.compareCounts(one, bigger, slack = 1)).isNotEmpty()
  }

  @Test
  fun `the catalog command writes the raw layer, which clean reads alone`() {
    val pdf = temp.resolve("in/2025-26.1.pdf")
    Files.createDirectories(pdf.parent)
    Files.copy(fixtures.resolve("2025-26-fall-p665.pdf"), pdf)
    val raw = temp.resolve("raw")

    val code = CommandLine(MadgradesExtractor()).execute("catalog", "-o", "$raw", "$pdf")

    assertThat(code).isEqualTo(0)
    fun names(dir: Path) =
      Files.list(dir).use { f -> f.map { it.fileName.toString() }.sorted().toList() }
    assertThat(names(raw.resolve("2025-26.1"))).containsExactly("entries.csv", "toc.csv")
    Files.delete(pdf)
    val clean = temp.resolve("clean")
    val result = CatalogRun.clean(raw, clean)
    assertThat(result.problems).isEmpty()
    assertThat(names(clean.resolve("2025-26.1")))
      .containsExactly(
        "courses.csv",
        "designations.csv",
        "listings.csv",
        "requisite_edges.csv",
        "requisites.csv",
        "requisites.jsonl",
      )
    assertThat(String(Files.readAllBytes(clean.resolve("coverage.md")))).contains("2025-26.1")
  }

  @Test
  fun `a raw folder not named for an edition is refused`() {
    Files.createDirectories(temp.resolve("raw/2025-26-fall"))
    assertThrows<IllegalArgumentException> {
      CatalogRun.clean(temp.resolve("raw"), temp.resolve("clean"))
    }
  }

  @Test
  fun `dump text prints lines with page and column`() {
    val pdf = temp.resolve("2025-2026-fall-courses.pdf")
    Files.copy(fixtures.resolve("2025-26-fall-p22.pdf"), pdf)
    val printed = ByteArrayOutputStream()
    val stdout = System.out
    System.setOut(PrintStream(printed))
    try {
      assertThat(CommandLine(MadgradesExtractor()).execute("catalog", "--dump-text", "$pdf"))
        .isEqualTo(0)
    } finally {
      System.setOut(stdout)
    }
    assertThat(printed.toString()).contains("1:1# ACTUARIAL SCIENCE")
  }

  @Test
  fun `an unnamed edition is refused`() {
    val pdf = temp.resolve("catalog.pdf")
    Files.copy(fixtures.resolve("2025-26-fall-p22.pdf"), pdf)
    assertThat(CommandLine(MadgradesExtractor()).execute("catalog", "$pdf")).isNotEqualTo(0)
  }
}
