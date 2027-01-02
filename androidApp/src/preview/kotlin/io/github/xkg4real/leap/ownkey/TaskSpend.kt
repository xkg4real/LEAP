package io.github.xkg4real.leap.ownkey

/** 고정된 업무 이름만 사용한다. 키, 원문, 결제처, 응답 본문은 보관하지 않는다. */
internal enum class WorkKind(val label: String) {
    CHECK("연결 확인"), CLASSIFY("질문 분류"), RECORD("기록 해석"), DRAFT("예산 초안"),
    REVIEW("매일 점검"), CANCEL("해지 지원"), ASSIST("비서 대화")
}
internal data class TaskSpend(val calls: Int = 0, val usd: Double = 0.0, val unknown: Int = 0) {
    fun record(price: Double?): TaskSpend {
        if (price == null || !price.isFinite() || price < 0.0) return copy(calls = calls + 1, unknown = unknown + 1)
        return copy(calls = calls + 1, usd = usd + price)
    }
}
