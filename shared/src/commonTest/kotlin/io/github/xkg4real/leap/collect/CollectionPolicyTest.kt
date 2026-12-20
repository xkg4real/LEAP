package io.github.xkg4real.leap.collect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 본문은 형식을 흉내 낸 예시다. 실제 카드사 알림 형식은 수집 시험에서 모은 기록으로 채운다.
 */
class CollectionPolicyTest {

    private val all = AppRule(CollectMode.ALL)

    private fun notification(
        title: String? = null,
        text: String? = null,
        bigText: String? = null,
        subText: String? = null,
        isOngoing: Boolean = false,
    ) = RawNotification(
        platform = Platform.ANDROID,
        sourceApp = "com.example.app",
        postedAtEpochMillis = 1_000L,
        title = title,
        text = text,
        bigText = bigText,
        subText = subText,
        isOngoing = isOngoing,
    )

    @Test
    fun skipsAppsTheUserDidNotChoose() {
        val payment = notification(title = "OO카드", text = "승인 12,300원")
        assertEquals(CollectDecision.SKIP_NOT_ALLOWED, CollectionPolicy.decide(payment, rule = null))
    }

    @Test
    fun recordsEverythingInAllMode() {
        val notice = notification(title = "OO카드", text = "이번 달 명세서가 도착했습니다")
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(notice, all))
    }

    @Test
    fun sendersModeRecordsOnlyChosenSenders() {
        val rule = AppRule(CollectMode.SENDERS, setOf("OO카드", "1588-0000"))
        val byName = notification(title = "OO카드", text = "승인 12,300원 일시불")
        val byNumber = notification(title = "15880000", text = "[Web발신] 승인 9,900원")
        val friend = notification(title = "친구", text = "12,300원 보낼게")
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(byName, rule))
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(byNumber, rule))
        assertEquals(CollectDecision.SKIP_OTHER_SENDER, CollectionPolicy.decide(friend, rule))
    }

    @Test
    fun sendersModeKeepsPaymentsWithoutAWonAmount() {
        // "금액만" 방식이 버리던 알림 (한글 단위, 외화, 금액 없는 안내)도 보낸 곳이 맞으면 남는다.
        val rule = AppRule(CollectMode.SENDERS, setOf("OO카드"))
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(notification(title = "OO카드", text = "3만원 승인"), rule))
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(notification(title = "OO카드", text = "USD 9.99 승인"), rule))
        assertEquals(CollectDecision.RECORD, CollectionPolicy.decide(notification(title = "OO카드", text = "결제가 취소되었습니다"), rule))
    }

    @Test
    fun sendersModeWithNoSendersRecordsNothing() {
        val rule = AppRule(CollectMode.SENDERS)
        val payment = notification(title = "OO카드", text = "승인 12,300원")
        assertEquals(CollectDecision.SKIP_OTHER_SENDER, CollectionPolicy.decide(payment, rule))
    }

    @Test
    fun sendersModeNeedsATitle() {
        val rule = AppRule(CollectMode.SENDERS, setOf("OO카드"))
        val noTitle = notification(text = "OO카드 승인 12,300원")
        assertEquals(CollectDecision.SKIP_OTHER_SENDER, CollectionPolicy.decide(noTitle, rule))
    }

    @Test
    fun skipsOngoingAndBlankNotifications() {
        val ongoing = notification(title = "재생 중", text = "12,300원", isOngoing = true)
        val blank = notification(title = " ", text = null)
        assertEquals(CollectDecision.SKIP_ONGOING, CollectionPolicy.decide(ongoing, all))
        assertEquals(CollectDecision.SKIP_BLANK, CollectionPolicy.decide(blank, all))
    }

    @Test
    fun blankCheckLooksAtEveryField() {
        assertTrue(notification().isBlank)
        assertFalse(notification(subText = "부제").isBlank)
        assertFalse(notification(bigText = "긴 본문").isBlank)
    }

    @Test
    fun searchableTextDropsRepeatedContent() {
        val repeated = notification(title = "OO카드", text = "승인 12,300원", bigText = "승인 12,300원 일시불 누적 345,600원")
        assertEquals("OO카드\n승인 12,300원 일시불 누적 345,600원", repeated.searchableText())

        val distinct = notification(title = "OO카드", subText = "결제", text = "승인 12,300원")
        assertEquals("OO카드\n결제\n승인 12,300원", distinct.searchableText())
    }

    @Test
    fun modeCodesRoundTrip() {
        for (mode in CollectMode.entries) {
            assertEquals(mode, CollectMode.fromCode(mode.code))
        }
        assertEquals(null, CollectMode.fromCode(null))
        assertEquals(null, CollectMode.fromCode("unknown"))
        // 없앤 방식의 값은 "고르지 않음"으로 읽힌다.
        assertEquals(null, CollectMode.fromCode("amount_only"))
    }
}
