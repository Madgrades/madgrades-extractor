package com.madgrades.extractor.dapir

import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element

/** One worksheet: its tab name and its rows, each cell's text by column (null where empty). */
data class Sheet(val name: String, val rows: List<List<String?>>)

/**
 * Reads the cell values of an .xlsx workbook: shared, inline and literal strings, and numbers as
 * written. Formulas give their cached value. Styles, dates and merged cells are not interpreted;
 * the workbooks read here hold plain text and integers.
 */
object Xlsx {
  fun read(file: File): List<Sheet> =
    ZipFile(file).use { zip ->
      fun xml(name: String): Document? = zip.getEntry(name)?.let { parse(zip.getInputStream(it)) }
      val shared =
        xml("xl/sharedStrings.xml")?.let { doc ->
          doc.documentElement.children("si").map { si ->
            si.descendants("t").joinToString("") { it.textContent }
          }
        } ?: emptyList()
      val targets =
        xml("xl/_rels/workbook.xml.rels")!!.documentElement.children("Relationship").associate {
          it.getAttribute("Id") to it.getAttribute("Target").removePrefix("/xl/").removePrefix("/")
        }
      val sheets = xml("xl/workbook.xml")!!.documentElement.descendants("sheet")
      sheets.map { sheet ->
        val target = targets.getValue(sheet.getAttributeNS(RELATIONSHIPS, "id"))
        val path = if (target.startsWith("xl/")) target else "xl/$target"
        Sheet(sheet.getAttribute("name"), rows(xml(path)!!, shared))
      }
    }

  private const val RELATIONSHIPS =
    "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

  private fun rows(sheet: Document, shared: List<String>): List<List<String?>> {
    val rows = sortedMapOf<Int, List<String?>>()
    for ((index, row) in sheet.documentElement.descendants("row").withIndex()) {
      val number = row.getAttribute("r").toIntOrNull() ?: (index + 1)
      val cells = sortedMapOf<Int, String?>()
      for ((position, cell) in row.children("c").withIndex()) {
        val column = column(cell.getAttribute("r")) ?: position
        val raw = cell.children("v").firstOrNull()?.textContent
        cells[column] =
          when (cell.getAttribute("t")) {
            "s" -> raw?.toIntOrNull()?.let { shared.getOrNull(it) }
            "inlineStr" -> cell.descendants("t").joinToString("") { it.textContent }
            else -> raw
          }
      }
      rows[number] = if (cells.isEmpty()) emptyList() else (0..cells.lastKey()).map { cells[it] }
    }
    if (rows.isEmpty()) return emptyList()
    return (1..rows.lastKey()).map { rows[it] ?: emptyList() }
  }

  /** `C12` is column 2 (from 0). */
  private fun column(reference: String): Int? {
    val letters = reference.takeWhile { it.isLetter() }
    if (letters.isEmpty()) return null
    return letters.fold(0) { total, letter -> total * 26 + (letter.uppercaseChar() - 'A' + 1) } - 1
  }

  private fun parse(input: InputStream): Document = input.use {
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    factory.newDocumentBuilder().parse(it)
  }

  private fun Element.children(name: String): List<Element> =
    (0 until childNodes.length)
      .map { childNodes.item(it) }
      .filterIsInstance<Element>()
      .filter {
        it.localName == name
      }

  private fun Element.descendants(name: String): List<Element> {
    val nodes = getElementsByTagNameNS("*", name)
    return (0 until nodes.length).map { nodes.item(it) as Element }
  }
}
