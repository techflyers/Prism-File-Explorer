package com.techflyers.compose.file.explorer.screen.preferences.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataStoreImportTest {

    @Test
    fun parsesValidEntriesAndSkipsMalformedValuesWithoutCrashing() {
        val json = """
            [
              {"key":"theme","value":"1","type":"int"},
              {"key":"bad_int","value":"not-a-number","type":"int"},
              {"key":"bad_float","value":"NaN","type":"float"},
              {"key":"good_bool","value":"true","type":"boolean"},
              {"key":"bad_bool","value":"maybe","type":"boolean"},
              {"key":"good_long","value":"9999999999","type":"long"},
              {"key":"good_set","value":"[\"a\",\"b\"]","type":"stringSet"},
              {"key":"bad_set","value":"{oops","type":"stringSet"},
              {"key":"","value":"ignored","type":"string"},
              {"key":"label","value":"hello","type":"string"}
            ]
        """.trimIndent()

        val parsed = parsePreferencesImportJson(json)
        assertEquals(5, parsed.size)
        assertEquals(ParsedPreferenceEntry.IntEntry("theme", 1), parsed[0])
        assertEquals(ParsedPreferenceEntry.BooleanEntry("good_bool", true), parsed[1])
        assertEquals(ParsedPreferenceEntry.LongEntry("good_long", 9999999999L), parsed[2])
        assertEquals(ParsedPreferenceEntry.StringSetEntry("good_set", setOf("a", "b")), parsed[3])
        assertEquals(ParsedPreferenceEntry.StringEntry("label", "hello"), parsed[4])
    }

    @Test
    fun emptyJsonArrayReturnsEmptyList() {
        assertTrue(parsePreferencesImportJson("[]").isEmpty())
    }

    @Test
    fun allMalformedEntriesYieldEmptyParsedList() {
        val json = """
            [
              {"key":"bad_int","value":"abc","type":"int"},
              {"key":"unknown_type","value":"x","type":"mystery"}
            ]
        """.trimIndent()
        assertTrue(parsePreferencesImportJson(json).isEmpty())
    }
}
