package io.github.xkg4real.leap.outside

import androidx.compose.runtime.Composable
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.Noticed
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.RouteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 문장을 밖으로 보낼 수 있는 앱의 Application만 구현한다. 인터넷 권한이 없는 앱에는 구현이 없다. */
internal interface OutsideAi {
    /** 아직 보낼 준비가 안 됐으면 null이고, 화면은 보내기를 제안하지 않는다. */
    val router: QuestionRouter?
    val sent: SentLog
    /** 기록을 보내는 데 동의한 동안에만 있다. 화면이 읽으면 바뀔 때 다시 그린다. */
    val secretary: Secretary? get() = null
    /** 전에 동의했지만 동의 화면의 글이 바뀌어 비서가 꺼져 있다. 다시 동의하거나 거둘 때까지 참이다. */
    val lapsed: Boolean get() = false
    /** 하루 한 번 먼저 살펴보기. 동의의 선택 항목을 켠 동안에만 있다. */
    val daily: DailyReview? get() = null
    /** 키 없이 동의만으로 비서를 켜고 거두는 화면. LEAP 서버를 거치는 앱에만 있고, 서버 주소를 넣고 빌드하지 않으면 없다. */
    val setup: SecretarySetup? get() = null
    /** 동의와 보관한 것까지 지운다. 모든 기록을 지울 때 부른다. */
    fun erase() = Unit
}

internal interface SecretarySetup {
    /** 알림에서 읽은 것도 보내는 앱인지. */
    val notices: Boolean
    @Composable fun Screen(links: SetupLinks)
}

/** 비서를 켜는 화면에서 갈 수 있는 곳. */
internal class SetupLinks(
    val ask: () -> Unit, val sent: () -> Unit, val policy: () -> Unit, val leave: () -> Unit,
    /** 이 화면이 맨 위에 있다. 떠나는 동안에는 뒤로 가기를 가로채지 않는다. */
    val showing: () -> Boolean,
)

/** 연결 화면에서 갈 수 있는 곳. 저장한 기록이나 대화를 넘길 자리는 두지 않는다. */
internal class KeyLinks(
    val ask: () -> Unit, val sent: () -> Unit,
    /** 연결 화면이 맨 위에 있다. 떠나는 동안에는 뒤로 가기를 가로채지 않는다. */
    val showing: () -> Boolean,
)

/** 그날 앱을 처음 열 때 비서가 먼저 살펴본 결과. 화면이 읽으면 바뀔 때 다시 그린다. */
internal interface DailyReview {
    /** 회사와 모델. 카드에 적는다. */
    val provider: String
    /** 오늘 살펴본 결과. 아직이거나 실패했으면 null이다. */
    val today: AgentOutcome.Reviewed?
    /** [today]를 살펴볼 때 알림에서 읽은 것. */
    val noticed: Noticed? get() = null
    /** 지금 살펴보는 중이면 하고 있는 일 한 줄. */
    val doing: String?
    /** 오늘 살펴보지 못한 까닭. */
    val problem: String?
    /** 오늘은 다시 살펴봐도 소용이 없다. */
    val over: Boolean get() = false
    /** 오늘 아직 부르지 않았고 부를 수 있으면 살펴본다. 하루에 한 번만 보낸다. */
    suspend fun open(book: AgentBook)
    /** ‘다시 살펴보기’를 눌렀을 때. */
    suspend fun again(book: AgentBook)
    /** 오늘 살펴본 글을 지운다. 감지 내역을 지울 때 부르고, 화면의 스레드가 아니어도 된다. 지우지 못하면 예외를 던진다. */
    fun forget()
}

/** 사용자의 API 키로 AI 회사에 바로 보내는 앱의 Application만 구현한다. 지금은 체험판뿐이다. */
internal interface OwnKeyAi : OutsideAi {
    @Composable fun ConnectScreen(links: KeyLinks)
    /** 보관한 키까지 지운다. 모든 기록을 지울 때 부른다. */
    fun eraseKey()
    override fun erase() = eraseKey()
}

/**
 * 보내기 전에 기기의 전송 기록부터 남긴다. 기록하지 못하면 보내지 않는다.
 * 답을 기다리다 화면을 닫거나 앱이 꺼져도 ‘답을 받지 못함’으로 남아, 나갔을 수 있는 문장이 기록에서 빠지지 않는다.
 */
internal class LoggedRouter(
    private val inner: QuestionRouter, private val sent: SentLog, private val now: () -> Long = System::currentTimeMillis,
) : QuestionRouter by inner {
    override suspend fun route(question: String) = logged(question) { inner.route(question) }
    /** 가린 문장을 보낸 그대로 남긴다. */
    override suspend fun record(masked: String) = logged(masked) { inner.record(masked) }

    private suspend fun logged(text: String, send: suspend () -> RouteResult): RouteResult {
        // 취소와 겹쳐도 기록은 끝까지 쓴다.
        val id = withContext(NonCancellable + Dispatchers.IO) {
            runCatching { sent.start(text, inner.provider, now()) }.getOrNull()
        } ?: return RouteResult.Failed("전송 기록을 남기지 못해 문장을 보내지 않았어요. 개인정보 보호의 ‘외부 AI에 보낸 내역’을 확인해 주세요.")
        val found = send()
        val result = when (found) {
            is RouteResult.Found, is RouteResult.Records -> SentResult.READ
            RouteResult.Limit -> SentResult.LIMIT
            else -> SentResult.UNKNOWN
        }
        withContext(NonCancellable + Dispatchers.IO) { runCatching { sent.finish(id, result) } }
        return found
    }
}
