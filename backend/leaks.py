"""A second look at what the phone lets out: card numbers, email addresses, passwords and one-time codes.

Tool results are full of dates, amounts and counts, and a web page may say "change your password". Only the
secret itself is refused: a number that passes the card check, or a value written next to the word for it.
"""
import re
import unicodedata

_hidden = re.compile("[\u00ad\u200b-\u200f\u202a-\u202e\u2060-\u2064\ufeff]")
_email = re.compile(r"(?<=[\w.%+-])@[\w-]+(?:\.[\w-]+)+")
# One run of digits, or groups the way cards print them. "2026-12-29 2027-01-05" is neither. The lookahead also
# finds a card that follows another group of four.
_card = re.compile(r"(?<![0-9])(?<![0-9][.,])(?=((?:[0-9]{13,19}(?!\s?원)|[0-9]{4}([ -])[0-9]{4}\2[0-9]{4}\2[0-9]{1,4}(?:\2[0-9]{1,3})?|[0-9]{4}([ -])[0-9]{6}\3[0-9]{4,5})(?![0-9])))")

_WORD = r"(?:비밀\s?번호|비번|패스워드|암호|인증\s?번호|인증\s?코드|확인\s?코드|보안\s?코드|보안\s?번호|핀\s?번호|핀\s?코드|오티피|(?<![a-z])(?:password|passcode|passwd|pwd|pin|otp|cvc|cvv|security code|verification code)(?![a-z]))"
_IS = r" ?(?:은|는|이|가|을|를|is)? ?[:=]? ?[\"'‘“\[(]? ?"
_LINK = r" ?(?:(?:은|는|이|가|is) ?[:=]?|[:=]) ?[\"'‘“\[(]? ?"
# "비밀번호 100일마다", "인증번호 2026-12-29" and "OTP 2026년" hold a number that is not the code.
_CODE = r"(?!(?:19|20)[0-9]{2}(?![0-9]))[0-9]{3,8}(?![0-9]|[-./,:%] ?[0-9]| ?(?:자|일|년|월|회|번|개|분|초|시|원|건|days|digits|characters))"
_MIXED = r"(?=[!-~]{0,63}[0-9])(?=[!-~]{0,63}[a-z])[a-z0-9!@#$%^&*._~+-]{6,64}(?![a-z0-9])"
_LETTERS = r"[a-z][a-z0-9!@#$%^&*._~+-]{3,63}(?=(?:이?야|이?에요|예요|입니다|이고)|[\"'’”]|[)\].!]{0,3}(?:\n|$))"
_secrets = [re.compile(pattern) for pattern in (
    _WORD + _IS + _CODE,
    _WORD + _LINK + _MIXED,
    # A word without a digit is a password only when the sentence says so and ends there.
    r"(?:비밀\s?번호|비번|패스워드|암호) ?(?:은|는|이|가|[:=]) ?" + _LETTERS,
    r"(?<![0-9.,-])(?!(?:19|20)[0-9]{2}(?![0-9]))[0-9]{4,8}[\])]? ?(?:이|가|은|는) ?(?:내|제|우리)? ?" + _WORD,
)]


def _luhn(digits: str) -> bool:
    doubled = [int(d) * (1 + n % 2) for n, d in enumerate(reversed(digits))]
    return sum(d - 9 if d > 9 else d for d in doubled) % 10 == 0


def leaks(text: str) -> bool:
    text = _hidden.sub("", unicodedata.normalize("NFKC", text)).lower()
    if _email.search(text) or any(secret.search(text) for secret in _secrets):
        return True
    numbers = (re.sub("[ -]", "", found[1]) for found in _card.finditer(text))
    return any(len(number) >= 13 and _luhn(number) for number in numbers)
