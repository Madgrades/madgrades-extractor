package com.madgrades.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.madgrades.extractor.output.CsvWriter;
import com.madgrades.extractor.report.Report;
import com.madgrades.extractor.tabularization.TabularOutcome;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs each fixture PDF (a few real pages cut from an archived report) through the same path as the
 * command line and compares the CSV output with the committed goldens.
 *
 * <p>Run with {@code UPDATE_GOLDENS=1} to rewrite the goldens, then review the diff. A changed
 * golden is a changed extraction result and needs a reason in the commit message.
 */
class GoldenTest {

  private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
  private static final Path GOLDENS = Paths.get("src/test/resources/goldens");
  private static final boolean UPDATE = "1".equals(System.getenv("UPDATE_GOLDENS"));

  private static ExecutorService threadPool;

  @TempDir static Path output;

  @BeforeAll
  static void startPool() {
    threadPool = Executors.newFixedThreadPool(2);
  }

  @AfterAll
  static void stopPool() {
    threadPool.shutdown();
  }

  static Stream<String> fixtures() throws IOException {
    List<String> names = new ArrayList<>();
    try (Stream<Path> files = Files.list(FIXTURES)) {
      files
          .map(p -> p.getFileName().toString())
          .filter(n -> n.endsWith(".pdf"))
          .sorted()
          .forEach(names::add);
    }
    assertTrue(!names.isEmpty(), "no fixtures in " + FIXTURES);
    return names.stream();
  }

  @ParameterizedTest
  @MethodSource("fixtures")
  void matchesGoldens(String fixture) throws IOException {
    File pdf = FIXTURES.resolve(fixture).toFile();
    Report report = MadgradesExtractor.readReport(pdf);
    TabularOutcome outcome = MadgradesExtractor.tabularize(pdf, report, threadPool);
    String stem = fixture.substring(0, fixture.length() - ".pdf".length());

    check(stem + ".csv", report.getHeaders(), outcome.getIncludedRows());
    check(stem + "-excluded.csv", report.getHeaders(), outcome.getExcludedRows());
  }

  private static void check(String name, List<String> headers, List<List<String>> rows)
      throws IOException {
    List<List<String>> table = new ArrayList<>();
    table.add(headers);
    table.addAll(rows);
    Path actual = output.resolve(name);
    CsvWriter.write(table, actual.toFile());

    Path golden = GOLDENS.resolve(name);
    if (UPDATE) {
      Files.createDirectories(GOLDENS);
      Files.copy(actual, golden, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      return;
    }
    assertTrue(Files.exists(golden), "missing golden " + golden + "; run with UPDATE_GOLDENS=1");
    assertEquals(read(golden), read(actual), name + " differs from its golden");
  }

  private static String read(Path path) throws IOException {
    return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
  }
}
