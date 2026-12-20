package io.github.xkg4real.leap.collect

/** 알림이 온 플랫폼. */
enum class Platform(val code: String) {
    ANDROID("android"),
    IOS("ios"),
}

/**
 * 기기에서 받은 알림 한 건의 원문. 기기 밖으로 보내지 않는다.
 *
 * 안드로이드는 알림 접근 서비스가, 아이폰은 단축어 자동화가 부른 앱 인텐트가 채운다.
 * 플랫폼이 주지 않는 값은 null로 둔다.
 *
 * @property sourceApp 안드로이드는 패키지 이름, 아이폰은 단축어가 넘긴 앱 이름
 * @property bigText 펼친 알림의 긴 본문 (안드로이드)
 * @property subText 부제 (아이폰) 또는 보조 문구 (안드로이드)
 * @property key 같은 알림의 갱신을 알아보는 키 (안드로이드)
 */
data class RawNotification(
    val platform: Platform,
    val sourceApp: String,
    val postedAtEpochMillis: Long,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val subText: String? = null,
    val channelId: String? = null,
    val key: String? = null,
    val isOngoing: Boolean = false,
    val isGroupSummary: Boolean = false,
) {
    /** 내용이 하나도 없는 알림인가. */
    val isBlank: Boolean
        get() = title.isNullOrBlank() && text.isNullOrBlank() &&
            bigText.isNullOrBlank() && subText.isNullOrBlank()

    /**
     * 금액을 찾을 때 읽는 글. 제목, 부제, 본문, 긴 본문을 줄바꿈으로 잇는다.
     * 한쪽이 다른 쪽에 통째로 들어 있으면 긴 쪽만 남겨 같은 금액을 두 번 세지 않는다.
     */
    fun searchableText(): String {
        val parts = mutableListOf<String>()
        for (candidate in listOf(title, subText, text, bigText)) {
            val value = candidate?.trim().orEmpty()
            if (value.isEmpty()) continue
            if (parts.any { it.contains(value) }) continue
            parts.removeAll { value.contains(it) }
            parts += value
        }
        return parts.joinToString(separator = "\n")
    }
}
