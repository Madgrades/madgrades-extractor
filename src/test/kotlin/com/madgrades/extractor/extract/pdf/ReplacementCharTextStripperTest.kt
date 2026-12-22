package com.madgrades.extractor.extract.pdf

import com.google.common.truth.Truth.assertThat
import com.madgrades.extractor.clean.Row
import com.madgrades.extractor.corrections.BuiltInCorrections
import com.madgrades.extractor.extract.report.ReportCategory
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.junit.jupiter.api.Test
import technology.tabula.ObjectExtractor
import technology.tabula.extractors.BasicExtractionAlgorithm

class ReplacementCharTextStripperTest {

  private fun pdfWithReplacementGlyph(text: String, rotation: Int = 0): ByteArray {
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.LETTER)
      page.rotation = rotation
      doc.addPage(page)

      // Standard Helvetica Type 1 font whose ToUnicode CMap maps '~' (0x7E) to U+FFFD,
      // matching grade report PDFs whose broken glyphs map to U+FFFD.
      val cmap =
        """
        /CIDInit /ProcSet findresource begin
        12 dict begin
        begincmap
        /CMapType 2 def
        1 begincodespacerange
        <00> <FF>
        endcodespacerange
        1 beginbfchar
        <7E> <FFFD>
        endbfchar
        endcmap
        CMapName currentdict /CMap defineresource pop
        end
        end
        """
          .trimIndent()
      val toUnicode = PDStream(doc)
      toUnicode.createOutputStream().use { it.write(cmap.toByteArray(StandardCharsets.US_ASCII)) }

      val fontDict = COSDictionary()
      fontDict.setItem(COSName.TYPE, COSName.FONT)
      fontDict.setItem(COSName.SUBTYPE, COSName.TYPE1)
      fontDict.setItem(COSName.BASE_FONT, COSName.getPDFName("Helvetica"))
      fontDict.setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
      fontDict.setItem(COSName.TO_UNICODE, toUnicode)
      val font = PDType1Font(fontDict)

      PDPageContentStream(doc, page).use { stream ->
        stream.beginText()
        stream.setFont(font, 12f)
        stream.newLineAtOffset(50f, 700f)
        stream.showText(text)
        stream.endText()
      }

      val out = ByteArrayOutputStream()
      doc.save(out)
      return out.toByteArray()
    }
  }

  @Test
  fun `preserves U+FFFD where stock Tabula turns it into a space`() {
    val pdf = pdfWithReplacementGlyph("Culture et soci~t~s")

    PDDocument.load(pdf).use { doc ->
      val stockPage = ObjectExtractor(doc).extract(1)
      val stockTable = BasicExtractionAlgorithm().extract(stockPage, listOf(500f)).single()
      assertThat(stockTable.rows.single().single().text).isEqualTo("Culture et soci t s")

      val patchedPage = ReplacementCharTextStripper.extractPage(doc, 1)
      val patchedTable = BasicExtractionAlgorithm().extract(patchedPage, listOf(500f)).single()
      assertThat(patchedTable.rows.single().single().text)
        .isEqualTo("Culture et soci\uFFFDt\uFFFDs")
    }
  }

  @Test
  fun `page extractor worker preserves U+FFFD in tabular output`() {
    val pdf = pdfWithReplacementGlyph("Features in~Italian~Literature")

    val extracted = PageExtractorWorker(pdf, 1, listOf(500f)).call()

    assertThat(extracted.tabularData)
      .containsExactly(listOf("Features in\uFFFDItalian\uFFFDLiterature"))
    assertThat(extracted.fullPageText).contains("Features in\uFFFDItalian\uFFFDLiterature")
  }

  @Test
  fun `swaps dimensions on 90-degree rotated pages`() {
    val pdf = pdfWithReplacementGlyph("Rotated~Title", rotation = 90)

    PDDocument.load(pdf).use { doc ->
      val page = ReplacementCharTextStripper.extractPage(doc, 1)
      assertThat(page.width).isEqualTo(PDRectangle.LETTER.height)
      assertThat(page.height).isEqualTo(PDRectangle.LETTER.width)
    }
  }

  @Test
  fun `built-in French title corrections match extracted U+FFFD characters`() {
    val rows =
      listOf(
        Row(
          1204,
          ReportCategory.PDGR,
          mapOf("course_name" to "Culture et soci\uFFFDt\uFFFDs"),
          "r:1",
        ),
        Row(
          1204,
          ReportCategory.PDGR,
          mapOf("course_name" to "Cin\uFFFDma fra\uFFFDais/francophone"),
          "r:2",
        ),
        Row(
          1204,
          ReportCategory.PDGR,
          mapOf("course_name" to "Litt\uFFFDrature fran\uFFFDaise du XIXe"),
          "r:3",
        ),
      )

    val (corrected, _) = BuiltInCorrections.dataErrors.apply(ReportCategory.PDGR, 1204, rows)

    assertThat(corrected.map { it.fields["course_name"] })
      .containsExactly(
        "Culture et sociétés",
        "Cinéma français/francophone",
        "Littérature française du XIXe",
      )
      .inOrder()
  }

  @Test
  fun `built-in Italian title corrections replace U+FFFD with spaces`() {
    val featuresRow =
      listOf(
        Row(
          1242,
          ReportCategory.PDGR,
          mapOf("course_name" to "Features in\uFFFDItalian\uFFFDLiterature"),
          "r:1",
        )
      )
    val novelRow =
      listOf(
        Row(1244, ReportCategory.PDGR, mapOf("course_name" to "The\uFFFDItalian\uFFFDNovel"), "r:2")
      )

    val (fixedFeatures, _) =
      BuiltInCorrections.dataErrors.apply(ReportCategory.PDGR, 1242, featuresRow)
    val (fixedNovel, _) = BuiltInCorrections.dataErrors.apply(ReportCategory.PDGR, 1244, novelRow)

    assertThat(fixedFeatures.single()["course_name"]).isEqualTo("Features in Italian Literature")
    assertThat(fixedNovel.single()["course_name"]).isEqualTo("The Italian Novel")
  }
}
