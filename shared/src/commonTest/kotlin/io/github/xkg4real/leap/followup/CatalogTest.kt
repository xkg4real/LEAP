package io.github.xkg4real.leap.followup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CatalogTest {
    @Test
    fun serviceAndChannelPairsAreUniqueAndSupported() {
        val direct = setOf(BillingChannel.WEB, BillingChannel.UNKNOWN)
        val stores = setOf(BillingChannel.GOOGLE_PLAY, BillingChannel.APPLE)
        val expected = mapOf(
            "chatgpt" to direct + stores,
            "claude" to direct + stores,
            "youtube" to direct + stores + BillingChannel.PARTNER,
            "netflix" to direct + BillingChannel.APPLE + BillingChannel.PARTNER,
            "spotify" to direct + BillingChannel.GOOGLE_PLAY + BillingChannel.PARTNER,
        )
        val added = setOf("tving", "wavve", "watcha", "disney", "laftel", "wow", "naverplus",
            "melon", "millie", "googleone", "icloud", "applemusic", "microsoft365")
        // 통신사나 제휴사가 파는 것을 공식 안내에서 확인한 구독.
        val carried = setOf("tving", "wavve", "disney", "laftel", "millie")
        val complete = expected + added.associateWith { direct + stores + if (it in carried) setOf(BillingChannel.PARTNER) else emptySet() }
        assertEquals(complete.size, subscriptionServices.size)
        assertEquals(complete.keys, subscriptionServices.map { it.id }.toSet())
        for (service in subscriptionServices) {
            val channels = service.routes.map { it.channel }
            assertEquals(channels.size, channels.distinct().size, service.id)
            assertEquals(complete.getValue(service.id), channels.toSet(), service.id)
        }
    }

    @Test
    fun routesUseOfficialHttpsDestinationsAndStoreSpecificManagementLinks() {
        val hosts = mapOf(
            "chatgpt" to setOf("chatgpt.com", "help.openai.com"),
            "claude" to setOf("claude.ai", "support.claude.com"),
            "youtube" to setOf("www.youtube.com", "support.google.com"),
            "netflix" to setOf("www.netflix.com", "help.netflix.com"),
            "spotify" to setOf("www.spotify.com", "support.spotify.com"),
            "tving" to setOf("www.tving.com"),
            "wavve" to setOf("wavve.com"),
            "watcha" to setOf("help.watcha.com"),
            "disney" to setOf("www.disneyplus.com", "help.disneyplus.com"),
            "laftel" to setOf("help.laftel.net"),
            "wow" to setOf("news.coupang.com"),
            "melon" to setOf("faqs2.melon.com"),
            "millie" to setOf("www.millie.co.kr"),
            "googleone" to setOf("one.google.com", "support.google.com"),
            "icloud" to setOf("support.apple.com"),
            "applemusic" to setOf("music.apple.com", "support.apple.com"),
            "microsoft365" to setOf("account.microsoft.com", "support.microsoft.com"),
        )
        assertEquals(setOf("chatgpt", "claude", "youtube", "netflix", "spotify"), quickServices.map { it.id }.toSet())
        assertEquals("https://www.disneyplus.com/account/cancel-subscription", subscriptionServices.first { it.id == "disney" }.routes.first { it.channel == BillingChannel.WEB }.url)
        for (service in subscriptionServices) {
            for (route in service.routes) {
                // 비서에게도 이 순서를 준다. 주소가 섞이면 비서의 답이 버려진다.
                assertTrue(route.steps.none { Regex("[a-z0-9]\\.[a-z]{2,}").containsMatchIn(it) }, service.id)
                if (service.id !in hosts && route.channel in setOf(BillingChannel.WEB, BillingChannel.UNKNOWN)) {
                    assertEquals(null, route.url)
                    continue
                }
                // 통신사마다 해지하는 곳이 달라 한 주소로 보내지 않는다.
                if (route.channel == BillingChannel.PARTNER && route.url == null) {
                    assertTrue("T 우주" in route.steps.first() && "마이케이티" in route.steps.first() && "유독" in route.steps.first(), service.id)
                    continue
                }
                val url = assertNotNull(route.url, service.id)
                assertTrue(url.startsWith("https://") && url.none { it.isWhitespace() }, url)
                when (route.channel) {
                    BillingChannel.APPLE -> assertEquals("https://account.apple.com/account/manage/section/subscriptions", url)
                    BillingChannel.GOOGLE_PLAY -> assertEquals("https://play.google.com/store/account/subscriptions", url)
                    else -> assertTrue(url.removePrefix("https://").substringBefore('/') in hosts.getValue(service.id), url)
                }
            }
        }
    }

    @Test
    fun instructionsWorkWithoutOpeningLinksAndUnknownBillingStartsWithReceipt() {
        for (service in subscriptionServices) {
            assertTrue(service.name.isNotBlank())
            for (route in service.routes) {
                assertTrue(route.channel.label.isNotBlank() && route.linkLabel.isNotBlank())
                assertTrue(route.steps.isNotEmpty() && route.steps.all { it.isNotBlank() })
            }
            val unknown = service.routes.single { it.channel == BillingChannel.UNKNOWN }
            assertTrue("영수증" in unknown.steps.first())
        }
    }
}
