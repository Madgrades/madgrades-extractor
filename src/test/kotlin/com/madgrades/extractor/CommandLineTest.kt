package com.madgrades.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** Runs the command line itself over the fixtures, as a user would. */
class CommandLineTest {

  private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
  private static final Path GOLDENS = Paths.get("src/test/resources/goldens");

  @TempDir Path output;

  private int run(String... args) {
    return new CommandLine(new MadgradesExtractor()).execute(args);
  }

  @Test
  void writesResultsAndExcludedFilesForADirectory() throws IOException {
    int exit = run("-e", "-v", "-t", "2", "-o", output.toString(), FIXTURES.toString());

    assertEquals(0, exit);
    assertEquals(
        List.of(
            "1032-PDGR-excluded.csv",
            "1032-PDGR.csv",
            "1102-DIR-excluded.csv",
            "1102-DIR.csv",
            "1124-DIR-excluded.csv",
            "1124-DIR.csv",
            "1194-DIR-excluded.csv",
            "1194-DIR.csv",
            "1204-PDGR-excluded.csv",
            "1204-PDGR.csv",
            "1264-PDGR-excluded.csv",
            "1264-PDGR.csv",
            "1272-DIR-excluded.csv",
            "1272-DIR.csv"),
        list(output));
    // The CLI's output is the same as the golden for that fixture.
    assertEquals(
        Files.readString(GOLDENS.resolve("1272-dir-p1-590.csv")),
        Files.readString(output.resolve("1272-DIR.csv")));
  }

  @Test
  void acceptsSingleFilesAndSkipsExcludedUnlessAsked() throws IOException {
    int exit = run("-o", output.toString(), FIXTURES.resolve("1032-grades-p1-191.pdf").toString());

    assertEquals(0, exit);
    assertEquals(List.of("1032-PDGR.csv"), list(output));
  }

  @Test
  void rejectsBadArguments() throws IOException {
    assertNotEquals(0, run("-t", "0", "-o", output.toString(), FIXTURES.toString()));
    assertNotEquals(0, run("-o", output.toString(), output.toString()));

    Path notADirectory = Files.createFile(output.resolve("file.txt"));
    assertNotEquals(0, run("-o", notADirectory.toString(), FIXTURES.toString()));
  }

  private static List<String> list(Path dir) throws IOException {
    try (Stream<Path> files = Files.list(dir)) {
      return files.map(p -> p.getFileName().toString()).sorted().collect(Collectors.toList());
    }
  }
}
