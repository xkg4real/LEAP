package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.subscriptionServices

private const val STEP_MILLIS = 20_000L
private const val TOTAL_MILLIS = 180_000L
private const val SIGN_IN_MILLIS = 300_000L
/** 화면이 다 뜨기 전에 내리면 단추를 지나칠 수 있다. */
private const val SETTLE_MILLIS = 2_000L

/** 주소창을 읽을 수 있는 브라우저와 그 주소창의 이름. 다른 브라우저에서는 공식 사이트인지 확인할 수 없어 누르지 않는다. */
val addressBars = mapOf(
    "com.android.chrome" to "com.android.chrome:id/url_bar",
    "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
)

/** 누르면 돈이 나가거나 요금제나 계정이 바뀌거나 해지를 그만두는 단추에 적힌 말. */
private val forbidden = listOf(
    "구매", "결제", "주문", "변경", "업그레이드", "다운그레이드", "일시중지", "일시 중지", "일시정지", "삭제", "탈퇴", "할인", "혜택", "받기", "환불",
    "가입", "구독하기", "재신청", "재구독", "재개", "켜기", "유지", "취소하지", "해지하지", "안 함",
    "buy", "purchase", "pay", "order", "change", "switch", "upgrade", "downgrade", "pause", "delete", "remove", "discount", "offer", "claim", "refund",
    "subscribe", "resume", "renew", "turn on", "keep", "don't cancel",
)

/** 해지를 누른 뒤에 끼어들어 다른 것을 권하는 화면에 적힌 말. 받아들이면 해지되지 않는다. */
private val temptations = listOf(
    "할인", "일시중지", "일시 중지", "일시정지", "요금제 변경", "요금제를 변경", "업그레이드", "다운그레이드", "혜택 받", "혜택을 받",
    "discount", "% off", "offer", "pause", "change plan", "switch plan", "upgrade", "downgrade",
)

private fun plain(text: String) = text.trim().lowercase()
private fun cancels(label: String) = plain(label).let { said -> listOf("취소", "해지", "원하지 않음", "cancel", "don't want").any { it in said } }

/** 어떤 순서에도 넣지 않는 단추. ‘정기 결제 취소’의 ‘결제’는 그 단추가 해지하는 것이므로 세지 않는다. */
fun offLimits(label: String): Boolean {
    val said = plain(label).let { if (cancels(it)) it.replace("정기 결제", "") else it }
    return said.isBlank() || forbidden.any { it in said }
}

/** 누를 단추 하나. */
class CancelStep internal constructor(
    /** 공식 도움말에 적힌 이름. 하나와 똑같을 때만 누른다. 비어 있으면 목록에서 그 구독의 이름을 누른다. */
    val labels: List<String> = emptyList(),
    /** 이 단추가 나오기 전에 사용자가 할 일. 도움말에 이름이 없거나 LEAP이 누르면 안 되는 것이다. */
    val yours: String? = null,
) {
    init { require(labels.none(::offLimits)) { "순서에 넣을 수 없는 단추예요: $labels" } }
}

/** 구독 하나를 해지하는 순서. 앱에 든 [cancelScripts]뿐이고, 만드는 곳은 이 모듈 밖에 없다. */
class CancelScript internal constructor(
    val id: String,
    val title: String,
    /** 누를 앱. 웹에서 해지하는 곳이면 null이고 [addressBars]의 브라우저를 쓴다. */
    val app: String? = null,
    /** 웹이면 주소창에 있어야 하는 공식 호스트. */
    val host: String? = null,
    /** 여는 주소. null이면 앱을 처음 화면부터 연다. */
    val url: String? = null,
    val steps: List<CancelStep>,
    /** 해지됐을 때만 보이는 글. 공식 안내에 없으면 비워 두고, 그때는 해지됐다고 말하지 않는다. */
    val done: List<String> = emptyList(),
    /** 로그인하는 사이트. 여기서는 화면을 읽지 않고 기다린다. */
    val signIn: Set<String> = emptySet(),
    /** 화면에 나오는 구독의 이름. 비어 있으면 사용자가 고른 구독의 이름을 쓴다. */
    val names: List<String> = emptyList(),
    /** 고르기 전에 알아야 할 것. */
    val note: String? = null,
    /** 실제 휴대폰에서 마지막 화면과 완료 글까지 본 순서만 참이다. 거짓이면 마지막 단추 앞에서 묻는다. */
    val checked: Boolean = false,
) {
    val apps get() = app?.let(::setOf) ?: addressBars.keys

    init {
        require((app == null) != (host == null)) { "앱과 웹 가운데 하나만 써요: $id" }
        require(host == null || url != null && hostOf(url) == host) { "공식 사이트가 아닌 주소예요: $id" }
        require(steps.isNotEmpty() && steps.last().labels.any(::cancels)) { "마지막은 해지하는 단추여야 해요: $id" }
        require(!checked || done.isNotEmpty()) { "완료 글을 보지 않은 순서예요: $id" }
    }
}

/** 화면에 보이는 글 하나의 사본. 판단하는 동안만 쓰고 어디에도 남기지 않는다. */
data class ScreenNode(
    val text: String?,
    val description: String? = null,
    /** 이 글을 누르면 눌리는 단추의 번호. 글과 단추가 따로 있어도 같은 단추면 번호가 같다. 누를 수 없으면 null이다. */
    val button: Int? = null,
    val enabled: Boolean = true,
    val password: Boolean = false,
    /** 고르는 칸이면 골랐는지. 고르는 칸이 아니면 null이다. */
    val picked: Boolean? = null,
) {
    internal val said get() = listOfNotNull(text, description).map(::plain)
}

/** 지금 화면의 사본. */
class Screen(
    val app: String,
    /** 브라우저 주소창의 글. 읽지 못했으면 null이다. */
    val address: String? = null,
    val nodes: List<ScreenNode> = emptyList(),
    /** 아래로 더 내릴 수 있다. */
    val more: Boolean = false,
)

/** 다음에 할 일. */
sealed interface CancelMove {
    data class Press(val button: Int) : CancelMove
    data object Wait : CancelMove
    data object Scroll : CancelMove
    data object SignIn : CancelMove
    /** 사용자가 직접 해야 이어진다. */
    data class Yours(val what: String) : CancelMove
    /** 마지막 단추를 눌러도 되는지 묻는다. [label]은 화면에 있는 그 단추의 이름이다. */
    data class Ask(val button: Int, val label: String) : CancelMove
    data class Stop(val reason: String) : CancelMove
    data class Done(val seen: String) : CancelMove
}

private fun hostOf(address: String) = plain(address).takeUnless { it.startsWith("http://") }?.removePrefix("https://")
    ?.substringBefore('/')?.substringBefore('?')?.substringBefore('#')

/**
 * 카드에서 고른 해지 하나의 일감. 화면의 사본을 보고 다음에 할 일을 정한다. 한 번 끝나면 다시 쓸 수 없다.
 * 순서와 이름은 만들 때 정해지고 뒤에 바꿀 길이 없다.
 */
class CancelRun internal constructor(val script: CancelScript, private val names: List<String>, now: Long) {
    private var at = 0
    private var begun = now
    private var stepped = now
    private var signing: Long? = null
    private var allowed = false
    /** 내리기 전에 이 화면에서 구독의 이름을 보았는지. 이름은 맨 위에, 해지하는 단추는 아래에 있는 화면이 많다. */
    private var above = false
    private var scrolled = false
    /** 순서에 적은 앱이 한 번이라도 앞에 나왔는지. */
    private var opened = false
    private var end: CancelMove? = null
    /** 한 번 누른 단추는 글이 바뀌기 전에는 다시 누르지 않는다. 이름이 같은 다음 단추와 헷갈리지 않게 한다. */
    private val used = mutableSetOf<Pair<Int, String>>()
    /** 누른 화면마다 이미 있던 글. 그 뒤에 새로 나온 글만 끼어든 제안이나 완료로 본다. */
    private val seen = mutableSetOf<String>()

    /** 누를 단추와 사용자가 할 일을 차례로 적은 글. */
    val plan: List<String> get() = buildList {
        for (step in script.steps) {
            step.yours?.let(::add)
            val button = if (step.labels.isEmpty()) "구독 목록에서 ‘${names.first()}’ 항목을" else "‘${step.labels.first()}’ 버튼을"
            add(if (step === script.steps.last()) "마지막으로 $button 눌러요." else "$button 눌러요.")
        }
        if (script.done.isEmpty()) add("해지됐는지는 화면에서 직접 확인해 주세요.")
        if (!script.checked) add("아직 시험 중이에요. 마지막 버튼은 누르기 전에 한 번 더 물어요.")
        script.note?.let(::add)
    }

    val count get() = script.steps.size
    /** 몇 번째 단추를 찾고 있는지. 다 눌렀으면 마지막 번호다. */
    val number get() = (at + 1).coerceAtMost(count)
    val doing: String get() {
        val step = script.steps.getOrNull(at) ?: return "해지됐는지 확인하고 있어요"
        return if (step.labels.isEmpty()) "목록에서 ‘${names.first()}’ 항목을 찾고 있어요" else "‘${step.labels.first()}’ 버튼을 찾고 있어요"
    }

    /** 이 화면의 글을 읽어도 되는지. 순서에 적은 앱과 공식 사이트 밖에서는 읽지 않는다. */
    fun reads(app: String, address: String?) = app in script.apps && (script.host == null || address?.let(::hostOf) == script.host)

    fun next(screen: Screen, now: Long): CancelMove {
        end?.let { return it }
        return decide(screen, now).also {
            if (it is CancelMove.Stop || it is CancelMove.Done) end = it
            if (it == CancelMove.Scroll) scrolled = true
        }
    }

    private fun decide(screen: Screen, now: Long): CancelMove {
        val here = reads(screen.app, screen.address)
        if (screen.app in script.apps) opened = true
        val nodes = if (here) screen.nodes else emptyList()
        val locked = nodes.any { it.password }
        val step = script.steps.getOrNull(at)
        val found = if (locked || step == null) emptyList() else buttons(nodes, step.labels.ifEmpty { names }).filter { it.enabled }.distinctBy { it.button }

        if (locked || screen.app in script.apps && screen.address?.let(::hostOf) in script.signIn) signing = signing ?: now
        signing?.let { since ->
            if (locked || !here) stepped = now
            // 비밀번호 다음에 인증번호를 묻는 화면도 있다. 찾던 단추가 보일 때까지는 로그인하는 중으로 본다.
            if (locked || !here || found.isEmpty() && step != null && step.yours == null) return when {
                now - since >= SIGN_IN_MILLIS -> CancelMove.Stop("로그인을 5분 동안 기다리다 멈췄어요.")
                screen.more && now - stepped >= SETTLE_MILLIS -> CancelMove.Scroll
                else -> CancelMove.SignIn
            }
            begun += now - since
            stepped = now
            signing = null
        }
        if (now - begun >= TOTAL_MILLIS) return CancelMove.Stop("3분이 지나 멈췄어요.")

        val named = nodes.any { node -> node.said.any { said -> names.any { plain(it) in said } } }
        // 내리지 않았는데 이름이 사라졌으면 다른 화면이다.
        if (named) { above = true; scrolled = false } else if (!scrolled || !here) above = false
        if (step == null) script.done.find { text -> nodes.any { plain(text) in it.said && plain(text) !in seen } }?.let { if (named) return CancelMove.Done(it) }
        if (script.steps.take(at).any { it.labels.any(::cancels) } && nodes.any { node -> node.said.any { said -> said !in seen && temptations.any { it in said } } })
            return CancelMove.Stop("할인이나 일시중지를 권하는 화면이 나와 멈췄어요. 받아들이면 해지되지 않아요.")
        if (step == null) {
            return if (script.done.isEmpty() || now - stepped >= STEP_MILLIS) CancelMove.Stop("마지막 버튼까지 눌렀지만 해지됐다는 글은 확인하지 못했어요. 해지 화면에서 확인해 주세요.")
            else CancelMove.Wait
        }

        // 바로 다음이 마지막이고 이름이 같으면, 사용자가 이 단추를 먼저 눌러 이미 마지막 화면일 수 있다.
        val closing = script.steps.last().labels.takeIf { at >= script.steps.lastIndex - 1 }?.find { label -> found.any { plain(label) in it.said } }
        // 목록에서 고르는 곳에서는 엉뚱한 구독이 열릴 수 있어 해지하는 단추마다 이름을 본다.
        val sure = named || above || closing == null && !(script.names.isEmpty() && step.labels.any(::cancels))
        if (found.size > 1) return CancelMove.Stop("같은 이름이 여러 개라 누르지 않았어요.")
        val picks = nodes.mapNotNull { it.picked }
        val button = found.singleOrNull()?.button
        if (button != null && (step.yours == null || picks.isEmpty() || true in picks) && sure) {
            if (closing != null && !script.checked && !allowed) {
                // 사용자가 생각하는 동안에는 단계의 시간이 가지 않는다. 전체 시간은 간다.
                stepped = now
                return CancelMove.Ask(button, closing)
            }
            return if (now - stepped >= STEP_MILLIS) CancelMove.Stop("버튼이 눌리지 않아 멈췄어요.") else CancelMove.Press(button)
        }
        // 사용자가 이 단추를 먼저 눌렀으면 다음 단추가 보인다. 그대로 두면 이름이 같은 마지막 단추를 이 단추로 알고 묻지 않은 채 누른다.
        val ahead = step.yours != null || step.labels == script.steps.last().labels
        if (ahead && found.isEmpty() && script.steps.getOrNull(at + 1)?.let { buttons(nodes, it.labels).isNotEmpty() } == true) {
            at++
            above = false
            scrolled = false
            return decide(screen, now)
        }
        if (step.yours != null && (found.isEmpty() || false in picks && true !in picks)) {
            stepped = now
            return CancelMove.Yours(step.yours)
        }
        if (now - stepped >= STEP_MILLIS) return CancelMove.Stop(when {
            !opened -> "해지 화면이 열리지 않아 멈췄어요."
            screen.app !in script.apps -> "다른 앱이 앞에 있어 멈췄어요."
            !here -> "공식 사이트인지 확인하지 못해 멈췄어요."
            found.isNotEmpty() -> "해지 화면에 ‘${names.first()}’ 이름이 없어 누르지 않았어요."
            step.labels.isEmpty() -> "구독 목록에 ‘${names.first()}’ 이름이 없어 멈췄어요."
            else -> "‘${step.labels.first()}’ 버튼이 보이지 않아 멈췄어요."
        })
        return if (found.isEmpty() && screen.more && now - stepped >= SETTLE_MILLIS) CancelMove.Scroll else CancelMove.Wait
    }

    /** 글이 똑같고 아직 누르지 않은 단추. 꺼져 있는 것도 있다. */
    private fun buttons(nodes: List<ScreenNode>, labels: List<String>): List<ScreenNode> {
        val wanted = labels.map(::plain)
        return nodes.filter { node -> node.button != null && node.said.any { it in wanted && node.button to it !in used } }
    }

    /** 단추가 실제로 눌렸다. */
    fun pressed(button: Int, screen: Screen, now: Long) {
        for (node in screen.nodes) {
            seen += node.said
            if (node.button == button) for (said in node.said) used += button to said
        }
        at++
        stepped = now
        allowed = false
        above = false
        scrolled = false
    }

    /** 사용자가 화면 위에서 물은 단추를 눌러도 된다고 했다. 그 단추 하나에만 쓴다. */
    fun allow(now: Long) {
        allowed = true
        stepped = now
    }
}

/** Google Play의 목록에는 서비스의 이름이 영어나 한국어로 나온다. 누르면 안 되는 말이 든 이름과 어디에나 있는 한 글자는 쓰지 않는다. */
private fun CancelOffer.names(): List<String> {
    val service = subscriptionServices.find { it.id == serviceId }
    return (listOf(name) + listOfNotNull(service?.name) + service?.aliases.orEmpty()).filter { it.trim().length > 1 && !offLimits(it) }.distinctBy(::plain)
}

/** 이 구독을 해지하는 일감. 결제한 곳을 모르거나 순서가 없으면 null이다. */
fun cancelRun(offer: CancelOffer, now: Long): CancelRun? {
    val script = when (offer.channel) {
        BillingChannel.GOOGLE_PLAY -> cancelScripts.single { it.id == GOOGLE_PLAY }
        BillingChannel.WEB -> cancelScripts.find { it.id == offer.serviceId || plain(offer.name) in it.names.map(::plain) }
        else -> null
    } ?: return null
    // 단추의 글에 든 이름은 어느 화면에나 있어 그 구독이 맞는지 가릴 수 없다.
    val names = script.names.ifEmpty { offer.names().filter { name -> script.steps.none { step -> step.labels.any { plain(name) in plain(it) } } } }
    return if (names.isEmpty()) null else CancelRun(script, names, now)
}
