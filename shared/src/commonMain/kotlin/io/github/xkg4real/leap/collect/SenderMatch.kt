package io.github.xkg4real.leap.collect

/**
 * 알림 제목이 사용자가 지정한 보낸 곳과 같은지 가린다.
 *
 * - 비교는 "같은지"만 본다. "포함하는지"로 보면 친구 이름이나 단체방 이름이 우연히 걸릴 수 있어서다.
 * - 앞뒤 공백을 지우고, 이어진 공백은 하나로 줄이고, 영문은 소문자로 바꿔 비교한다.
 * - 전화번호처럼 보이는 값 (숫자와 `-`, 공백, 괄호, 점, 맨 앞 `+`만 있는 값)은 숫자만 남겨 비교한다.
 *   `1588-0000`과 `15880000`이 같은 곳으로 잡힌다. `+82`로 시작하면 국내 표기 (`0`으로 시작)로 바꾼다.
 */
object SenderMatch {

    fun matches(title: String?, senders: Set<String>): Boolean {
        if (title == null) return false
        val target = normalize(title)
        if (target.isEmpty()) return false
        return senders.any { normalize(it) == target }
    }

    /** 비교에 쓰는 값. 빈 값이면 어떤 제목과도 같지 않다. */
    fun normalize(value: String): String {
        val trimmed = collapseSpaces(value)
        if (looksLikePhoneNumber(trimmed)) return phoneDigits(trimmed)
        return trimmed.lowercase()
    }

    /** 사용자가 쉼표나 줄바꿈으로 나눠 적은 목록을 보낸 곳 집합으로 바꾼다. 빈 항목은 버린다. */
    fun parseList(input: String): Set<String> =
        input.split(',', '\n', '，')
            .map { collapseSpaces(it) }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())

    private fun collapseSpaces(value: String): String {
        val out = StringBuilder()
        var pendingSpace = false
        for (c in value) {
            if (c.isWhitespace()) {
                pendingSpace = out.isNotEmpty()
            } else {
                if (pendingSpace) out.append(' ')
                pendingSpace = false
                out.append(c)
            }
        }
        return out.toString()
    }

    private fun looksLikePhoneNumber(value: String): Boolean {
        var digits = 0
        for ((index, c) in value.withIndex()) {
            when {
                c in '0'..'9' -> digits++
                c == '+' && index == 0 -> Unit
                c == '-' || c == ' ' || c == '(' || c == ')' || c == '.' -> Unit
                else -> return false
            }
        }
        return digits >= 3
    }

    private fun phoneDigits(value: String): String {
        val digits = StringBuilder()
        for (c in value) if (c in '0'..'9') digits.append(c)
        val all = digits.toString()
        if (value.startsWith("+82") && all.startsWith("82")) {
            val rest = all.substring(2)
            return if (rest.startsWith("0")) rest else "0$rest"
        }
        return all
    }
}
