package io.github.xkg4real.leap.browser

import android.app.Application
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.outside.SiteRule
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.IDN
import java.security.MessageDigest

/** 목록 파일을 만드는 쪽이 쓰는 형식. 등록 도메인의 SHA-256 앞 8바이트를 부호 없이 오름차순으로 잇는다. */
internal fun listOfSites(vararg names: String): ByteArray = names
    .map { MessageDigest.getInstance("SHA-256").digest(it.encodeToByteArray()).copyOf(8) }
    .sortedWith { a, b -> a.indices.firstNotNullOfOrNull { i -> (a[i].toInt() and 255).compareTo(b[i].toInt() and 255).takeIf { it != 0 } } ?: 0 }
    .fold(ByteArray(0), ByteArray::plus)

internal fun offer(name: String = "라프텔", id: String? = "laftel", channel: BillingChannel? = BillingChannel.WEB) = CancelOffer(name, id, null, channel, emptyList(), null)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], application = Application::class)
class SiteListTest {
    @Test fun theLongestAndTheShortestNamesAreFoundAndABanWins() {
        val many = Array(300) { "site$it.com" }
        val list = SiteList(listOfSites("moon.co.kr", "both.com", "deep.example.com", *many), listOfSites("both.com", "bad.example.com", "stop.kr"))
        for (host in listOf("moon.co.kr", "www.moon.co.kr", "a.b.MOON.co.kr.", "deep.example.com", "x.deep.example.com", "site0.com", "site299.com") + many) assertEquals(host, SiteRule.ALLOWED, list.rule(host))
        for (host in listOf("both.com", "my.both.com", "bad.example.com", "stop.kr", "www.stop.kr")) assertEquals(host, SiteRule.BANNED, list.rule(host))
        for (host in listOf("evil.com/.laftel.net", "evil.com#.laftel.net", "evil.com\\.laftel.net", "a@b.moon.co.kr", "evil.com:x.moon.co.kr")) assertEquals("$host 주소가 섞인 것은 이름이 아니다", SiteRule.UNKNOWN, list.rule(host))
        for (host in listOf("example.com", "notmoon.co.kr", "moon.co.kr.evil.com", "co.kr", "kr", "", "localhost", "site300.com", "잘못된 주소")) assertEquals(host, SiteRule.UNKNOWN, list.rule(host))
    }

    /** 목록에 공용 접미사가 섞여 들어와도 그 아래의 남의 사이트까지 되는 곳으로 보지 않는다. */
    @Test fun aNameSharedByManySitesMatchesNothing() {
        val list = SiteList(listOfSites("co.kr", "github.io", "cafe24.com", "com.au", "mine.github.io"), listOfSites("or.kr"))
        for (host in listOf("other.co.kr", "co.kr", "someone.github.io", "github.io", "shop.cafe24.com", "x.com.au", "y.or.kr")) assertEquals(host, SiteRule.UNKNOWN, list.rule(host))
        assertEquals(SiteRule.ALLOWED, list.rule("www.mine.github.io"))
    }

    @Test fun aKoreanNameIsLookedUpInItsRegisteredForm() =
        assertEquals(SiteRule.ALLOWED, SiteList(listOfSites(IDN.toASCII("달빛방송.kr")), ByteArray(0)).rule("www.달빛방송.kr"))

    @Test fun onlyDirectPaymentsOfTheFourCheckedServicesHaveASite() {
        val list = SiteList(ByteArray(0), listOfSites("chatgpt.com"))
        val sites = listOf(offer(), offer("ChatGPT", "chatgpt"), offer("Microsoft 365", "microsoft365"), offer("GitHub Copilot", null), offer("깃허브 코파일럿 Pro", null)).map { list.site(it)!! }
        assertEquals(listOf("laftel.net", "chatgpt.com", "account.microsoft.com", "github.com", "github.com"), sites.map { it.domain })
        for (site in sites) {
            assertTrue(site.start, site.start.startsWith("https://${site.domain}/"))
            assertEquals("사람이 확인한 곳은 프로그램이 읽은 목록보다 앞선다", SiteRule.ALLOWED, list.rule(site.domain))
        }
        assertEquals(SiteRule.UNKNOWN, list.rule("login.microsoft.com"))
        for (channel in BillingChannel.entries - BillingChannel.WEB + null) assertNull("$channel", list.site(offer(channel = channel)))
        for (other in listOf(offer("넷플릭스", "netflix"), offer("Copilot", null), offer("라프텔", null))) assertNull(other.name, list.site(other))
    }

    /** 카드에 적은 사이트는 약관 목록에서 찾는다. 막거나 모르는 곳에서는 비서가 움직이지 않는다. */
    @Test fun aTypedSiteIsUsedOnlyWhenItsTermsAllowIt() {
        val list = SiteList(listOfSites("moon.co.kr", "both.com"), listOfSites("both.com", "stop.kr"))
        fun typed(host: String, channel: BillingChannel = BillingChannel.WEB) = list.site(offer("달빛웹툰", null, channel).copy(site = host))
        assertEquals("moon.co.kr" to "https://www.moon.co.kr/", typed("www.moon.co.kr")?.let { it.domain to it.start })
        assertEquals("laftel.net", typed("www.laftel.net")?.domain)
        for (host in listOf("both.com", "stop.kr", "unknown.com", "co.kr", "netflix.com")) assertNull(host, typed(host))
        for (channel in BillingChannel.entries - BillingChannel.WEB) assertNull("$channel", typed("moon.co.kr", channel))
    }

    /** 확인한 순서는 그 구독의 것이다. 같은 사이트에서 파는 다른 구독에 주면 엉뚱한 것을 해지한다. */
    @Test fun aCheckedOrderIsGivenOnlyToItsOwnSubscription() {
        val list = SiteList(ByteArray(0), ByteArray(0))
        fun typed(name: String, host: String) = list.site(offer(name, null).copy(site = host))!!
        assertEquals(CancelSite("github.com", "https://github.com/"), typed("GitHub Pro", "github.com"))
        assertEquals(CancelSite("github.com", "https://www.github.com/"), typed("GitHub Pro", "www.github.com"))
        assertEquals(CancelSite("account.microsoft.com", "https://account.microsoft.com/"), typed("Xbox Game Pass", "account.microsoft.com"))
        assertEquals(list.site(offer("GitHub Copilot", null)), typed("회사 GitHub Copilot", "github.com"))
        assertEquals(CancelSite("laftel.net", "https://laftel.net/"), typed("GitHub Copilot", "laftel.net"))
    }

    /** 앱에 든 목록이 조사 결과와 같은 형식인지. 이름은 앱에 담지 않으므로 이름난 몇 곳만 본다. */
    @Test fun theShippedListsHoldTheSurvey() {
        fun file(name: String) = java.io.File("src/preview/assets/$name").readBytes()
        val (allowed, banned) = file("cancel_allowed.bin") to file("cancel_banned.bin")
        assertTrue(allowed.size / 8 > 16_000 && banned.size / 8 > 24_000 && allowed.size % 8 == 0 && banned.size % 8 == 0)
        val list = SiteList(allowed, banned)
        for (host in listOf("netflix.com", "www.youtube.com", "tving.com", "watcha.com", "coupang.com", "naver.com", "spotify.com")) assertEquals(host, SiteRule.BANNED, list.rule(host))
        for (host in listOf("chatgpt.com", "github.com", "laftel.net")) assertEquals(host, SiteRule.ALLOWED, list.rule(host))
        assertEquals(SiteRule.UNKNOWN, list.rule("melon.com"))
    }
}
