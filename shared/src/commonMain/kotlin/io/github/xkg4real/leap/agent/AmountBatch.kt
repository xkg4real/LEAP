package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson

/**
 * 모델은 이번 문장에 나온 원화 금액의 역할만 읽는다. 변경 대상과 금액, 기존 원장 번호는
 * 기기에서 독립적으로 대조한다. 누락·추가·반복 주기 불일치가 하나라도 있으면 전체를 버린다.
 */
internal class AmountBatch(private val rows: List<Row>, private val correction: Boolean) {
    class Row(val handle: String, val amount: Long, val monthly: Boolean?, val plan: Boolean, val hasOld: Boolean)

    fun proposal(call: ToolCall): ToolCall? {
        if (call.name != spec.name || call.arguments.length > 1024) return null
        val roles = try {
            val input = parseJson(call.arguments) as? JsonObject ?: return null
            if (input.keys != setOf("roles")) return null
            input.list("roles").strings().iterator()
        } catch (_: IllegalArgumentException) {
            return null
        }

        val changes = mutableListOf<JsonObject>()
        for (row in rows) {
            if (row.hasOld && (!roles.hasNext() || roles.next() != "old")) return null
            if (!roles.hasNext()) return null
            val monthly = when (roles.next()) {
                "amount" -> null
                "once" -> false
                "monthly" -> true
                "keep" -> if (correction) row.monthly else return null
                else -> return null
            }
            if (monthly != row.monthly || correction && monthly == null) return null
            val action = if (row.plan) "change_plan" else "change_charge"
            changes += JsonObject().put("action", action).put("id", row.handle).put("amount", row.amount.toString())
            if (monthly != null) changes += JsonObject().put("action", "review_plan").put("id", row.handle).put("monthly", monthly)
        }
        if (roles.hasNext()) return null
        return ToolCall(call.id, "propose_changes", JsonObject().put("changes", JsonList(changes)).toString())
    }

    companion object {
        // 다른 업무가 섞이면 조회와 설명을 이어 갈 수 있는 일반 도구로 처리한다.
        private val other = Regex("계산|설명|비교|이유|알려|분석|얼마|왜|합산|합계|남는|잔액|가능|추천|조회|예측|해지|취소|삭제|송금해|송금하|송금도|은행|실행|예약|내역도|조건|보류|만약|경우|이상|이하|초과|미만|않으|이름|날짜변경|바꾸지|수정하지|변경하지|이체해|보내줘")
        fun onlyUpdates(key: String) = !other.containsMatchIn(key)

        const val instruction = "LEAP 기록의 금액 변경과 점검을 분류해 review_amounts를 한 번 호출해. 원화 금액 하나마다 등장 순서대로 역할 하나만 적어. " +
            "기존 금액에서 새 금액으로 바꾸면 첫 값은 old야. 새 금액은 점검 없으면 amount, 연결 점검 한 번이면 once, 매월 점검이면 monthly, 앞서 제안한 점검 유지면 keep이야. " +
            "여러 일정에 각각 한 번이면 새 금액마다 once야. 월급·월 지출은 매월이어도 점검 요청이 없으면 amount야. 날짜·목표를 그대로 두라는 말은 변경이 아니야. " +
            "날짜와 건수는 금액에서 제외해. 다른 업무나 질문, 모호한 지시, 조건부 변경은 빈 목록으로 답해. 실행하거나 저장하지 마."

        val spec = ToolSpec("review_amounts", "문장 속 원화 금액마다 역할을 분류한다.", """
            {"type":"object","properties":{"roles":{"type":"array","items":{
                "type":"string","enum":["old","amount","once","monthly","keep"]
            }}},"required":["roles"],"additionalProperties":false}
        """.trimIndent())
    }
}
