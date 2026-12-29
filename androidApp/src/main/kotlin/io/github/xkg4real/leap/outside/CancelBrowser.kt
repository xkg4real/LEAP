package io.github.xkg4real.leap.outside

import androidx.compose.runtime.Composable
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.cancel.CancelOffer

/** 그 사이트의 약관이 비서가 대신 누르는 것을 막는지. */
internal enum class SiteRule { ALLOWED, BANNED, UNKNOWN }

/** LEAP 안의 브라우저에서 비서가 화면을 보고 해지까지 진행하는 기능. 체험판의 Application만 구현한다. */
internal interface CancelBrowser {
    /** 이 구독을 해지할 곳. 약관을 확인하지 못했거나 막는 곳, 화면을 따로 읽지 못하는 웹 엔진이면 null이고 해지 화면을 열어 주기만 한다. */
    fun site(offer: CancelOffer): CancelSite?
    /** 앱이 모르는 구독은 사용자가 결제한 사이트의 주소를 알려 주면 확인한다. */
    fun rule(host: String): SiteRule
    /** 비서가 연결돼 있고 해지 화면을 보내는 데 따로 동의했는지. 화면이 읽으면 바뀔 때 다시 그린다. */
    val ready: Boolean
    @Composable fun ConsentScreen(done: () -> Unit)
    /** 전체 화면 브라우저. 끝나면 [finished]를 한 번 부른다. */
    @Composable fun BrowserScreen(offer: CancelOffer, site: CancelSite, finished: (BrowseEnd) -> Unit)
}
