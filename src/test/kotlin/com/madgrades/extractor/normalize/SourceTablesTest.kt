package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class SourceTablesTest {
  @TempDir lateinit var temp: Path

  private fun write(path: String, vararg lines: String) {
    val file = temp.resolve("clean/$path")
    Files.createDirectories(file.parent)
    Files.write(file, lines.toList())
  }

  private fun read(path: String) = Files.readAllLines(temp.resolve("tables/$path"))

  @Test
  fun `writes each edition's tables with its edition and period`() {
    write(
      "guide-catalog/2025-26.2/courses.csv",
      "code,title,credits_min,credits_max,description,requisites,requisite_status,repeatable," +
        "last_taught,last_taught_term,sections,page,column,learning_outcomes",
      "COMP SCI 200,PROGRAMMING I,3,3,Learn.,MATH 96,full,No,Fall 2025,1262,COMP SCI,8,1,",
    )
    write(
      "guide-catalog/2025-26.2/listings.csv",
      "code,subject,number",
      "COMP SCI 200,COMP SCI,200",
    )
    write(
      "guide-catalog/2025-26.2/designations.csv",
      "code,category,value,designation_code,section_specific",
      "COMP SCI 200,Breadth,Physical Sci.,P,false",
    )
    write(
      "guide-catalog/2025-26.2/requisites.csv",
      "code,text,status,tree,exclusions",
      "COMP SCI 200,MATH 96,full,\"{\"\"type\"\":\"\"course\"\"}\",[]",
    )
    write(
      "guide-catalog/2025-26.2/requisite_edges.csv",
      "code,required_code,kind",
      "COMP SCI 200,MATH 96,required",
    )
    write(
      "dapir-top-100/2025-26.1.csv",
      "academic_year,scope,term_code,rank,subject_code,subject,course_number,title,enrollment",
      "2025-26,fall,1262,1,,CHEM,103,General Chemistry I,2355",
      "2025-26,combined,,1,,CHEM,103,General Chemistry I,4000",
    )

    val written = SourceTables.write(temp.resolve("clean"), temp.resolve("tables"))

    assertThat(written).hasSize(6)
    assertThat(read("catalog_course/2025-26.2.csv"))
      .containsExactly(
        "edition_id,period_id,code,title,credits_min,credits_max,description,requisites," +
          "requisite_status,repeatable,last_taught_term,page,column,learning_outcomes",
        "guide-catalog:ay:2025-26:2,ay:2025-26,COMP SCI 200,PROGRAMMING I,3,3,Learn.,MATH 96," +
          "full,No,1262,8,1,",
      )
      .inOrder()
    assertThat(read("catalog_requisite/2025-26.2.csv"))
      .contains(
        "guide-catalog:ay:2025-26:2,ay:2025-26,COMP SCI 200,MATH 96,full,\"{\"\"type\"\":\"\"course\"\"}\",[]"
      )
    assertThat(read("catalog_requisite_edge/2025-26.2.csv"))
      .contains("guide-catalog:ay:2025-26:2,ay:2025-26,COMP SCI 200,MATH 96,required")
    assertThat(read("dapir_rank/2025-26.1.csv"))
      .containsExactly(
        "edition_id,period_id,scope,rank,subject_code,subject,course_number,title,enrollment",
        "dapir-top-100:ay:2025-26:1,term:1262,fall,1,,CHEM,103,General Chemistry I,2355",
        "dapir-top-100:ay:2025-26:1,ay:2025-26,combined,1,,CHEM,103,General Chemistry I,4000",
      )
      .inOrder()
  }

  @Test
  fun `writes the programs' tables under the Guide's editions`() {
    write(
      "guide-programs/2026-27.2/programs.csv",
      "program,name,kind,degree,qualifier,parent,option,school,page,found",
      "1,\"Biology, BS\",major,BS,,,,College of Agricultural and Life Sciences,96,true",
    )
    write(
      "guide-programs/2026-27.2/requirement_groups.csv",
      "program,group,section,label,rule,rule_count,credits_min,credits_max,page,column",
      "1,1,REQUIREMENTS,Complete one of the following:,courses,1,5,10,97,1",
    )
    write(
      "guide-programs/2026-27.2/requirement_items.csv",
      "program,group,item,alternative,courses,title,credits_min,credits_max,page,column",
      "1,1,1,1,MATH 211 & MATH 213,Survey of Calculus,,,97,1",
    )
    write(
      "guide-programs/2026-27.2/requirement_ranges.csv",
      "program,group,subject,from,to",
      "1,1,ZOOLOGY,300,699",
    )

    val written = SourceTables.write(temp.resolve("clean"), temp.resolve("tables"))

    assertThat(written).hasSize(4)
    assertThat(read("program/2026-27.2.csv"))
      .containsExactly(
        "edition_id,period_id,program,name,kind,degree,qualifier,parent,option,school,page,found",
        "guide-catalog:ay:2026-27:2,ay:2026-27,1,\"Biology, BS\",major,BS,,,," +
          "College of Agricultural and Life Sciences,96,true",
      )
      .inOrder()
    assertThat(read("program_requirement_group/2026-27.2.csv"))
      .contains(
        "guide-catalog:ay:2026-27:2,ay:2026-27,1,1,REQUIREMENTS,Complete one of the following:," +
          "courses,1,5,10,97,1"
      )
    assertThat(read("program_requirement_item/2026-27.2.csv"))
      .contains(
        "guide-catalog:ay:2026-27:2,ay:2026-27,1,1,1,1,MATH 211 & MATH 213,Survey of Calculus,,,97,1"
      )
    assertThat(read("program_requirement_range/2026-27.2.csv"))
      .contains("guide-catalog:ay:2026-27:2,ay:2026-27,1,1,ZOOLOGY,300,699")
  }

  @Test
  fun `an edition not named for its year and number fails`() {
    write("dapir-top-100/2025-26.csv", "academic_year")
    assertThrows<IllegalArgumentException> {
      SourceTables.write(temp.resolve("clean"), temp.resolve("tables"))
    }
  }

  @Test
  fun `no sources, no tables`() {
    Files.createDirectories(temp.resolve("clean"))
    assertThat(SourceTables.write(temp.resolve("clean"), temp.resolve("tables"))).isEmpty()
  }
}
