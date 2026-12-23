package io.github.xkg4real.leap.assistant

/**
 * Local input guard for short free-text fields. Reject likely secrets as a whole instead of
 * editing them into a different financial question. Passing the guard never authorizes export.
 */
object PrivateInput {
    private val protectedWords = listOf(
        "계좌번호", "카드번호", "주민번호", "주민등록번호", "비밀번호", "비번", "인증번호", "인증코드",
        "보안코드", "보안카드", "일회용비밀번호", "otp", "cvc", "cvv", "password",
        "핀번호", "핀코드", "핀비번", "보안번호", "인증번", "오티피", "일회용코드",
    )
    // Avoid treating the middle of e.g. "shopping" as a credential.
    private val pin = Regex("(^|[^a-z])p[^a-z0-9]*i[^a-z0-9]*n([^a-z]|$)|pincode")
    private val shortCode = Regex(
        "(인증|보안|확인|일회용|코드|핀|비밀)[가-힣]{0,3}[0-9]{3,5}|[0-9]{3,5}(인증|보안|코드|핀)",
    )

    fun mayContainSecret(value: String): Boolean {
        val normalized = buildString {
            for (raw in value) {
                // Normalize full-width ASCII without requiring a platform-specific library.
                val char = if (raw in '！'..'～') raw - 0xfee0 else raw
                if (char == '@') return true
                append(char.lowercaseChar())
            }
        }
        val compact = normalized.filter { it.isLetterOrDigit() }
        val digits = compact.count { it.isDigit() }
        if (digits >= 6 || (digits >= 4 && compact.length == digits)) return true
        return protectedWords.any { it in compact } || pin.containsMatchIn(normalized) ||
            shortCode.containsMatchIn(compact)
    }
}
