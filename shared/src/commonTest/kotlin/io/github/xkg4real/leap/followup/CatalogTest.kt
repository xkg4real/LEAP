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
        val complete = expected + added.associateWith { direct + stores }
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
        )
        for (service in subscriptionServices) {
            for (route in service.routes) {
                if (service.id !in hosts && route.channel in setOf(BillingChannel.WEB, BillingChannel.UNKNOWN)) {
                    assertEquals(null, route.url)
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
