package com.madgrades.extractor

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * Runs the packaged jar as a separate process, the way people use it: extract the fixture PDFs,
 * then clean, normalize and export the result. Runs after `package` (Maven failsafe), so it tests
 * the real jar.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JarEndToEndIT {

  private val fixtures: Path = Paths.get("src/test/resources/fixtures")
  private val goldens: Path = Paths.get("src/test/resources/goldens")
  private val work: Path = createTempDirectory("extractor-e2e")

  private data class Run(val exit: Int, val stderr: String)

  private lateinit var extract: Run
  private lateinit var clean: Run
  private lateinit var normalize: Run
  private lateinit var export: Run

  private fun jar(vararg args: String): Run {
    val java = Paths.get(System.getProperty("java.home"), "bin", "java").toString()
    val process =
      ProcessBuilder(listOf(java, "-jar", "target/madgrades-extractor.jar") + args)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(work.resolve("stderr-${args.firstOrNull()}.txt").toFile())
        .start()
    check(process.waitFor(5, TimeUnit.MINUTES)) { "jar ${args.toList()} timed out" }
    return Run(
      process.exitValue(),
      String(Files.readAllBytes(work.resolve("stderr-${args.firstOrNull()}.txt"))),
    )
  }

  @BeforeAll
  fun runTheJar() {
    extract = jar("-o", "${work.resolve("raw")}", "$fixtures")
    clean = jar("clean", "-o", "${work.resolve("clean")}", "${work.resolve("raw")}")
    normalize = jar("normalize", "-o", "${work.resolve("tables")}", "${work.resolve("clean")}")
    export = jar("export", "-o", "${work.resolve("export")}", "${work.resolve("tables")}")
  }

  /**
   * Each fixture's raw CSV and the golden it should equal, e.g. 1272-DIR.csv to
   * 1272-dir-p1-590.csv.
   */
  fun rawOutputs(): List<Pair<String, String>> =
    Files.list(fixtures).use { files ->
      files
        .map { it.fileName.toString().removeSuffix(".pdf") }
        .sorted()
        .toList()
        .map { stem ->
          val (term, kind) = stem.split("-")
          "$term-${if (kind == "grades") "PDGR" else "DIR"}.csv" to "$stem.csv"
        }
    }

  @Test
  fun `extracting exits zero`() {
    assertThat(extract.exit).isEqualTo(0)
  }

  @ParameterizedTest
  @MethodSource("rawOutputs")
  fun `extracted CSVs match the goldens`(output: Pair<String, String>) {
    assertThat(String(Files.readAllBytes(work.resolve("raw").resolve(output.first))))
      .isEqualTo(String(Files.readAllBytes(goldens.resolve(output.second))))
  }

  @Test
  fun `cleaning the extracted CSVs exits zero`() {
    assertThat(clean.exit).isEqualTo(0)
  }

  @Test
  fun `cleaning writes grades and dir files for each report`() {
    assertThat(
        Files.walk(work.resolve("clean")).use { files ->
          files
            .filter(Files::isRegularFile)
            .map { work.resolve("clean").relativize(it).toString() }
            .sorted()
            .toList()
        }
      )
      .containsExactly(
        "dir/1102.csv",
        "dir/1124.csv",
        "dir/1194.csv",
        "dir/1272.csv",
        "grades/1032.csv",
        "grades/1204.csv",
        "grades/1264.csv",
      )
      .inOrder()
  }

  @Test
  fun `normalizing the cleaned CSVs exits zero`() {
    assertThat(normalize.exit).isEqualTo(0)
  }

  @Test
  fun `normalizing writes the entity tables`() {
    assertThat(
        listOf("subjects.csv", "instructors.csv").filter {
          Files.exists(work.resolve("tables").resolve(it))
        }
      )
      .containsExactly("subjects.csv", "instructors.csv")
  }

  @Test
  fun `exporting the tables exits zero`() {
    assertThat(export.exit).isEqualTo(0)
  }

  @Test
  fun `running with no input exits with a usage error`() {
    assertThat(jar().exit).isEqualTo(2)
  }

  @Test
  fun `a usage error explains itself on stderr`() {
    assertThat(jar().stderr).contains("Missing required parameter")
  }
}
