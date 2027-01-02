package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.bankSources
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.OwnKeyAi

// 동의한 뒤 실행할 조작. 빈 값은 감지를 켜는 경우다. 화면이 다시 만들어져도 남도록 경로의 id로 넘긴다.
private const val SHOPS = "shops"
private const val CARD = "card:"
private const val BANK = "bank:"

/**
 * 알림을 읽기 시작하거나 새로운 종류의 정보를 더 읽게 하는 조작은 모두 동의 화면을 거친다.
 * 범위를 줄이거나, 감지가 꺼져 있거나, 이미 동의한 종류에 앱만 더하는 조작은 바로 적용한다.
 */
internal fun Concept.startDetection() = open(Page.CONSENT)

internal fun Concept.selectPaymentApp(source: String, value: Boolean) {
    val control = vm.detection
    if (value && control.data.enabled && control.data.sources.isEmpty()) open(Page.CONSENT, CARD + source)
    else control.select(source, value)
}

internal fun Concept.selectBankApp(source: String, value: Boolean) {
    val control = vm.detection
    if (value && control.data.enabled && control.data.bankApps.isEmpty()) open(Page.CONSENT, BANK + source)
    else control.selectBank(source, value)
}

internal fun Concept.recordShops(value: Boolean) {
    val control = vm.detection
    if (value && control.data.enabled && control.data.sources.isNotEmpty()) open(Page.CONSENT, SHOPS)
    else control.includeShops(value)
}

private fun DetectionState.after(request: String): DetectionState = when {
    request == SHOPS -> copy(includeShops = true)
    request.startsWith(CARD) -> copy(sources = sources + request.removePrefix(CARD))
    request.startsWith(BANK) -> copy(bankApps = bankApps + request.removePrefix(BANK))
    else -> this
}

internal val Secretary.company get() = provider.substringBefore(" · ")
/** 알림에서 찾은 것도 저장하면 기록이라 정식 앱에서도 나간다. 비서가 보내는 것을 말하는 곳마다 이 말을 쓴다. */
internal const val SAVED_IS_MINE = "알림에서 찾은 것이라도 확인해서 정기지출, 입출금 일정이나 할 일로 저장했으면 내 기록이라 이름, 금액, 날짜를 보내요."
internal const val RELAY_HISTORY = "비서를 켠 뒤 나눈 대화에는 앱이 답한 질문과 앱의 답 본문을 넣지 않아요. 예산 초안은 방금 입력한 문장만 보내요."
internal const val HISTORY_SENT = "비서를 켠 뒤 나눈 대화에는 앱이 답한 질문도 들어가요. 앱의 답 본문 대신 ‘앱이 답함’만 보내요."
internal const val CHECK_SENT = "입출금 일정을 이번 달에 직접 확인했는지도 보내요."
/** 비서가 알림에서 읽은 것 가운데 보내는 것. 비서 동의에서 고른 범위를 따른다. */
internal val Share.fromNotices get() = when {
    !notices -> "알림에서 읽은 것은 보내지 않아요. 가게마다 쓴 돈은 앱이 계산해 답 아래에 보여 줘요. 다만 "
    shops -> "알림에서 읽은 결제와 입출금을 한 건씩, 가게 이름과 금액, 날짜까지 보내요. "
    else -> "알림에서 읽은 결제는 종류와 업종, 달마다 더한 금액과 건수를 보내요. ‘해지 신청 뒤에 결제된 것 1건’처럼 찾은 신호의 종류와 건수도 보내요. "
} + SAVED_IS_MINE + " " + CHECK_SENT
/** 묻지 않아도 나가는 때. ‘매일 먼저 살펴보기’를 켠 동안에만 말한다. */
internal val OutsideAi.unasked get() = if (daily == null) "" else " ‘매일 먼저 살펴보기’를 켜 두어서 하루 한 번은 묻지 않아도 보내요."

/** 알림에서 찾은 것을 저장하는 화면에 두는 한 줄. 비서가 켜져 있으면 저장한 것이 밖으로 나간다. */
@Composable
internal fun SavedIsSent(c: Concept) {
    val company = outsideAi?.secretary?.company
    if (company == null || c.state.demo) return
    Gap(4)
    Hint("비서가 켜져 있어, 저장하면 이름, 금액, 날짜를 ${company}에도 보내요.")
}

@Composable
private fun Fact(title: String, text: String) {
    Gap(20)
    Text(title, Modifier.semantics { heading() }, color = ink, style = MaterialTheme.typography.titleMedium)
    Gap(4)
    Text(text, Modifier.fillMaxWidth(), color = ink, style = MaterialTheme.typography.bodyMedium)
}

/** 권한을 요청하기 직전에 읽을 정보와 목적을 알리고 직접 동의를 받는다. 뒤로 가면 아무것도 바뀌지 않는다. */
@Composable
internal fun ConsentScreen(c: Concept) {
    val context = LocalContext.current
    val control = c.vm.detection
    val request = c.route.id
    // 동의하면 실제로 읽게 될 범위 전체를 보여 준다. 전에 골라 둔 앱과 가맹점 기록도 빠뜨리지 않는다.
    val next = control.data.after(request)
    val cards = next.sources.isNotEmpty()
    val bank = next.bankApps.isNotEmpty()
    val shops = cards && next.includeShops
    val needsAccess = request.isEmpty() && !hasAccess()
    Gap(24)
    Title(when {
        request == SHOPS -> "가맹점명도\n저장할까요?"
        cards && bank && request.isEmpty() -> "결제와 입출금 알림을\n읽어도 될까요?"
        request.startsWith(BANK) || !cards -> "입출금 알림을\n읽어도 될까요?"
        else -> "결제 알림을\n읽어도 될까요?"
    })
    Gap(14)
    val purpose = when {
        cards && bank -> "정기결제와 중복 결제를 찾고 입출금 일정을 확인하기 위해"
        bank -> "급여, 적금과 이체 일정을 확인하기 위해"
        else -> "정기결제, 가격 인상과 중복 결제를 찾기 위해"
    }
    Text("LEAP은 $purpose, 선택한 금융 앱의 새 알림에서 아래 정보를 읽어 이 휴대폰에 저장해요. " +
        "LEAP을 닫아 두어도 새 알림이 올 때마다 읽어요.", color = ink, style = MaterialTheme.typography.bodyLarge)
    Gap(4)
    if (cards) Fact("결제 알림 · ${next.sources.mapNotNull(paymentSources::get).joinToString(", ")}",
        "서비스 이름, 금액, 시각, 승인 또는 취소 여부, 결제 경로와 알림을 보낸 앱을 저장해요." +
            if (shops) " 목록에 없는 결제처의 가맹점명도 저장해요. 병원처럼 생활을 짐작하게 하는 이름이 들어갈 수 있어요." else "")
    if (bank) Fact("입출금 알림 · ${next.bankApps.mapNotNull(bankSources::get).joinToString(", ")}",
        "입출금 종류와 방향, 금액, 시각과 알림을 보낸 앱을 저장해요.")
    val outside = outsideAi
    val secretary = outside?.secretary
    val stays = secretary?.share?.notices == false || secretary == null && outside?.setup?.notices == false
    Fact(if (stays) "읽은 것은 휴대폰 밖으로 보내지 않아요" else if (secretary != null) "비서가 켜져 있어 ${secretary.company}에도 보내요" else if (outside?.secretaryPage != null) "지금은 휴대폰 밖으로 보내지 않아요" else "휴대폰 밖으로 보내지 않아요",
        (if (stays) "비서를 켜도 알림에서 읽은 것은 외부 AI에 보내지 않아요. 다만 ${if (secretary == null) "비서를 켜면, " else ""}$SAVED_IS_MINE${outside?.unasked.orEmpty()}"
        else if (secretary != null) "비서가 기록을 찾아볼 때 ${secretary.share.fromNotices}${outside.unasked}"
        else if (outside?.setup != null) "비서에 동의하면 알림에서 읽은 것도 동의한 만큼 LEAP 서버를 거쳐 외부 AI에 보내요."
        else if (outside is OwnKeyAi) "비서에 동의하고 AI 키를 넣으면 알림에서 읽은 것도 동의한 만큼 외부 AI에 보내요. 전에 한 동의가 남아 있으면 키만 다시 넣어도 보내요."
        else if (outside != null) "알림에서 읽은 정보는 외부 AI에도 보내지 않아요."
        else "이 앱에는 인터넷 권한이 없어요.") + " 알림 원문, 카드번호와 계좌번호는 저장하지 않아요. 읽은 정보는 암호화해 최대 90일, 500건까지 보관해요.")
    Fact("동의하지 않아도 괜찮아요",
        "정기지출 등록과 일정 관리는 그대로 쓸 수 있어요. 동의한 뒤에도 감지 설정에서 끄거나 저장한 내역을 지울 수 있어요.")
    if (needsAccess) Fact("다음 화면에서 허용해 주세요",
        "Android 설정이 열리면 ‘LEAP 결제 자동 감지’를 허용해 주세요. 다른 앱의 알림도 전달될 수 있지만, 선택하지 않은 앱의 알림은 내용을 읽지 않고 버려요.")
    Gap(12)
    TextAction("개인정보 처리방침 보기", flush = true) { c.open(Page.POLICY) }
    Gap(12)
    FixedAction {
        Primary("동의하고 계속", enabled = (cards || bank) && !control.busy && !control.loading && !control.failed) {
            when {
                request == SHOPS -> control.includeShops(true)
                request.startsWith(CARD) -> control.select(request.removePrefix(CARD), true)
                request.startsWith(BANK) -> control.selectBank(request.removePrefix(BANK), true)
                else -> control.enable(true)
            }
            c.back()
            if (needsAccess) openAccessSettings(context, c)
        }
        Gap(8)
        Secondary("동의하지 않기") { c.back() }
    }
}
