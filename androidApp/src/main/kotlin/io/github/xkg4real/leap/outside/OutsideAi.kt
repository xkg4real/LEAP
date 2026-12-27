package io.github.xkg4real.leap.outside

import androidx.compose.runtime.Composable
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
}

/** 연결 화면에서 갈 수 있는 곳. 저장한 기록이나 대화를 넘길 자리는 두지 않는다. */
internal class KeyLinks(
    val ask: () -> Unit, val example: () -> Unit, val sent: () -> Unit, val exam: () -> Unit,
    /** 연결 화면이 맨 위에 있다. 떠나는 동안에는 뒤로 가기를 가로채지 않는다. */
    val showing: () -> Boolean,
)

/** 사용자의 API 키로 AI 회사에 바로 보내는 앱의 Application만 구현한다. 지금은 체험판뿐이다. */
internal interface OwnKeyAi : OutsideAi {
    @Composable fun ConnectScreen(links: KeyLinks)
    /** 앱에 든 시험 문제로 채점하는 화면. */
    @Composable fun ExamScreen()
    /** 보관한 키까지 지운다. 모든 기록을 지울 때 부른다. */
    fun eraseKey()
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
        } ?: return RouteResult.Failed("전송 기록을 남기지 못해 문장을 보내지 않았어요. 개인정보 보호의 ‘외부 AI에 보낸 문장’을 확인해 주세요.")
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
