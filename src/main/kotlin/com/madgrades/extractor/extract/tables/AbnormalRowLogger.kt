package com.madgrades.extractor.extract.tables

/**
 * Controls whether abnormal-row warnings are written to standard error.
 *
 * <p>This utility allows warning messages detected during tabularization to be enabled or
 * suppressed based on command-line options.
 */
object AbnormalRowLogger {

  private var enabled = false

  /**
   * Enables or disables abnormal-row warning output.
   *
   * @param enabled {@code true} to print warnings, {@code false} to suppress them
   */
  fun setEnabled(enabled: Boolean) {
    AbnormalRowLogger.enabled = enabled
  }

  /**
   * Writes an abnormal-row warning to standard error if warning output is enabled.
   *
   * @param message the warning message
   */
  fun warn(message: String) {
    if (enabled) {
      System.err.println("WARNING: " + message)
    }
  }
}
