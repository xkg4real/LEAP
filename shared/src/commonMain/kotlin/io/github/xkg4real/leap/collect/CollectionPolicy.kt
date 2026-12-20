package io.github.xkg4real.leap.collect

/** 앱 하나에 대해 사용자가 고른 기록 방식. 고르지 않은 앱은 기록하지 않는다. */
enum class CollectMode(val code: String) {
    /** 이 앱의 알림을 모두 기록한다. 카드사 앱, 증권 앱처럼 금융 알림만 보내는 앱에 쓴다. */
    ALL("all"),

    /**
     * 사용자가 지정한 보낸 곳에서 온 알림만 기록한다. 문자 앱, 메신저처럼 개인 대화가 섞이는 앱에 쓴다.
     * 보낸 곳은 알림 제목으로 가린다 (문자의 발신 번호나 저장된 이름, 알림톡의 채널 이름).
     */
    SENDERS("senders");

    companion object {
        fun fromCode(code: String?): CollectMode? = entries.firstOrNull { it.code == code }
    }
}

/** 앱 하나의 기록 규칙. [senders]는 [CollectMode.SENDERS]일 때만 쓴다. */
data class AppRule(val mode: CollectMode, val senders: Set<String> = emptySet())

/** 알림 한 건을 기록할지에 대한 판정. */
enum class CollectDecision {
    RECORD,

    /** 사용자가 고르지 않은 앱 */
    SKIP_NOT_ALLOWED,

    /** 재생 중, 내려받는 중처럼 계속 떠 있는 알림 */
    SKIP_ONGOING,

    /** 내용이 없는 알림 */
    SKIP_BLANK,

    /** "보낸 곳 지정" 방식인데 지정하지 않은 곳에서 온 알림 (개인 대화 등) */
    SKIP_OTHER_SENDER,
}

/**
 * 받은 알림을 기록할지 정한다.
 *
 * 고르지 않은 앱의 알림은 내용을 읽기 전에 걸러야 한다. 플랫폼 쪽 코드는 [rule]이 null이면
 * 알림 내용을 꺼내지 않고 버린다. 여기의 null 처리는 그 규칙을 한 번 더 지키는 안전장치다.
 */
object CollectionPolicy {

    fun decide(notification: RawNotification, rule: AppRule?): CollectDecision {
        if (rule == null) return CollectDecision.SKIP_NOT_ALLOWED
        if (notification.isOngoing) return CollectDecision.SKIP_ONGOING
        if (notification.isBlank) return CollectDecision.SKIP_BLANK
        if (rule.mode == CollectMode.SENDERS && !SenderMatch.matches(notification.title, rule.senders)) {
            return CollectDecision.SKIP_OTHER_SENDER
        }
        return CollectDecision.RECORD
    }
}
