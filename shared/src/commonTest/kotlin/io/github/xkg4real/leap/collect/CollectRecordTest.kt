package io.github.xkg4real.leap.collect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CollectRecordTest {

    /** 역슬래시 한 글자. 기대하는 이스케이프 결과를 적을 때 쓴다. */
    private val bs = "\\"

    private val nextLine = Char(0x85).toString()
    private val lineSeparator = Char(0x2028).toString()
    private val paragraphSeparator = Char(0x2029).toString()

    private val base = RawNotification(
        platform = Platform.ANDROID,
        sourceApp = "com.example.card",
        postedAtEpochMillis = 1_765_900_000_000L,
    )

    private fun line(notification: RawNotification): String =
        CollectRecord.notificationLine(notification, CollectMode.ALL, recordedAtEpochMillis = 1_765_900_000_500L)

    @Test
    fun writesNotificationAsOneJsonObject() {
        val notification = base.copy(
            title = "OO카드",
            text = "승인 12,300원",
            channelId = "payment",
            key = "0|com.example.card|1|null|10001",
        )
        assertEquals(
            """{"schema":2,"kind":"notification","platform":"android","app":"com.example.card",""" +
                """"mode":"all","postedAt":1765900000000,"recordedAt":1765900000500,""" +
                """"title":"OO카드","text":"승인 12,300원","channel":"payment",""" +
                """"key":"0|com.example.card|1|null|10001","groupSummary":false}""",
            line(notification),
        )
    }

    @Test
    fun leavesOutMissingValues() {
        val written = line(base.copy(text = "본문"))
        assertFalse(written.contains("\"title\""))
        assertFalse(written.contains("\"bigText\""))
        assertFalse(written.contains("null"))
    }

    @Test
    fun keepsEachRecordOnOneLine() {
        val text = "가\n나\r\n다" + lineSeparator + "라" + paragraphSeparator + "마" + nextLine + "바"
        val written = line(base.copy(text = text))

        val expected = "가${bs}n나${bs}r${bs}n다${bs}u2028라${bs}u2029마${bs}u0085바"
        assertTrue(written.contains(expected), written)
        assertFalse(written.any { it == '\n' || it == '\r' || it.code == 0x85 || it.code == 0x2028 || it.code == 0x2029 })
    }

    @Test
    fun escapesQuotesBackslashesAndControlCharacters() {
        val text = "\"따옴표\" 역슬래시$bs 탭\t 제어" + Char(1)
        val written = line(base.copy(text = text))

        val expected = "\"text\":\"$bs\"따옴표$bs\" 역슬래시$bs$bs 탭${bs}t 제어${bs}u0001\""
        assertTrue(written.contains(expected), written)
    }

    @Test
    fun keepsEmojiAndEscapesBrokenSurrogates() {
        val high = Char(0xD83D).toString()
        val low = Char(0xDCB3).toString()
        val emoji = high + low // 신용카드 그림 글자

        assertTrue(line(base.copy(text = "결제 $emoji")).contains("결제 $emoji"))
        assertTrue(line(base.copy(text = "깨진 $high 글자")).contains("깨진 ${bs}ud83d 글자"))
        assertTrue(line(base.copy(text = "깨진 $low")).contains("깨진 ${bs}udcb3"))
    }

    @Test
    fun writesModeAndIosPlatform() {
        val ios = RawNotification(
            platform = Platform.IOS,
            sourceApp = "OO카드",
            postedAtEpochMillis = 1L,
            title = "결제",
            subText = "부제",
            text = "승인 12,300원",
        )
        val written = CollectRecord.notificationLine(ios, CollectMode.SENDERS, recordedAtEpochMillis = 2L)
        assertTrue(written.contains(""""platform":"ios""""))
        assertTrue(written.contains(""""mode":"senders""""))
        assertTrue(written.contains(""""subText":"부제""""))
    }

    @Test
    fun writesEvents() {
        assertEquals(
            """{"schema":2,"kind":"event","type":"listener_connected","at":1765900000000}""",
            CollectRecord.eventLine("listener_connected", atEpochMillis = 1_765_900_000_000L),
        )
    }
}
