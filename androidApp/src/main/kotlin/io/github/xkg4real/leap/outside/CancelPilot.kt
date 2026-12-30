package io.github.xkg4real.leap.outside

import androidx.compose.runtime.Composable
import io.github.xkg4real.leap.cancel.CancelOffer

/** 해지 버튼을 대신 누르는 일이 어디까지 갔는지. */
internal sealed interface PilotState {
    /** 누르는 중. [what]은 앱이 쓴 한 줄이다. */
    data class Running(val what: String) : PilotState
    /** 해지됐다는 글을 화면에서 확인했다. */
    data class Done(val seen: String) : PilotState
    /** 순서와 다른 화면이 나왔거나 사용자가 멈췄다. 나머지는 사용자가 직접 한다. */
    data class Stopped(val reason: String) : PilotState
}

/**
 * 정해 둔 순서대로 해지 버튼까지 누르는 기능. 체험판의 Application만 구현한다.
 * 사용자가 카드에서 ‘해지하기’를 고른 바로 그 구독 하나에만 쓴다.
 */
internal interface CancelPilot {
    /** 이 구독에 쓸 순서가 있으면 누를 버튼을 차례로 적은 글. 없으면 null이고 화면을 열어 주기만 한다. */
    fun plan(offer: CancelOffer): List<String>?
    /** 따로 받는 동의와 접근성 권한이 모두 있는지. 화면이 읽으면 바뀔 때 다시 그린다. */
    val ready: Boolean
    /** 하고 있거나 방금 끝난 일. */
    val state: PilotState?
    /** [ready]일 때만 시작한다. 시작하지 못하면 false다. */
    fun start(offer: CancelOffer): Boolean
    fun stop()
    /** 결과를 보았다. */
    fun clear()
    /** 무엇을 보고 무엇을 누르는지 알리고 동의를 받는 화면. */
    @Composable fun ConsentScreen(done: () -> Unit)
}

/** 해지 버튼을 대신 누를 수 있는 앱의 Application. */
internal interface CancelPilotHost {
    val pilot: CancelPilot
}
