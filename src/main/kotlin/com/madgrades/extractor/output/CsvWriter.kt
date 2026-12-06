package com.madgrades.extractor.output

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter

/** Utility class for writing tabular data to CSV files. */
object CsvWriter {

  /**
   * Writes tabular data to a CSV file.
   *
   * @param data the rows to write
   * @param outputFile the destination CSV file
   * @throws IOException if the file cannot be written
   */
  @Throws(IOException::class)
  fun write(data: List<List<String?>>, outputFile: File) {
    val csvFormat = CSVFormat.DEFAULT.builder().build()

    OutputStreamWriter(FileOutputStream(outputFile), StandardCharsets.UTF_8).use { writer ->
      CSVPrinter(writer, csvFormat).use { csvPrinter ->
        csvPrinter.printRecords(data)
        csvPrinter.flush()
      }
    }
  }
}
