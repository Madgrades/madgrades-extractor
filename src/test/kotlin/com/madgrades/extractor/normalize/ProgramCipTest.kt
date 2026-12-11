package com.madgrades.extractor.normalize

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ProgramCipTest {
  @TempDir lateinit var temp: Path

  private fun write(path: String, vararg lines: String) {
    val file = temp.resolve("clean/$path")
    Files.createDirectories(file.parent)
    Files.write(file, lines.toList())
  }

  private val cdrHeader =
    "academic_year,unit,cip_code,major_code,major_name,abbreviation,level,degree,page"
  private val programsHeader = "program,name,kind,degree,qualifier,parent,option,page,found"

  @Test
  fun `links majors by name and degree, and options through their parent`() {
    write(
      "cdr-major-codes/2025-26.1.csv",
      cdrHeader,
      "2025-26,MSN,05.0201,22111,AFRICAN AMERICAN STUDIES,AFRO STD,bachelors,BA,1",
      "2025-26,MSN,26.0101,04011,BIOLOGY,BIOLOGY,bachelors,BS,1",
      "2025-26,MSN,52.0301,05021,BUSINESS: ACCOUNTING,ACCOUNT,bachelors,BBA,2",
      "2025-26,MSN,52.0301,05021,BUSINESS: ACCOUNTING,ACCOUNT,masters,MACC,2",
      "2025-26,MSN,45.0702,22062,CARTOGRAPHY AND GEOGRAPHIC INFO SYSTEMS,CARTOG,bachelors,BS,2",
      "2025-26,MSN,13.1302,08311,ART - EDUCATION,ART ED,bachelors,BS,1",
      "2025-26,MSN,13.1399,08312,ART - EDUCATION,ART ED,bachelors,BS,1",
      "2025-26,EAU,26.0101,04011,BIOLOGY,BIOLOGY,bachelors,BA,1",
    )
    write(
      "guide-programs/2024-25.2/programs.csv",
      programsHeader,
      "1,\"African American Studies, BA\",major,BA,,,,10,true",
      "2,\"Biology, BS\",major,BS,,,,20,true",
      "3,Biology: Evolutionary Biology,option,BS,,Biology,Evolutionary Biology,25,true",
      "4,\"Biology, BA\",major,BA,,,,30,true",
      "5,\"Business: Accounting, BBA\",major,BBA,,Business,Accounting,40,true",
      "6,\"Cartography and Geographic Information Systems, BS\",major,BS,,,,50,true",
      "7,\"Art Education, BS\",major,BS,,,,60,true",
      "8,\"Art & Education, BS\",major,BS,,,,61,true",
      "9,\"Art & Education: Painting, BS\",option,BS,,Art & Education,Painting,62,true",
      "10,Geography: Physical,option,,,Geography,Physical,70,true",
      "11,\"Biology, Certificate\",certificate,Certificate,,,,80,true",
    )

    val report = ProgramCip.write(temp.resolve("clean"), temp.resolve("tables"))

    assertThat(report).containsExactly("2024-25.2: 3 of 7 majors linked to a CIP code (42.9%)")
    val rows = Files.readAllLines(temp.resolve("tables/program_cip/2024-25.2.csv"))
    val prefix = "guide-catalog:ay:2024-25:2,ay:2024-25,"
    val list = "cdr-major-codes:ay:2025-26:1"
    assertThat(rows)
      .containsExactly(
        "edition_id,period_id,program,name,kind,degree,cdr_edition_id,cip_code,major_code," +
          "status,reason",
        "${prefix}1,\"African American Studies, BA\",major,BA,$list,05.0201,22111,linked,",
        "${prefix}2,\"Biology, BS\",major,BS,$list,26.0101,04011,linked,",
        "${prefix}3,Biology: Evolutionary Biology,option,BS,$list,26.0101,04011,inherited,",
        "${prefix}4,\"Biology, BA\",major,BA,$list,,,unlinked," +
          "no MSN bachelors major named so grants a BA",
        "${prefix}5,\"Business: Accounting, BBA\",major,BBA,$list,52.0301,05021,linked,",
        "${prefix}6,\"Cartography and Geographic Information Systems, BS\",major,BS,$list,,," +
          "unlinked,no MSN bachelors major named so grants a BS",
        "${prefix}7,\"Art Education, BS\",major,BS,$list,,,unlinked," +
          "named majors have different CIP codes",
        "${prefix}8,\"Art & Education, BS\",major,BS,$list,,,unlinked," +
          "no MSN bachelors major named so grants a BS",
        "${prefix}9,\"Art & Education: Painting, BS\",option,BS,$list,,,unlinked," +
          "its parent major is unlinked",
        "${prefix}10,Geography: Physical,option,,$list,,,unlinked,no major before it named Geography",
      )
      .inOrder()
  }

  @Test
  fun `reads names case-folded with ampersands and dashes spelled out`() {
    assertThat(ProgramCip.key("Art — History & Theory, Applied"))
      .isEqualTo("ART HISTORY AND THEORY APPLIED")
  }

  @Test
  fun `without both sources, nothing`() {
    write("guide-programs/2024-25.2/programs.csv", programsHeader)
    assertThat(ProgramCip.write(temp.resolve("clean"), temp.resolve("tables"))).isEmpty()
  }
}
