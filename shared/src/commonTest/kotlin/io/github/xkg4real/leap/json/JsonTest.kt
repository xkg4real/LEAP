package io.github.xkg4real.leap.json

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonTest {
    /** 안드로이드가 0.9까지 쓴 파일과 글자까지 같아야 이전 기록과 백업을 그대로 읽고 쓴다. */
    @Test
    fun writesTheSameTextAsAndroid() {
        val data = JsonObject().put("a", "따옴표 \" 역빗금 \\ 빗금 / 줄\n탭\t").put("b", 3).put("c", -5L).put("d", true)
            .put("none", null).put("e", JsonList(listOf("x", "\u0001"))).put("f", JsonObject())
        assertEquals("""{"a":"따옴표 \" 역빗금 \\ 빗금 \/ 줄\n탭\t","b":3,"c":-5,"d":true,"e":["x","\u0001"],"f":{}}""", data.toString())
    }

    @Test
    fun readsWhatItWrites() {
        val text = " { \"a\" : [ 1 , -20 , 9223372036854775807 ] , \"b\" : \"\\u00e9\\/\" , \"c\" : false } "
        val data = parseJson(text) as JsonObject
        assertEquals(listOf(1L, -20L, Long.MAX_VALUE), data.list("a").longs())
        assertEquals("é/", data.string("b"))
        assertFalse(data.boolean("c"))
        assertFalse(data.has("none"))
        assertEquals(null, data.longOrNull("none"))
    }

    @Test
    fun rejectsShapesTheAppNeverWrites() {
        for (text in listOf("", " ", "-", "{\"value\":-", "{", "[1", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{a:1}", "{'a':1}", "[1.0]", "[1e3]", "[01]", "[-]", "[-01]",
            "[9223372036854775808]", "\"abc", "[\"\\x\"]", "[\"\\u12\"]", "[\"\\u+123\"]", "[tru]", "[] []", "{\"a\":1,\"a\":2}", "[NaN]", "// x\n[]")) {
            assertFailsWith<IllegalArgumentException>(text) { parseJson(text) }
        }
    }

    @Test
    fun nullAndWrongTypesAreNotValues() {
        val data = parseJson("""{"a":null,"b":"1","c":3000000000}""") as JsonObject
        assertFailsWith<IllegalArgumentException> { data.stringOrNull("a") }
        assertFailsWith<IllegalArgumentException> { data.long("b") }
        assertFailsWith<IllegalArgumentException> { data.int("c") }
        // 파일 내용은 사용자의 기록이므로 오류 문구에 나오지 않아야 한다.
        val error = assertFailsWith<IllegalArgumentException> { parseJson("""{"a":"비밀",}""") }
        assertTrue("비밀" !in error.message.orEmpty())
    }

    @Test
    fun deepNestingFailsInsteadOfOverflowing() {
        assertFailsWith<IllegalArgumentException> { parseJson("[".repeat(100_000)) }
        parseJson("[".repeat(20) + "]".repeat(20))
    }
}
