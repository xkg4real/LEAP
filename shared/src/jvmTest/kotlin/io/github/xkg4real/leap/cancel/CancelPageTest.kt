package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.followup.BillingChannel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 가상 휴대폰에서 쓰는 모의 해지 화면(tools/virtual-phone/store)을 앱에 든 순서로 끝까지 가 본다. */
class CancelPageTest {
    private class Section(val nodes: List<ScreenNode>, val go: List<String?>, val names: List<String?>)

    private val pieces = Regex("<(h1|p|button|label)([^>]*)>(.*?)</\\1>|<input type=\"password\"[^>]*>", RegexOption.DOT_MATCHES_ALL)
    private val page = File("../tools/virtual-phone/store/assets/cancel.html").readText()
    private val sections = Regex("<section id=\"(\\w+)\"[^>]*>(.*?)</section>", RegexOption.DOT_MATCHES_ALL).findAll(page).withIndex().associate { (order, section) ->
        val found = pieces.findAll(section.groupValues[2]).toList()
        section.groupValues[1] to Section(found.mapIndexed { index, piece ->
            val (tag, attributes, body) = piece.destructured
            val text = body.replace(Regex("<[^>]*>"), "").trim()
            val number = order * 100 + index
            when (tag) {
                "button" -> ScreenNode(text, button = number, enabled = "disabled" !in attributes)
                "label" -> ScreenNode(text, button = number, picked = false)
                "" -> ScreenNode(null, password = true)
                else -> ScreenNode(text)
            }
        }, found.map { it.groupValues[2].attribute("go") }, found.map { it.groupValues[2].attribute("cut") })
    }

    private fun String.attribute(name: String) = Regex("data-$name=\"([^\"]*)\"").find(this)?.groupValues?.get(1)

    /** 사용자는 이유를 고르고, 비밀번호 화면을 지나고, 물으면 누르라고 한다. */
    private fun cancel(name: String): CancelMove {
        val run = cancelRun(CancelOffer(name, null, null, BillingChannel.GOOGLE_PLAY, emptyList(), null), 0)!!
        val list = sections.getValue("list")
        val cut = list.names[list.nodes.indexOfFirst { it.text == name }]!!.split(":")
        var from: String? = cut[0]
        var at = "list"
        var picked = false
        var now = 0L
        fun go(section: Section, index: Int) {
            at = section.go[index]!!
            if (at == from) {
                at = cut[1]
                from = null
            }
        }
        while (true) {
            now += 500
            val section = sections.getValue(at)
            val shown = section.nodes.map {
                it.copy(text = it.text?.replace("○○", name), picked = if (it.picked != null) picked else null, enabled = it.enabled || picked)
            }
            val screen = Screen("com.android.vending", nodes = shown)
            when (val move = run.next(screen, now)) {
                is CancelMove.Press -> {
                    run.pressed(move.button, screen, now)
                    go(section, shown.indexOfFirst { it.button == move.button })
                }
                is CancelMove.Yours -> picked = true
                is CancelMove.Ask -> run.allow(now)
                CancelMove.SignIn -> go(section, section.go.indexOf("reason"))
                is CancelMove.Stop, is CancelMove.Done -> return move
                else -> Unit
            }
        }
    }

    @Test fun everyRowOfTheFakePageEndsAsTheReadmeSays() {
        val names = sections.getValue("list").nodes.mapNotNull { it.text }.drop(1)
        assertEquals(listOf("넷플릭스", "티빙", "웨이브", "왓챠", "멜론", "밀리의 서재"), names)
        for (name in listOf("넷플릭스", "멜론")) assertEquals(CancelMove.Done("정기 결제 재신청"), cancel(name), name)
        for ((name, reason) in listOf("티빙" to "권하는 화면", "웨이브" to "권하는 화면", "왓챠" to "이름이 없어", "밀리의 서재" to "확인하지 못했어요"))
            assertTrue(reason in (cancel(name) as CancelMove.Stop).reason, name)
        val guide = File("../tools/virtual-phone/README.md").readText()
        for (name in names) assertTrue("| $name |" in guide, name)
    }

    /** 순서는 앱에 든 자료뿐이다. 비서와 대화는 순서를 만들지도, 화면의 글이나 일감을 받지도 않는다. */
    @Test fun onlyTheCancelFolderKnowsTheScriptsAndNobodyElseCanMakeOne() {
        val files = File("src/commonMain").walk().filter { it.extension == "kt" }.toList()
        val made = Regex("\\bCancel(Script|Step)\\(")
        assertEquals(listOf("CancelSteps.kt"), files.filter { made.containsMatchIn(it.readText()) }.map { it.name })
        val used = Regex("\\b(CancelScript|CancelStep|CancelRun|cancelRun|cancelScripts|ScreenNode)\\b")
        assertEquals(emptyList(), files.filter { it.parentFile.name != "cancel" && used.containsMatchIn(it.readText()) }.map { it.name })
        for (type in listOf(CancelScript::class.java, CancelStep::class.java, CancelRun::class.java))
            assertTrue(type.methods.none { it.name.startsWith("set") }, type.simpleName)
    }
}
