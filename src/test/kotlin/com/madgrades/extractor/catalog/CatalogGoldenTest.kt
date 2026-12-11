package com.madgrades.extractor.catalog

import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * Runs each catalog fixture (one real page cut from a Guide edition, named `<edition>-p<printed
 * page>.pdf`) through the reader and parser and compares every table it writes, plus its problems,
 * with the goldens.
 *
 * The pages cover a subject heading mid-page and in the right column, headers that wrap before the
 * dash, after a slash or hyphen and at a space, a nine-way cross-listing, listings numbered inside
 * the header, a typo in a header, one-digit course numbers, entries with no description, long
 * requisites, exclusions, section-specific designations, and the two copies of a cross-listed
 * course that disagree. CourseLeaf never breaks an entry across columns or pages in any edition
 * read so far, so no fixture can show one; the reader would carry it on, as it reads the columns as
 * one stream.
 *
 * Run with `UPDATE_GOLDENS=1` to rewrite the goldens, then review the diff.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CatalogGoldenTest {
  private val fixtures: Path = Paths.get("src/test/resources/catalog/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/catalog/goldens")

  @TempDir lateinit var temp: Path

  fun fixtures(): List<String> =
    Files.list(fixtures).use { files ->
      files.map { it.fileName.toString().removeSuffix(".pdf") }.sorted().toList()
    }

  @ParameterizedTest
  @MethodSource("fixtures")
  fun `tables match their goldens`(stem: String) {
    val match = Regex("""^(\d{4}-\d{2}-(?:fall|spring))-p(\d+)$""").find(stem)
    assertWithMessage("fixture name $stem").that(match).isNotNull()
    val output = temp.resolve(stem)
    val folder = match!!.groupValues[1]
    val issue = CatalogIssue(folder.take(7), if (folder.endsWith("fall")) 1 else 2)
    val lines =
      CatalogText.read(fixtures.resolve("$stem.pdf").toFile(), match.groupValues[2].toInt())
    // Through the raw layer and back, as `catalog` and then `clean` would.
    CatalogRaw.write(CourseEntryReader.readRaw(lines), output)
    val catalog =
      Catalog.build(issue, CourseEntryReader.parse(CatalogRaw.read(output)), known = null)
    CatalogRun.write(catalog, output)
    Files.write(
      output.resolve("problems.txt"),
      (catalog.problems + catalog.disagreements).joinToString("") { "$it\n" }.toByteArray(),
    )

    val expected = goldens.resolve(stem)
    for (name in
      listOf(
        "courses.csv",
        "listings.csv",
        "designations.csv",
        "requisites.jsonl",
        "requisites.csv",
        "requisite_edges.csv",
        "entries.csv",
        "toc.csv",
        "problems.txt",
      )) {
      val actual = String(Files.readAllBytes(output.resolve(name)))
      if (System.getenv("UPDATE_GOLDENS") == "1") {
        Files.createDirectories(expected)
        Files.write(expected.resolve(name), actual.toByteArray())
        continue
      }
      assertWithMessage("$stem/$name (run with UPDATE_GOLDENS=1 after an intended change)")
        .that(actual)
        .isEqualTo(String(Files.readAllBytes(expected.resolve(name))))
    }
  }
}
