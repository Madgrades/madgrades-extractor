package com.madgrades.extractor.extract.pdf

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import org.apache.pdfbox.pdmodel.PDDocument

/**
 * Utility class for extracting the contents of a PDF document.
 *
 * <p>Extraction is performed on a per-page basis using a supplied {@link
 * java.util.concurrent.ExecutorService}. The extracted pages are returned in the same order as they
 * appear in the source document.
 */
object PdfExtractor {

  /**
   * Extracts all pages of a PDF document.
   *
   * <p>Extraction is performed concurrently using the supplied executor service. The extracted
   * pages are returned in the same order as they appear in the source document.
   *
   * @param pdfBytes the PDF document bytes
   * @param columns the list of column X-coordinates used for table extraction
   * @param threadPool the executor service used to process pages concurrently
   * @return the extracted PDF
   * @throws IOException if the PDF cannot be read or a page fails during extraction due to an I/O
   *   error
   * @throws InterruptedException if the current thread is interrupted while waiting for page
   *   extraction to complete
   */
  @Throws(IOException::class, InterruptedException::class)
  fun extract(
    pdfBytes: ByteArray,
    columns: List<Float>,
    threadPool: ExecutorService,
  ): ExtractedPdf {
    val pageFutures = ArrayList<Future<ExtractedPdfPage>>()

    try {
      PDDocument.load(pdfBytes).use { totalPagesDocument ->
        val totalPages = totalPagesDocument.numberOfPages

        for (i in 0 until totalPages) {
          val worker = PageExtractorWorker(pdfBytes, i + 1, columns)
          pageFutures.add(threadPool.submit(worker))
        }

        val orderedPages = ArrayList<ExtractedPdfPage>()
        for (future in pageFutures) {
          orderedPages.add(future.get())
        }

        return ExtractedPdf(orderedPages)
      }
    } catch (e: ExecutionException) {
      val cause = e.cause
      if (cause is IOException) {
        throw cause
      }
      throw RuntimeException("Worker failed unexpectedly", cause)
    }
  }
}
