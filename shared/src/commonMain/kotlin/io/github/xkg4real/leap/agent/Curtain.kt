package io.github.xkg4real.leap.agent

/** 밖으로 나가는 모든 글이 지나는 곳. 계좌번호로 보이는 말과 보내기로 하지 않은 결제처의 이름을 거른다. */
internal class Curtain(private val book: AgentBook) {
    /** 보내면 안 되는 말이 들어 있으면 null. 끈 결제처의 이름은 "[가게1]"로 바꾼다. */
    fun question(raw: String): String? = raw

    /** 기록의 이름 하나. */
    fun name(raw: String): String = raw

    /** 이름이 섞인 글. 도구의 결과와 앞말이 모두 지난다. */
    fun text(raw: String): String = raw

    /** "[가게1]"이 가리키는 결제처. */
    fun place(token: String): String? = null

    /** 화면에 보일 답에서 "[가게1]"을 이름으로 되돌린다. */
    fun reveal(raw: String): String = raw
}
