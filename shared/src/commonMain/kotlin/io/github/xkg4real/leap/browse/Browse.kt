package io.github.xkg4real.leap.browse

import io.github.xkg4real.leap.date.LocalDate

enum class PageRole { HEADING, TEXT, BUTTON, LINK, CHECK, RADIO, OPTION, /** 글을 적는 칸. 적힌 값은 읽지 않는다. */ FIELD, PASSWORD, /** 안을 읽지 못하는 다른 사이트의 틀. */ FRAME }

/** 화면에 보이는 것 하나. [ref]는 이번 화면에서만 쓰는 번호다. */
data class PageItem(val ref: Int, val role: PageRole, val text: String, val enabled: Boolean = true, val checked: Boolean? = null)

/** 브라우저가 뽑은 화면의 사본. 눈에 보이는 것만 있고 입력한 값과 숨긴 글은 없다. */
class PageView(
    val url: String,
    val title: String,
    val items: List<PageItem>,
    /** 아래로 더 내릴 수 있는지. */
    val more: Boolean,
    /** 화면이 바뀌면 달라진다. 옛 화면의 번호로 누르지 않게 한다. */
    val version: Int,
)

/** LEAP 안의 브라우저. 이 뒤에만 안드로이드의 웹 화면이 있다. */
interface PageDriver {
    /** 화면이 가라앉기를 기다렸다가 사본을 뜬다. */
    suspend fun look(): PageView
    /** 화면이 [version]에서 바뀌었거나 누를 수 없으면 false다. */
    suspend fun press(ref: Int, version: Int): Boolean
    suspend fun scroll(down: Boolean): Boolean
    suspend fun back(): Boolean
}

/** 사용자가 직접 해야 하는 일. */
enum class HandOver { LOGIN, /** 본인인증, 사람 확인, 추가 인증. */ VERIFY, /** 할인이나 일시중지처럼 골라야 하는 것. */ CHOICE, /** 비서가 길을 찾지 못했다. */ LOST }

/** 해지 단추를 누르기 전에 보여 줄 것. 화면에서 읽은 글이고, 읽지 못한 것은 null이다. */
data class Approval(
    val service: String, val button: String, val plan: String?, val ends: String?,
    /** 위약금, 환불 불가, 자료 삭제처럼 화면이 알리는 주의할 점. */
    val warnings: List<String>,
)

/** 사용자에게 묻는 자리. 비서가 말로 묻는 것이 아니라 앱의 코드가 부르고 앱의 화면이 답을 받는다. */
interface CancelDesk {
    /** 앱이 쓴 한 줄. */
    fun doing(what: String)
    /** 사용자가 브라우저를 넘겨받는다. 이어서 맡기면 true, 그만두면 false다. [note]는 화면에서 읽은 짧은 글이다. */
    suspend fun handOver(why: HandOver, note: String?): Boolean
    suspend fun approve(ask: Approval): Boolean
}

/** 해지할 곳. 약관이 자동 조작을 금지하지 않는 것을 확인한 곳에만 만든다. */
data class CancelSite(
    /** 비서가 움직일 수 있는 도메인. "example.com"이면 그 아래 주소까지다. */
    val domain: String,
    val start: String,
    /** 도움말에서 확인한 순서. 비서가 참고만 한다. */
    val hint: String? = null,
)

sealed interface BrowseEnd {
    /** 해지됐다는 글을 화면에서 보았다. */
    data class Cancelled(val seen: String, val until: LocalDate?) : BrowseEnd
    /** 이미 해지돼 있었다. */
    data class Already(val seen: String, val until: LocalDate?) : BrowseEnd
    /** 해지 단추를 누르기 전에 물었더니 누르지 않기로 했다. */
    data object Declined : BrowseEnd
    /** 끝까지 가지 못했다. 화면을 그대로 두고 사용자가 이어서 할 수 있게 한다. */
    data class Stopped(val reason: String) : BrowseEnd
}
