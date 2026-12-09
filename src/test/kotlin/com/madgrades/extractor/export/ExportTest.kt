package com.madgrades.extractor.export

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.MadgradesExtractor
import com.madgrades.extractor.normalize.Tables
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.DriverManager
import kotlin.io.path.createDirectories
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine

/** Exports the normalize goldens and checks what comes out. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExportTest {

  private val tables = Paths.get("src/test/resources/normalize/goldens")
  private lateinit var output: Path

  @BeforeAll
  fun exportOnce(@TempDir dir: Path) {
    output = dir
    export(tables, output)
  }

  private fun <T> query(sql: String, read: (java.sql.ResultSet) -> T): T =
    DriverManager.getConnection("jdbc:sqlite:${output.resolve(DATABASE)}").use { db ->
      db.createStatement().use { statement ->
        statement.executeQuery(sql).use { result ->
          result.next()
          read(result)
        }
      }
    }

  /** Data rows across a partitioned table's per-term files. */
  private fun goldenRows(table: String): Int =
    Files.list(tables.resolve(table)).use { files ->
      files.mapToInt { it.readLines().size - 1 }.sum()
    }

  @Test
  fun `writes a CSV per table, the database and the data package`() {
    assertThat(Files.list(output).use { files -> files.map { it.fileName.toString() }.toList() })
      .containsExactlyElementsIn(Tables.ALL.map { "${it.name}.csv" } + DATABASE + DATA_PACKAGE)
  }

  @Test
  fun `a table's CSV combines every term`() {
    assertThat(output.resolve("grades.csv").readLines().size - 1).isEqualTo(goldenRows("grades"))
  }

  @Test
  fun `the database has every row`() {
    assertThat(query("SELECT count(*) FROM grades") { it.getInt(1) })
      .isEqualTo(goldenRows("grades"))
  }

  @Test
  fun `numbers are stored as numbers`() {
    assertThat(
        query("SELECT typeof(term_code), typeof(a_pct) FROM grades") {
          it.getString(1) + " " + it.getString(2)
        }
      )
      .isEqualTo("integer real")
  }

  @Test
  fun `provenance columns are exported as integers`() {
    assertThat(
        query(
          "SELECT typeof(pdf_page), typeof(raw_csv_line), typeof(clean_csv_line), " +
            "pdf_page, raw_csv_line, clean_csv_line FROM grades WHERE term_code = 1264 " +
            "ORDER BY clean_csv_line LIMIT 1"
        ) {
          listOf(
            it.getString(1),
            it.getString(2),
            it.getString(3),
            it.getInt(4).toString(),
            it.getInt(5).toString(),
            it.getInt(6).toString(),
          )
        }
      )
      .containsExactly("integer", "integer", "integer", "1", "2", "2")
      .inOrder()
  }

  @Test
  fun `codes keep their leading zeros`() {
    assertThat(query("SELECT section FROM grades ORDER BY section LIMIT 1") { it.getString(1) })
      .startsWith("0")
  }

  @Test
  fun `booleans are stored as 1 or 0`() {
    assertThat(query("SELECT DISTINCT mon FROM meetings ORDER BY mon DESC") { it.getInt(1) })
      .isEqualTo(1)
  }

  @Test
  fun `blank values are NULL`() {
    assertThat(query("SELECT count(*) FROM grades WHERE section_extra IS NULL") { it.getInt(1) })
      .isGreaterThan(0)
  }

  @Test
  fun `each table's key is indexed`() {
    assertThat(
        query("SELECT count(*) FROM sqlite_master WHERE type = 'index' AND name = 'sections_0'") {
          it.getInt(1)
        }
      )
      .isEqualTo(1)
  }

  @Test
  fun `the data package describes every column`() {
    assertThat(output.resolve(DATA_PACKAGE).readText())
      .contains("\"description\": \"${Tables.GRADES.allColumns.last().description}\"")
  }

  @Test
  fun `the data package lists every table`() {
    assertThat(
        Regex(""""path": "(\w+)\.csv"""").findAll(dataPackage()).map { it.groupValues[1] }.toList()
      )
      .containsExactlyElementsIn(Tables.ALL.map { it.name })
      .inOrder()
  }

  @Test
  fun `every column has a description`() {
    assertThat(Tables.ALL.flatMap { it.allColumns }.filter { it.description.isBlank() }).isEmpty()
  }

  @Test
  fun `a table file with other columns is rejected`(@TempDir dir: Path) {
    copyGoldens(dir)
    dir.resolve("subjects.csv").writeText("subject_code,something_else\n1,x\n")

    assertThrows<IllegalArgumentException> { export(dir, dir.resolve("out")) }
  }

  @Test
  fun `a missing table is rejected`(@TempDir dir: Path) {
    assertThrows<IllegalArgumentException> { export(dir, dir.resolve("out")) }
  }

  @Test
  fun `a missing per-term table is rejected`(@TempDir dir: Path) {
    copyGoldens(dir)
    Files.walk(dir.resolve("grades")).sorted(Comparator.reverseOrder()).forEach(Files::delete)

    assertThrows<IllegalArgumentException> { export(dir, dir.resolve("out")) }
  }

  @Test
  fun `the command exits zero`(@TempDir dir: Path) {
    assertThat(CommandLine(MadgradesExtractor()).execute("export", "-o", "$dir", "$tables"))
      .isEqualTo(0)
  }

  private fun copyGoldens(dir: Path) {
    Files.walk(tables).use { files ->
      files.forEach { source ->
        val target = dir.resolve(tables.relativize(source).toString())
        if (Files.isDirectory(source)) target.createDirectories() else Files.copy(source, target)
      }
    }
  }
}
