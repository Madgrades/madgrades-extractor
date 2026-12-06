package com.madgrades.extractor.export

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class JsonTest {

  @Test
  fun `quotes and backslashes are escaped`() {
    assertThat(Json.write("a \"b\" \\c")).isEqualTo("\"a \\\"b\\\" \\\\c\"")
  }

  @Test
  fun `control characters are escaped`() {
    assertThat(Json.write("a\nb\tc")).isEqualTo("\"a\\nb\\u0009c\"")
  }

  @Test
  fun `objects and arrays are indented`() {
    assertThat(Json.write(mapOf("a" to listOf("b", "c"))))
      .isEqualTo("{\n  \"a\": [\n    \"b\",\n    \"c\"\n  ]\n}")
  }

  @Test
  fun `other values are rejected`() {
    assertThrows<IllegalArgumentException> { Json.write(1) }
  }
}
