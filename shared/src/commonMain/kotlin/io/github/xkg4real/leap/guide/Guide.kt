package io.github.xkg4real.leap.guide

import io.github.xkg4real.leap.assistant.CHARGE_EXAMPLE

/** 아래 메뉴의 다섯 탭. 차례는 두 앱의 메뉴와 같다. */
enum class GuideTab { TODAY, SPACES, ASSISTANT, GOALS, MORE }

/** 누를 곳 하나와 누르면 생기는 일. [press]는 화면에 적힌 이름 그대로이고, [result]를 이어 읽으면 한 문장이 된다. */
data class GuideTip(val press: String, val result: String) {
    /** 화면 읽기로 들려줄 문장. */
    val sentence get() = press + result
}

/** 처음 안내의 카드 한 장. 보고 있는 탭의 것을 보여 준다. */
class GuideStep(val tab: GuideTab, val title: String, val tips: List<GuideTip>, val note: String? = null) {
    /** 테두리를 둘러 알려 줄 단추의 이름. */
    val presses get() = tips.map { it.press }.toSet()

    /** 숨겨서 화면에 없는 것은 누르라고 하지 않는다. */
    fun without(hidden: Set<String>) =
        if (tips.none { it.press in hidden }) this else GuideStep(tab, title, tips.filterNot { it.press in hidden }, note)
}

/**
 * 앱을 처음 연 사람에게 실제 화면 위에서 보여 주는 안내. 두 앱이 같은 말을 쓴다.
 * 누르라고 하는 것은 기록이 하나도 없는 화면에서 밀지 않아도 보이는 단추뿐이다.
 */
object Guide {
    /** LEAP AI의 입력란을 부르는 말. 화면 읽기로 들리는 이름과 같다. */
    const val ASK_FIELD = "질문 입력란"

    val steps = listOf(
        GuideStep(GuideTab.TODAY, "구독과 고정비를 적어 보세요", listOf(
            GuideTip("정기지출 추가", "를 누르면 서비스를 고르거나 결제 문자를 붙여 넣을 수 있어요."),
            GuideTip("해지 방법 찾기", "를 누르고 서비스와 결제한 곳을 고르면 해지 순서가 나와요."),
        ), "가입 없이 바로 쓸 수 있어요. 기록은 이 휴대폰에만 저장돼요."),
        GuideStep(GuideTab.SPACES, "돈을 종류별로 모아 봐요", listOf(
            GuideTip("정기지출", "을 누르면 이번 달에 나갈 구독과 고정비가 나와요."),
            GuideTip("자산", "을 누르면 통장과 대출을 적고 순자산을 볼 수 있어요."),
        )),
        GuideStep(GuideTab.ASSISTANT, "말로 묻고 기록해요", listOf(
            GuideTip(CHARGE_EXAMPLE, "을 누르면 질문 입력란에 들어가요. 고쳐서 보내면 확인한 뒤 기록해요."),
            GuideTip(ASK_FIELD, "에 ‘넷플릭스 해지 방법 알려줘’처럼 물어도 돼요."),
        )),
        GuideStep(GuideTab.GOALS, "목표와 확인할 날을 정해요", listOf(
            GuideTip("목표 만들기", "를 누르면 모을 금액이나 지출 상한을 정할 수 있어요."),
            GuideTip("점검 일정", "을 누르면 다시 확인할 날짜를 정해 둘 수 있어요."),
        )),
        GuideStep(GuideTab.MORE, "막히면 여기를 보세요", listOf(
            GuideTip("사용법", "을 누르면 하고 싶은 일마다 누를 곳이 나와요."),
            GuideTip("체험 시나리오", "를 누르면 지어낸 기록으로 앱을 둘러볼 수 있어요."),
        ), "휴대폰을 바꾸기 전에는 ‘데이터 관리’에서 백업해 주세요."),
    )

    /** 첫 기록을 적은 뒤의 오늘 화면. 이미 한 일을 다시 권하지 않고, 적은 것이 보이게 짧게 말한다. 단추는 내려야 보여서 테두리를 두르지 않는다. */
    private val written = GuideStep(GuideTab.TODAY, "적은 내용을 여기에서 확인해요", emptyList(),
        "다가올 날짜도 함께 나와요. 더 적으려면 아래로 내려 ‘정기지출 추가’를 누르세요.")

    fun step(tab: GuideTab) = steps[tab.ordinal]
    /** [recorded]는 오늘 화면에 적은 내용이 먼저 나와서 첫 화면의 단추가 아래로 밀렸는지다. */
    fun step(tab: GuideTab, recorded: Boolean) = if (recorded && tab == GuideTab.TODAY) written else step(tab)

    /** 사용법의 목록. [automatic]은 결제 알림을 스스로 읽을 수 있는 안드로이드에서만 참이다. */
    fun manual(automatic: Boolean) = listOf(
        ManualGroup("기록하기", listOfNotNull(
            ManualItem(ManualPlace.EXPENSE, "구독과 고정비 적기", "오늘 → 정기지출 추가"),
            ManualItem(ManualPlace.PASTE, "결제 문자로 적기", "오늘 → 정기지출 추가 → 결제 문구 붙여 넣기"),
            ManualItem(ManualPlace.DETECTION, "결제 알림에서 자동으로 찾기", "내 정보 → 결제 자동 감지").takeIf { automatic },
            ManualItem(ManualPlace.BANK, "월급과 정기이체 적기", "공간 → 입출금"),
            ManualItem(ManualPlace.ASSET, "통장과 대출 적기", "공간 → 자산"),
        )),
        ManualGroup("확인하기", listOf(
            ManualItem(ManualPlace.MONTH, "이번 달 나갈 돈 보기", "공간 → 정기지출 → 이번 달 정기지출"),
            ManualItem(ManualPlace.ASSISTANT, "말로 묻고 기록하기", "LEAP AI"),
            ManualItem(ManualPlace.REMINDERS, "결제일에 알림 받기", "공간 → 정기지출 → 이번 달 정기지출 → 항목마다 알림 켜기"),
        )),
        ManualGroup("해지하기", listOf(
            ManualItem(ManualPlace.CANCEL, "해지 방법 찾기", "오늘 → 해지 방법 찾기"),
            ManualItem(ManualPlace.RECORDS, "해지한 뒤 또 결제됐는지 보기", "공간 → 구독 → 해지 진행"),
        )),
        ManualGroup("계획하고 보관하기", listOf(
            ManualItem(ManualPlace.GOAL, "목표 세우기", "목표 → 목표 만들기"),
            ManualItem(ManualPlace.DATA, "백업하고 되살리기", "내 정보 → 데이터 관리"),
        )),
    )
}

/** 사용법에서 누르면 여는 화면. */
enum class ManualPlace { EXPENSE, PASTE, DETECTION, BANK, ASSET, MONTH, ASSISTANT, REMINDERS, CANCEL, RECORDS, GOAL, DATA }

/** 하고 싶은 일 하나. [path]는 그 화면까지 누를 곳을 차례로 적은 말이다. */
data class ManualItem(val place: ManualPlace, val title: String, val path: String)

class ManualGroup(val title: String, val items: List<ManualItem>)

/**
 * 처음 안내를 어디까지 봤는지. 기기에는 [saved] 한 줄만 남긴다.
 * 기록이 없는지는 [opened]에서 한 번만 본다. 안내대로 첫 지출을 적었다고 안내가 끝나면 안 된다.
 */
class GuideProgress private constructor(val showing: Boolean, private val seen: Set<GuideTab>) {
    val saved get() = if (showing) seen.sorted().joinToString(",") { it.name } else DONE

    /** 탭을 열어 그 카드를 봤다. */
    fun visited(tab: GuideTab) = if (!showing || tab in seen) this else GuideProgress(true, seen + tab)

    /** 아직 보지 않은 첫 탭. 다 봤으면 null이고 카드의 단추는 `시작하기`가 된다. */
    fun next(tab: GuideTab) = GuideTab.entries.firstOrNull { it != tab && it !in seen }

    /** 다섯 탭 가운데 몇 곳을 봤는지. 지금 보는 [tab]을 넣어 센다. */
    fun count(tab: GuideTab) = (seen + tab).size

    override fun equals(other: Any?) = other is GuideProgress && other.saved == saved
    override fun hashCode() = saved.hashCode()

    companion object {
        private const val DONE = "DONE"
        /** 끝까지 봤거나 건너뛰었거나, 안내가 필요 없는 사람. */
        val done = GuideProgress(false, emptySet())
        /** 처음부터 보여 준다. 기록이 있어도 `처음 안내 다시 보기`를 누르면 시작한다. */
        val started = GuideProgress(true, emptySet())

        /** 앱을 열고 기록을 읽은 뒤의 상태. [saved]는 지난번에 남긴 값이고, 앱을 처음 열었으면 null이다. */
        fun opened(saved: String?, hasRecords: Boolean) = when (saved) {
            null -> if (hasRecords) done else started
            DONE -> done
            else -> GuideProgress(true, saved.split(',').mapNotNull { name -> GuideTab.entries.find { it.name == name } }.toSet())
        }
    }
}
