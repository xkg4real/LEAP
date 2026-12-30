package io.github.xkg4real.leap.assistant

/** 대화를 처음 열었을 때의 인사. [hello]는 시간대의 인사이고 [offer]는 도울 일을 묻는 말이다. [service]는 비서가 켜져 있을 때 [offer] 대신 묻는 말이다. */
class Greeting(val hello: String, val offer: String, val service: String) {
    val served get() = Greeting(hello, service, service)
}

/**
 * 같은 시각에는 늘 같은 말이라 보고 있는 동안 바뀌지 않는다. 시간과 날이 바뀌면 다른 말로 묻는다.
 * 날씨나 안부처럼 도울 일과 무관한 말은 넣지 않는다. "좋은 밤"은 헤어질 때의 인사라 쓰지 않는다.
 */
fun greeting(day: Long, hour: Int): Greeting {
    val hello = when (hour) {
        in 5..10 -> "좋은 아침입니다"
        in 14..17 -> "좋은 오후입니다"
        in 18..21 -> "좋은 저녁입니다"
        22, 23, in 0..2 -> "늦은 시간에도 반갑습니다"
        // 한낮에는 어울리는 인사말이 없고, 새벽 세 시부터는 밤을 새운 사람과 일찍 일어난 사람을 가릴 수 없다.
        else -> "안녕하세요"
    }
    val turn = day * 3 + hour
    return Greeting(hello, OFFERS[turn.mod(OFFERS.size)], SERVICES[turn.mod(SERVICES.size)])
}

private val OFFERS = listOf(
    "무엇을 도와드릴까요?",
    "도와드릴 일이 있을까요?",
    "어떤 도움이 필요하세요?",
    "어떤 일을 도와드릴까요?",
    "궁금한 점이 있으신가요?",
)

/** 비서는 답만 하지 않고 계획하고 정리하고 해지도 맡는다. 기록을 찾아 주는 도구처럼 소개하지 않는다. */
private val SERVICES = listOf(
    "무엇을 맡아 드릴까요?",
    "무엇부터 챙겨 드릴까요?",
    "어떤 일을 맡아 드릴까요?",
    "무엇을 정리해 드릴까요?",
)
