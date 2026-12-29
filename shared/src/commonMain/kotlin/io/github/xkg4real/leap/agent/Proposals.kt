package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.json.JsonObject

/** 비서가 정리하자고 한 변경. 확인 카드를 만들 뿐이고 저장하지 않는다. */
internal class Proposals(private val book: AgentBook, private val handles: Handles, private val facts: Facts, private val curtain: Curtain) {
    var cards: List<Card> = emptyList()
        private set

    /** 다시 부르면 앞의 제안을 바꾼다. 받을 수 없으면 앞의 제안은 그대로 두고 까닭을 돌려준다. */
    fun propose(arguments: JsonObject): ToolText = ToolText("제안할 수 없어요", failed = true)

    companion object {
        val spec = ToolSpec("propose_changes", "", "{}")
    }
}
