package io.github.xkg4real.leap.browser

import android.icu.text.IDNA
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.outside.SiteRule
import java.nio.ByteBuffer
import java.security.MessageDigest

/** 약관과 도움말을 사람이 읽고 비서의 조작을 막지 않는 것을 확인한 곳. 근거는 docs/cancel-survey.md에 있고 2026-12-29에 확인했다. */
private val checked = mapOf(
    "microsoft365" to CancelSite("account.microsoft.com", "https://account.microsoft.com/services/microsoft365",
        "구독의 ‘관리’를 누르고 ‘구독 취소’를 고른다. 구독에 따라 ‘업그레이드 또는 취소’로 보인다. 페이지 아래의 ‘구독을 원하지 않음’을 누른다. ‘되풀이 청구 켜기’가 보이면 이미 해지된 것이다."),
    "chatgpt" to CancelSite("chatgpt.com", "https://chatgpt.com/",
        "계정 메뉴에서 설정(Settings)을 열고 결제(Billing) 또는 구독(Subscription)의 관리를 누른다. ‘Cancel plan’ 아래의 ‘Cancel’을 고른다."),
    "copilot" to CancelSite("github.com", "https://github.com/settings/billing",
        "Billing & licensing의 Licensing을 연다. GitHub Copilot 구역의 ‘Manage subscription’ 목록에서 ‘Cancel subscription’을 고르고 ‘Cancel Copilot Pro’를 누른다. 요금제에 따라 Pro+나 Max로 보인다."),
    "laftel" to CancelSite("laftel.net", "https://laftel.net/",
        "오른쪽 위 메뉴에서 ‘라프텔 멤버십’을 열고 ‘내 멤버십 관리’, ‘멤버십 해지’, ‘멤버십 해지하기’를 차례로 누른다."),
)

/** 여러 사람이 나눠 쓰는 이름. 이 이름만 같은 것은 같은 사이트가 아니다. */
private val shared = setOf(
    "github.io", "gitlab.io", "pages.dev", "workers.dev", "vercel.app", "netlify.app", "web.app", "firebaseapp.com", "herokuapp.com", "onrender.com",
    "azurewebsites.net", "cloudfront.net", "amazonaws.com", "blogspot.com", "wordpress.com", "tistory.com", "cafe24.com", "imweb.me", "wixsite.com",
    "myshopify.com", "webflow.io", "notion.site", "framer.app", "carrd.co", "weebly.com",
)
private val secondLevel = setOf("co", "com", "net", "org", "or", "ne", "re", "pe", "go", "gov", "ac", "edu", "mil", "ltd", "plc", "me", "nom", "gen", "ind", "firm", "info", "biz")

/**
 * 비서를 써도 되는 사이트. 사람이 확인한 곳 말고는 이름을 앱에 담지 않고, 등록 도메인의 SHA-256 앞 8바이트를 부호 없이
 * 오름차순으로 이어 붙인 두 목록([allowed], [banned])에서 찾는다.
 */
internal class SiteList(private val allowed: ByteArray, private val banned: ByteArray) {
    /** 서비스에 직접 결제한 구독만이다. 스토어나 제휴사로 결제했으면 웹에서 해지해도 결제가 이어진다. */
    fun site(offer: CancelOffer): CancelSite? {
        if (offer.channel != BillingChannel.WEB) return null
        val name = offer.name.lowercase().replace(" ", "")
        val github = listOf("github", "깃허브", "깃헙").any(name::contains) && listOf("copilot", "코파일럿").any(name::contains)
        val known = checked[offer.serviceId ?: "copilot".takeIf { github }]
        return typed(offer.site ?: return known, known)
    }

    /**
     * 사용자가 적은 사이트. 로그인하는 주소가 따로 있을 수 있어 목록에 있는 도메인 전체를 비서의 범위로 둔다.
     * 같은 사이트에서 파는 다른 구독을 해지하지 않게, 확인한 순서는 그 구독([known])일 때만 준다.
     */
    private fun typed(host: String, known: CancelSite?): CancelSite? {
        val plain = ascii(host)?.takeIf { rule(it) == SiteRule.ALLOWED } ?: return null
        if (known != null && plain.isUnder(known.domain)) return known
        return CancelSite(checked.values.map { it.domain }.find(plain::isUnder) ?: plain.owners().first { allowed.holds(digest(it)) }, "https://$plain/")
    }

    fun rule(host: String): SiteRule {
        val plain = ascii(host) ?: return SiteRule.UNKNOWN
        if (checked.values.any { plain.isUnder(it.domain) }) return SiteRule.ALLOWED
        val names = plain.owners().map(::digest)
        return when {
            names.any(banned::holds) -> SiteRule.BANNED
            names.any(allowed::holds) -> SiteRule.ALLOWED
            else -> SiteRule.UNKNOWN
        }
    }
}

/** 이 이름을 가졌을 수 있는 도메인. 짧은 것부터다. */
private fun String.owners(): List<String> = split('.').let { labels -> (2..labels.size).map { labels.takeLast(it).joinToString(".") }.filterNot(::isShared) }

/** 비서가 움직일 수 있는 도메인이거나 그 아래의 이름인지. */
internal fun String.isUnder(domain: String) = this == domain || endsWith(".$domain")

/** co.kr이나 github.io처럼 여럿이 나눠 쓰는 뒷부분. 나라 이름 앞의 짧은 갈래는 목록이 없어도 알 수 있다. */
private fun isShared(name: String): Boolean {
    val labels = name.split('.')
    return name in shared || labels.size == 2 && labels[1].length == 2 && labels[0] in secondLevel
}

private fun ascii(host: String): String? {
    val info = IDNA.Info()
    // "evil.com/.laftel.net"처럼 이름에 쓸 수 없는 글자가 섞이면 받지 않는다.
    val plain = IDNA.getUTS46Instance(IDNA.USE_STD3_RULES).nameToASCII(host.trim().trimEnd('.'), StringBuilder(), info).toString().lowercase()
    return plain.takeIf { !info.hasErrors() && '.' in it }
}

private fun digest(name: String) = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(name.encodeToByteArray())).long

private fun ByteArray.holds(value: Long): Boolean {
    val list = ByteBuffer.wrap(this).asLongBuffer()
    var low = 0
    var high = list.limit() - 1
    while (low <= high) {
        val middle = (low + high) / 2
        val order = java.lang.Long.compareUnsigned(list[middle], value)
        if (order == 0) return true
        if (order < 0) low = middle + 1 else high = middle - 1
    }
    return false
}
