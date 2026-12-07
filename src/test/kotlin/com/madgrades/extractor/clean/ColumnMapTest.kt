package com.madgrades.extractor.clean

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.extract.report.ReportCategory
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class ColumnMapTest {

  @TempDir lateinit var dir: Path

  private val map =
    ColumnMap(
      mapOf(
        ReportCategory.PDGR to
          mapOf("Section" to "section", "N" to "n", "N (2nd)" to "nw", "NW" to "nw"),
        ReportCategory.DIR to mapOf("SECT" to "section"),
      )
    )

  private fun table(headers: List<String>, vararg rows: List<String>) =
    RawTable("1032-PDGR.csv", 1032, ReportCategory.PDGR, headers, rows.toList())

  @Test
  fun `renames headers and addresses repeated ones by occurrence`() {
    val rows = map.apply(table(listOf("Section", "N", "N"), listOf("001", "1.0", "2.0")))

    assertThat(rows)
      .containsExactly(
        Row(
          1032,
          ReportCategory.PDGR,
          mapOf("section" to "001", "n" to "1.0", "nw" to "2.0"),
          "1032-PDGR.csv:2",
        )
      )
  }

  @Test
  fun `unknown headers, duplicate fields and ragged rows fail loudly`() {
    assertThat(assertThrows<IllegalArgumentException> { map.apply(table(listOf("Mystery"))) })
      .hasMessageThat()
      .contains("header \"Mystery\" isn't in the PDGR schema")
    assertThat(assertThrows<IllegalArgumentException> { map.apply(table(listOf("N", "N", "NW"))) })
      .hasMessageThat()
      .contains("two headers map to field nw")
    assertThat(
        assertThrows<IllegalArgumentException> {
          map.apply(table(listOf("Section", "N"), listOf("001")))
        }
      )
      .hasMessageThat()
      .contains("has 1 cells, expected 2")
    assertThrows<IllegalArgumentException> {
      ColumnMap(mapOf(ReportCategory.DIR to mapOf("X" to "x"))).apply(table(listOf("Section")))
    }
  }

  @Test
  fun `the schema maps every header to one field and numbers repeats`() {
    val rows =
      ColumnMap.SCHEMA.apply(
        table(listOf("Section", "N", "N", "S/SD"), listOf("001", "1", "2", "3"))
      )

    assertThat(rows.single().fields)
      .containsExactly("section", "001", "n", "1", "nw", "2", "s", "3")
      .inOrder()
    assertThat(rows.single()[GradeField.NW]).isEqualTo("2")
  }

  @Test
  fun `a header claimed by two fields is a schema error`() {
    assertThat(
        assertThrows<IllegalArgumentException> {
          ColumnMap.headersOf(listOf(GradeField.N, GradeField.NW, DirField.MON, GradeField.N))
        }
      )
      .hasMessageThat()
      .contains("header \"N\" belongs to both n and n")
  }

  @Test
  fun `reads extractor csv files by name`() {
    val csv = Files.writeString(dir.resolve("1264-PDGR.csv"), "Section,N\n001,\"a\nb\"\n")
    val table = RawTable.read(csv)

    assertThat(table.term).isEqualTo(1264)
    assertThat(table.kind).isEqualTo(ReportCategory.PDGR)
    assertThat(table.rows).containsExactly(listOf("001", "a\nb"))
    assertThat(RawTable.isResultFile(csv)).isTrue()
    assertThat(RawTable.isResultFile(dir.resolve("1264-PDGR-excluded.csv"))).isFalse()
    assertThrows<IllegalArgumentException> { RawTable.read(dir.resolve("notes.csv")) }
  }
}
