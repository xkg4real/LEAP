package io.github.xkg4real.leap.assistant

/**
 * Local input guard for short free-text fields. Reject likely secrets as a whole instead of
 * editing them into a different financial question. Passing the guard never authorizes export.
 */
object PrivateInput {
    private val protectedWords = listOf(
        "계좌번호", "카드번호", "주민번호", "주민등록번호", "비밀번호", "비번", "인증번호", "인증코드",
        "보안코드", "보안카드", "일회용비밀번호", "otp", "cvc", "cvv", "password",
    )

    fun mayContainSecret(value: String): Boolean {
        if ('@' in value || '＠' in value) return true
        val compact = value.lowercase().filter { it.isLetterOrDigit() }
        // No supported query needs a long digit sequence. Separators must not split a card or OTP.
        if (compact.count { it.isDigit() } >= 6) return true
        return protectedWords.any { it in compact }
    }
}
