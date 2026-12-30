package io.github.xkg4real.leap.secretary

import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult

/** 비서와 이어 가는 대화 하나를 보낸 내역 한 줄에 적는다. 파일을 쓰므로 화면 밖의 스레드에서 부른다. */
internal class SentTalk(private val sent: SentLog, private val provider: String, private val now: () -> Long) {
    private var entry: Long? = null

    /** 요청 하나를 보내기 전에 부른다. 거짓이면 적지 못한 것이니 보내지 않는다. [title]은 첫 요청에만 쓴다. [kinds]는 그 요청에 함께 담는 것이다. */
    fun write(title: String, kinds: Map<String, Int>): Boolean = runCatching {
        val id = entry
        if (id == null) entry = sent.start(title, provider, now(), requests = 1, kinds) else sent.more(id, kinds)
    }.isSuccess

    fun answered() = end(SentResult.ANSWERED)
    fun returned() = end(SentResult.RETURNED)
    private fun end(result: SentResult) { entry?.let { id -> runCatching { sent.finish(id, result) } } }

    companion object {
        /** 누르지 않았는데 먼저 살펴볼 때 질문 대신 적는 제목. */
        const val DAILY = "오늘 먼저 살펴보기"
        const val NOT_NOTED = "보낸 내역을 적지 못해 보내지 않았어요. 개인정보 보호의 ‘외부 AI에 보낸 내역’을 확인해 주세요."
    }
}

internal const val REFUSED = "AI가 이 질문에는 답하지 않겠다고 했어요."
internal const val CUT = "AI의 답이 길어 끝까지 받지 못했어요."
