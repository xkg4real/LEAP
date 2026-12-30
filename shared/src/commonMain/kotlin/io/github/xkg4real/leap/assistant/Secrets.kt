package io.github.xkg4real.leap.assistant

private val hidden = Regex("[\u00ad\u034f\u061c\u180e\u200b-\u200f\u202a-\u202e\u2060-\u206f\ufe00-\ufe0f\ufeff]")

private const val WORD = """(?:비밀\s?번호|비번|패스워드|암호(?!화)|인증\s?번호|인증\s?코드|확인\s?코드|보안\s?코드|보안\s?번호|핀\s?번호|핀\s?코드|오티피|(?<![a-z0-9])(?:password|passcode|passwd|pwd|pin|otp|cvc|cvv|security code|verification code)(?![a-z]))"""
private const val NAMED = """(?:["'’”] ?(?=[:=]))?"""
private const val IS = NAMED + """ ?(?:은|는|이|가|을|를|is)? ?[:=]? ?["'‘“\[(]? ?"""
private const val LINK = NAMED + """ ?(?:(?:은|는|이|가|is) ?[:=]?|[:=]) ?["'‘“\[(]? ?"""
/** "비밀번호 100일마다"와 "인증번호 2026-12-29"의 숫자는 그 값이 아니다. */
private const val CODE = """(?!(?:19|20)[0-9]{2}(?![0-9]))[0-9]{3,8}(?![0-9]|[-./,:%] ?[0-9]| ?(?:자|일|년|월|회|번|개|분|초|시|원|건|days|digits|characters))"""
private const val MIXED = """(?=[!-~]{0,63}[0-9])(?=[!-~]{0,63}[a-z])[a-z0-9!@#$%^&*._~+-]{6,64}(?![a-z0-9])"""
private const val LETTERS = """[a-z][a-z0-9!@#$%^&*._~+-]{3,63}(?=(?:이?야|이?에요|예요|입니다|이고)|["'’”]|[)\].!]{0,3}(?:\n|$))"""

private val secrets = listOf(
    WORD + IS + CODE,
    WORD + LINK + MIXED,
    """(?:비밀\s?번호|비번|패스워드|암호) ?(?:은|는|이|가|[:=]) ?""" + LETTERS,
    """(?<![0-9.,-])(?!(?:19|20)[0-9]{2}(?![0-9]))[0-9]{4,8}[\])]? ?(?:이|가|은|는) ?(?:내|제|우리)? ?""" + WORD,
).map(::Regex)

/**
 * 비밀번호나 인증번호가 그 값과 함께 적혔는지. backend/leaks.py와 같은 규칙이고, ml/leaks.json의 예로 두 쪽을 견준다.
 * 휴대폰이 놓치면 그 말이 서버까지 갔다가 돌아온다. [PrivateInput]은 이름을 저장하고 여는 데도 쓰여,
 * 거기에 ‘암호’ 같은 낱말을 더하면 이미 저장한 기록을 열지 못할 수 있다.
 */
internal fun String.tellsSecret(): Boolean {
    val text = hidden.replace(this, "").map { char -> (if (char in '！'..'～') char - 0xfee0 else char).lowercaseChar() }.joinToString("")
    return secrets.any { it.containsMatchIn(text) }
}
