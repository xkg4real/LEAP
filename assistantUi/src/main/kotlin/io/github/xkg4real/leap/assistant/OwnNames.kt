package io.github.xkg4real.leap.assistant

/**
 * 사용자가 직접 붙인 항목 이름과 계정 구분 이름. 이번 질문을 읽을 때만 쓰고 대화 상태에 남기지 않는다.
 * "구독"이나 "보험"처럼 질문에 흔히 쓰는 말과 겹치는 이름은 전체 합계를 묻는 질문과 구별할 수 없어 제외한다.
 */
internal class OwnNames(private val charges: List<SampleCharge>) {
    private fun usable(name: String): String? = IntentModel.compactQuery(name).takeIf { key ->
        key.length >= 2 && !IntentModel.supportsScope(name) && fixedBills.keys.none { key in it } &&
            IntentModel.serviceAliases.values.none { aliases -> aliases.any { key in it || it in key } }
    }

    private val custom = charges.filter { it.service == CUSTOM_SERVICE }
        .mapNotNull { charge -> usable(charge.name)?.let { it to charge } }
    private val labels = charges.filter { it.label.isNotEmpty() }
        .mapNotNull { charge -> usable(charge.label)?.let { it to charge } }

    /** 긴 이름부터 맞춘다. "헬스장 PT"를 "헬스장"으로 읽지 않는다. */
    val items: List<String> = custom.map { it.first }.distinct().sortedByDescending { it.length }
    val spoken: List<String> = (custom + labels).map { it.first }.distinct()

    class Mention(val names: List<String>, val merchants: List<String>, private val chosen: Set<String>, private val labelled: Set<String>) {
        fun select(items: List<SampleCharge>): List<SampleCharge> {
            val named = if (names.isEmpty()) items else items.filter { it.id in chosen }
            val matching = named.filter { it.id in labelled }
            return matching.ifEmpty { named }
        }
    }

    fun mentioned(text: String): Mention {
        var rest = text
        val found = items.filter { key -> (key in rest).also { if (it) rest = rest.replace(key, " ") } }
        val chosen = custom.filter { it.first in found }.map { it.second }
        return Mention(chosen.map { it.name }.distinct(), chosen.map { it.merchant.ifEmpty { it.name } }, chosen.map { it.id }.toSet(),
            labels.filter { it.first in rest }.map { it.second.id }.toSet())
    }

    /** "헬스장 얼마야?"처럼 이름과 금액만 묻는 질문. 같은 이름이 구독과 고정비에 함께 있으면 고르지 않는다. */
    fun charge(text: String): SampleCharge? {
        val key = items.firstOrNull { text.startsWith(it) && namedCharge.matches(text.removePrefix(it)) } ?: return null
        val matches = custom.filter { it.first == key }.map { it.second }
        return matches.firstOrNull()?.takeIf { first -> matches.all { it.fixed == first.fixed } }
    }
}
