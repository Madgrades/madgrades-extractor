package com.madgrades.extractor.export

import com.madgrades.extractor.normalize.Column
import com.madgrades.extractor.normalize.ColumnType
import com.madgrades.extractor.normalize.TableSpec
import com.madgrades.extractor.normalize.Tables
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.Types
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import org.apache.commons.csv.CSVFormat

/** The SQLite database `export` writes, beside one CSV per table. */
const val DATABASE = "course-data.sqlite"

/** The [Data Package](https://datapackage.org) descriptor `export` writes. */
const val DATA_PACKAGE = "datapackage.json"

/**
 * Indexes for common joins and lookups, beyond each table's key. A table's key is always indexed.
 */
private val EXTRA_INDEXES =
  mapOf(
    Tables.OFFERINGS to listOf(listOf("cross_listing")),
    Tables.TEACHINGS to listOf(listOf("instructor_id")),
    Tables.GRADES to listOf(listOf("term_code", "subject_code", "course_number", "section")),
  )

/**
 * Exports normalized tables (as `normalize` writes them to [input]) for people to download: one CSV
 * per table across all terms, a SQLite database with typed columns and indexes, and a Data Package
 * descriptor documenting every file and column, all in [output].
 */
fun export(input: Path, output: Path): List<Path> {
  output.createDirectories()
  val database = output.resolve(DATABASE).apply { deleteIfExists() }
  DriverManager.getConnection("jdbc:sqlite:$database").use { db ->
    db.autoCommit = false
    for (spec in Tables.ALL) {
      val files = tableFiles(input, spec)
      db.createStatement().use { it.executeUpdate(createTable(spec)) }
      db.prepareStatement(insert(spec)).use { statement ->
        Files.newBufferedWriter(output.resolve("${spec.name}.csv")).use { writer ->
          CSVFormat.DEFAULT.print(writer).use { printer ->
            printer.printRecord(spec.columns)
            for (file in files) {
              for (row in readRows(file, spec)) {
                printer.printRecord(row)
                bind(statement, spec, row)
                statement.addBatch()
              }
              statement.executeBatch()
            }
          }
        }
      }
      createIndexes(db, spec)
    }
    db.commit()
    db.autoCommit = true
    db.createStatement().use { it.executeUpdate("VACUUM") }
  }
  Files.write(output.resolve(DATA_PACKAGE), dataPackage().toByteArray())
  return Tables.ALL.map { output.resolve("${it.name}.csv") } +
    listOf(database, output.resolve(DATA_PACKAGE))
}

/** A table's CSVs: its one file, or one per term in term order. */
private fun tableFiles(input: Path, spec: TableSpec): List<Path> {
  if (!spec.partitioned) {
    return listOf(input.resolve("${spec.name}.csv"))
      .filter { it.exists() }
      .ifEmpty {
        throw IllegalArgumentException("no ${spec.name}.csv in $input")
      }
  }
  val dir = input.resolve(spec.name)
  require(dir.exists()) { "no ${spec.name}/ in $input" }
  return dir.listDirectoryEntries("*.csv").sortedBy { it.nameWithoutExtension.toInt() }
}

/** A table file's rows, after checking its header is the table's columns. */
private fun readRows(file: Path, spec: TableSpec): List<List<String>> {
  val records =
    Files.newBufferedReader(file).use { reader ->
      CSVFormat.DEFAULT.parse(reader).records.map { it.toList() }
    }
  require(records.firstOrNull() == spec.columns) {
    "$file has columns ${records.firstOrNull()}, expected ${spec.columns}"
  }
  return records.drop(1)
}

private fun sqlType(type: ColumnType): String =
  when (type) {
    ColumnType.TEXT -> "TEXT"
    ColumnType.INTEGER,
    ColumnType.BOOLEAN -> "INTEGER"
    ColumnType.DECIMAL -> "REAL"
  }

private fun createTable(spec: TableSpec): String =
  "CREATE TABLE ${spec.name} (" +
    spec.allColumns.joinToString(", ") { "${it.name} ${sqlType(it.type)}" } +
    ")"

private fun insert(spec: TableSpec): String =
  "INSERT INTO ${spec.name} VALUES (${spec.columns.joinToString(", ") { "?" }})"

/** Binds a CSV row: blank is NULL, booleans are 1 or 0, numbers are numbers. */
private fun bind(statement: PreparedStatement, spec: TableSpec, row: List<String>) {
  for ((i, column) in spec.allColumns.withIndex()) {
    val value = row[i]
    val index = i + 1
    when {
      value.isEmpty() -> statement.setNull(index, Types.NULL)
      column.type == ColumnType.INTEGER -> statement.setLong(index, value.toLong())
      column.type == ColumnType.DECIMAL -> statement.setDouble(index, value.toDouble())
      column.type == ColumnType.BOOLEAN ->
        statement.setInt(index, if (value.toBooleanStrict()) 1 else 0)
      else -> statement.setString(index, value)
    }
  }
}

private fun createIndexes(db: Connection, spec: TableSpec) {
  val indexes = listOf(spec.key) + EXTRA_INDEXES[spec].orEmpty()
  db.createStatement().use { statement ->
    for ((i, columns) in indexes.withIndex()) {
      statement.executeUpdate(
        "CREATE INDEX ${spec.name}_$i ON ${spec.name} (${columns.joinToString(", ")})"
      )
    }
  }
}

private fun dataPackageType(type: ColumnType): String =
  when (type) {
    ColumnType.TEXT -> "string"
    ColumnType.INTEGER -> "integer"
    ColumnType.DECIMAL -> "number"
    ColumnType.BOOLEAN -> "boolean"
  }

/** A [Data Package](https://datapackage.org/standard/data-package/) describing the CSVs. */
internal fun dataPackage(): String {
  fun field(column: Column) =
    json(
      "name" to column.name,
      "type" to dataPackageType(column.type),
      "description" to column.description,
    )
  val resources =
    Tables.ALL.map { spec ->
      json(
        "name" to spec.name,
        "path" to "${spec.name}.csv",
        "format" to "csv",
        "description" to spec.description,
        "schema" to
          json(
            "fields" to spec.allColumns.map(::field),
            "primaryKey" to spec.key,
            "missingValues" to listOf(""),
          ),
      )
    }
  return Json.write(json("name" to "madgrades", "resources" to resources)) + "\n"
}

private fun json(vararg entries: Pair<String, Any>): Map<String, Any> = linkedMapOf(*entries)
