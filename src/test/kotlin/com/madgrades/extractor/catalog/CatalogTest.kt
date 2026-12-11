package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

class CatalogTest {
  private val fixtures: Path = Paths.get("src/test/resources/catalog/fixtures")

  @TempDir lateinit var temp: Path

  private fun read(edition: String, page: Int): CourseEntries =
    CourseEntryReader.read(CatalogText.read(fixtures.resolve("$edition-p$page.pdf").toFile(), page))

  @Test
  fun `editions are named from Guide file names and archive folders`() {
    assertThat(CatalogIssue.fromFileName("2025-2026-fall-courses.pdf"))
      .isEqualTo(CatalogIssue("2025-26", "fall"))
    assertThat(CatalogIssue.fromFileName("2026-27-fall-courses.pdf"))
      .isEqualTo(CatalogIssue("2026-27", "fall"))
    assertThat(CatalogIssue.fromFileName("2019-2020-Spring-Courses.pdf"))
      .isEqualTo(CatalogIssue("2019-20", "spring"))
    assertThat(CatalogIssue.fromFileName("2019-2021-fall-courses.pdf")).isNull()
    assertThat(CatalogIssue.fromFileName("2025-2026-fall-undergrad.pdf")).isNull()
    assertThat(CatalogIssue.fromFolderName("2017-18-spring"))
      .isEqualTo(CatalogIssue("2017-18", "spring"))
    assertThat(CatalogIssue.fromFolderName(null)).isNull()
    assertThat(CatalogIssue("2025-26", "fall").name).isEqualTo("2025-26-fall")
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
    val honors = Designations.parse("Honors - Honors Optional (%)")
    assertThat(honors.code).isEqualTo("%")
    assertThat(honors.sectionSpecific).isTrue()
    assertThat(
        Designations.parse("Workplace - Workplace Experience in some sections").sectionSpecific
      )
      .isTrue()
    assertThat(Designations.parse("no category here"))
      .isEqualTo(Designation("", "no category here", null, false))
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

    val catalog = Catalog.build(CatalogIssue("2025-26", "fall"), entries, known = null)

    val sufism = catalog.courses.single { it.entry.code == "ASIAN/RELIG ST 444" }
    assertThat(sufism.entry.learningOutcomes).isNotNull()
    assertThat(sufism.sections).containsExactly("ASIAN", "RELIG ST")
    assertThat(catalog.disagreements).isEmpty()
    assertThat(catalog.problems).isEmpty()
  }

  @Test
  fun `known courses report unknown subjects and unresolved requisites`() {
    val tables = temp.resolve("tables")
    Files.createDirectories(tables.resolve("offerings"))
    Files.write(
      tables.resolve("subjects.csv"),
      "subject_code,abbreviation,name,short_description\n266,COMP SCI,COMPUTER SCIENCES,COMP SCI\n"
        .toByteArray(),
    )
    Files.write(
      tables.resolve("offerings/1262.csv"),
      "term_code,subject_code,course_number,offer,title,cross_listing,cross_listing_basis\n1262,266,302,,X,,\n"
        .toByteArray(),
    )
    val known = KnownCoursesReader.read(tables)
    assertThat(known.subjects).containsExactly("COMP SCI")
    assertThat(known.courses).containsExactly("COMP SCI 302")

    val catalog = Catalog.build(CatalogIssue("2025-26", "fall"), read("2025-26-fall", 665), known)
    assertThat(catalog.unknownSubjects).isNotEmpty()
    assertThat(catalog.unknownSubjects).doesNotContain("COMP SCI")
    assertThat(catalog.unresolved.keys).doesNotContain("COMP SCI 302")
    assertThat(CatalogCoverage.report(listOf(catalog)))
      .contains("Subjects Madgrades has no sections for")
  }

  @Test
  fun `count changes between editions are listed for review`() {
    val one = Catalog.build(CatalogIssue("2025-26", "fall"), read("2025-26-fall", 22), null)
    val none =
      Catalog.build(
        CatalogIssue("2025-26", "spring"),
        CourseEntries(emptyList(), emptyMap(), 0, 0, emptyList()),
        null,
      )
    assertThat(Catalog.compareCounts(one, one)).isEmpty()
    assertThat(Catalog.compareCounts(one, none)).isEmpty()
    val bigger =
      Catalog.build(
        CatalogIssue("2025-26", "spring"),
        read("2025-26-fall", 22).let { it.copy(entries = it.entries + it.entries + it.entries) },
        null,
      )
    assertThat(Catalog.compareCounts(one, bigger)).isEmpty()
    assertThat(Catalog.compareCounts(one, bigger, slack = 1)).isNotEmpty()
  }

  @Test
  fun `the catalog command writes each edition and a coverage report`() {
    val edition = temp.resolve("in/2025-26-fall")
    Files.createDirectories(edition)
    Files.copy(fixtures.resolve("2025-26-fall-p665.pdf"), edition.resolve("courses.pdf"))
    val out = temp.resolve("out")

    val code = CommandLine(MadgradesExtractor()).execute("catalog", "-o", "$out", "$edition")

    assertThat(code).isEqualTo(0)
    assertThat(
        Files.list(out.resolve("2025-26-fall")).use { f ->
          f.map { it.fileName.toString() }.sorted().toList()
        }
      )
      .containsExactly("courses.csv", "designations.csv", "listings.csv", "requisites.jsonl")
    assertThat(String(Files.readAllBytes(out.resolve("coverage.md")))).contains("2025-26-fall")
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
