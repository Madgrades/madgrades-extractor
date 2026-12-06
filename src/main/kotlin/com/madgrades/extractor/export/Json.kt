package com.madgrades.extractor.export

/** Writes maps, lists and strings as indented JSON. Enough for the Data Package descriptor. */
internal object Json {
  fun write(value: Any): String = StringBuilder().also { write(value, it, "") }.toString()

  private fun write(value: Any, out: StringBuilder, indent: String) {
    val inner = "$indent  "
    when (value) {
      is String -> string(value, out)
      is Map<*, *> -> {
        out.append("{\n")
        value.entries.forEachIndexed { i, (key, item) ->
          out.append(inner)
          string(key as String, out)
          out.append(": ")
          write(item!!, out, inner)
          out.append(if (i < value.size - 1) ",\n" else "\n")
        }
        out.append(indent).append("}")
      }
      is List<*> -> {
        out.append("[\n")
        value.forEachIndexed { i, item ->
          out.append(inner)
          write(item!!, out, inner)
          out.append(if (i < value.size - 1) ",\n" else "\n")
        }
        out.append(indent).append("]")
      }
      else -> throw IllegalArgumentException("can't write ${value::class} as JSON")
    }
  }

  private fun string(value: String, out: StringBuilder) {
    out.append('"')
    for (c in value) {
      when {
        c == '"' -> out.append("\\\"")
        c == '\\' -> out.append("\\\\")
        c == '\n' -> out.append("\\n")
        c < ' ' -> out.append(String.format("\\u%04x", c.code))
        else -> out.append(c)
      }
    }
    out.append('"')
  }
}
