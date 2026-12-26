package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson

enum class BackupProblem(val text: String) {
    NOT_BACKUP("LEAP 백업 파일이 아니에요. 다른 파일을 골라 주세요."),
    LOCKED("비밀번호가 다르거나 파일이 손상됐어요."),
    NEWER("이 버전에서 읽을 수 없는 백업이에요. LEAP을 업데이트한 뒤 다시 시도해 주세요."),
}

/** 저장한 기록의 종류와 건수. 한 건도 없는 종류는 뺀다. */
data class RecordCount(val name: String, val count: Int)

/** [detected]는 결제 알림에서 찾은 내역의 이름과 건수다. */
fun LedgerView.counts(detected: RecordCount? = null): List<RecordCount> = listOfNotNull(
    RecordCount("구독과 고정비", expenses.size), RecordCount("입출금 일정", bankPlans.size), RecordCount("자산", holdings.size),
    RecordCount("목표", goals.size), RecordCount("점검 일정", tasks.size), RecordCount("맞춤 공간", spaces.size),
    RecordCount("해지 신청 기록", records.size), detected,
).filter { it.count > 0 }

/**
 * 백업 파일을 풀었을 때 나오는 내용. 두 앱이 같은 파일을 연다. 비밀번호로 잠그고 푸는 일은 각 앱이 맡는다.
 * [madeAt]은 만든 시각(밀리초)이고, [detected]는 안드로이드가 감지한 결제 내역을 담은 JSON이다. 아이폰은 만들지 않는다.
 */
class BackupContent(val madeAt: Long, val ledger: Ledger, val detected: String? = null) {
    fun encode(): String {
        val content = JsonObject().put("version", VERSION).put("made", madeAt).put("ledger", LedgerFormat.encode(ledger))
        if (detected != null) content.put("detected", parseJson(detected))
        return content.toString()
    }

    companion object {
        private const val VERSION = 1

        /** 읽지 못하면 예외를 던진다. 비밀번호가 맞았다면 까닭은 이 버전이 모르는 형식뿐이다. */
        @Throws(Exception::class)
        fun decode(raw: String): BackupContent {
            val content = requireNotNull(parseJson(raw) as? JsonObject) { "백업의 형식이 달라요" }
            require(content.int("version") == VERSION) { "이 버전에서 읽을 수 없는 백업이에요" }
            return BackupContent(content.long("made"), LedgerFormat.decode(content.string("ledger")),
                if (content.has("detected")) content.child("detected").toString() else null)
        }
    }
}
