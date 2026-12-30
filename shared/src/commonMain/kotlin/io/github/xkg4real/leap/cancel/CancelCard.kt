package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.subscriptionServices

/** 해지 카드가 지금 어디까지 왔는지. */
enum class CancelStage {
    ASKING,
    /** 해지 화면이나 메일 앱을 열었거나 순서를 보여 줬고, 아직 다녀오지 않았다. */
    OPENED,
    /** LEAP이 버튼을 누르고 있다. 대신 누르지 않는 앱에는 없다. */
    PRESSING,
    /** 돌아온 사용자에게 마쳤는지 묻는다. */
    CHECKING,
    SAVING, RECORDED, KEPT,
}

/** 카드 위의 띠에 적는 말. [failed]면 화면이나 메일 앱을 열지 못했고, [entry]는 남긴 기록이다. */
fun CancelOffer.statusLabel(stage: CancelStage, failed: Boolean, entry: Entry?): String = when (stage) {
    CancelStage.ASKING -> question
    CancelStage.OPENED -> when (cancelWay(this)) {
        is CancelWay.Open -> if (failed) "화면을 열 수 없어요" else "화면을 열었어요"
        is CancelWay.Mail -> if (failed) "메일 앱을 열 수 없어요" else "메일 앱에 써 뒀어요"
        is CancelWay.Guide -> "이 순서로 신청해 주세요"
    }
    CancelStage.PRESSING -> "LEAP이 해지하고 있어요"
    CancelStage.CHECKING -> "해지를 마쳤나요?"
    CancelStage.SAVING -> "기록하고 있어요"
    CancelStage.RECORDED -> if (entry is Entry.Task) "확인할 일로 남겼어요" else "해지 기록을 남겼어요"
    CancelStage.KEPT -> "그대로 두었어요"
}

/** 카드에서 고를 수 있는 결제처. 카탈로그에 없는 구독이면 모두다. */
val CancelOffer.channels: List<BillingChannel> get() = subscriptionServices.find { it.id == serviceId }?.routes?.map { it.channel } ?: BillingChannel.entries

/** 카드에서 고른 결제처와 적은 사이트를 담은 구독. */
fun CancelOffer.chosen(channel: BillingChannel?, site: String?): CancelOffer = copy(channel = channel, site = site)

/** 화면이나 메일 앱을 열지 못한 까닭 자리에 적는, 직접 할 일. 열 것이 없으면 null이다. */
val CancelWay.openProblem: String? get() = when (this) {
    is CancelWay.Open -> "인터넷 앱에서 ${url.removePrefix("https://")}를 열어 주세요."
    is CancelWay.Mail -> "${to}로 아래 문구를 보내 주세요."
    is CancelWay.Guide -> null
}

/** ‘해지하기’를 고른 뒤에 순서를 펴 두는지. [failed]면 카드에 까닭이 적혀 있고, 그때는 순서와 문구가 할 수 있는 전부다. */
fun CancelWay.opensSteps(failed: Boolean): Boolean = this is CancelWay.Guide || failed

/** ‘해지하기’를 고른 뒤에 보이는 복사할 요청 문구. 메일은 앱에 써 두므로 [failed]일 때만 보인다. */
fun CancelWay.requestText(failed: Boolean): String? = when (this) {
    is CancelWay.Guide -> request
    is CancelWay.Mail -> body.takeIf { failed }
    is CancelWay.Open -> null
}

/** 남긴 기록을 확인할 날. */
val Entry.checkDate: String? get() = when (this) {
    is Entry.Stop -> fullDate(due)
    is Entry.Task -> due?.let(::fullDate)
    else -> null
}

/** 남긴 기록 아래에 적는, 그날 할 일. 해지 기록 대신 확인할 일로 남겼으면 정기지출에서 빼는 말도 알려 준다. */
fun CancelOffer.afterRecord(entry: Entry?): String =
    "그날이 지나면 또 결제됐는지 확인해 주세요." + if (entry is Entry.Task && chargeId != null) " 정기지출에서 빼려면 ‘$name 지워줘’라고 말해 주세요." else ""

/** 카드의 단추와 안내에 적는 말. */
object CancelText {
    const val WHERE_PAID = "어디에서 결제했나요?"
    const val CHANNEL = "결제처"
    const val CHANGE_CHANNEL = "결제처 바꾸기"
    const val START = "해지하기"
    const val KEEP = "그대로 두기"
    const val EXAMPLE = "예시 내역이라 기록은 예시에만 남아요. 실제로 해지하려면 내 기록에서 해 주세요."

    const val SITE_FIELD = "결제한 사이트 주소 (선택)"
    const val SITE_HINT = "example.com"
    const val USE_SITE = "이 사이트로 할게요"
    const val SITE = "사이트"
    const val CHANGE_SITE = "사이트 바꾸기"
    /** 사이트를 적는 칸 아래의 말. [misread]면 사이트의 이름으로 읽을 수 없었다. */
    fun siteNote(misread: Boolean) = if (misread) "사이트 주소로 읽을 수 없어요. example.com처럼 적어 주세요." else "적으면 그 사이트를 바로 열어 드려요."

    fun stepsLabel(shown: Boolean) = if (shown) "순서 접기" else "순서 보기"
    const val REQUEST_COPY = "문구 복사"
    const val REQUEST_COPIED = "문구를 복사했어요"

    const val COME_BACK = "마치고 돌아오면 여기에서 알려 주세요."
    /** 다음 결제일을 몰라서 마친 뒤에 물어야 할 때. */
    const val ASKS_DAY = "‘마쳤어요’를 누르면 다음 결제일을 물어봐요. 그날 또 결제됐는지 확인할 수 있게 적어 둬요."
    const val FINISHED = "마쳤어요"
    const val NOT_YET = "아직이에요"

    const val CHECK_DATE = "확인할 날"
    const val UNDO = "되돌리기"
    const val KEPT = "해지하지 않았고 기록도 그대로예요."
}
