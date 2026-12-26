package io.github.xkg4real.leap

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 아이폰의 정규식 엔진은 "냈|쓴\s*돈"처럼 한 글자 후보 바로 뒤에 "한 글자와 \s"로 시작하는 후보가 오면
 * 뒤의 글자를 앞 후보에 묶어 "\s*돈"만으로도 맞았다고 한다. 안드로이드에서는 드러나지 않으므로 소스에서 막는다.
 */
class RegexSourceTest {
    private val literal = """[^\\|()\[\]{}?*+.^$"\s]"""
    private val risky = Regex("""(?<=["|(:=!])$literal\|$literal\\{1,2}[sSdDwWpP]""")

    @Test fun oneLetterAlternativeIsNeverFollowedByALetterAndAClass() {
        assertTrue(risky.containsMatchIn("\"냈|쓴\\\\s*돈\"") && risky.containsMatchIn("(가|나\\d)"))
        assertTrue(!risky.containsMatchIn("\"쓴\\\\s*돈|냈|썼\"") && !risky.containsMatchIn("(가나|다\\s)"))
        val files = File("src/commonMain").walk().filter { it.extension == "kt" }.toList()
        assertTrue(files.size > 20)
        // 여러 줄로 이어 붙인 문자열도 한 줄로 보고 찾는다.
        val found = files.flatMap { file ->
            risky.findAll(file.readText().replace(Regex("\"\\s*\\+\\s*\"(?!\")"), "")).map { "${file.name}: ${it.value}" }
        }
        assertEquals(emptyList(), found)
    }
}
