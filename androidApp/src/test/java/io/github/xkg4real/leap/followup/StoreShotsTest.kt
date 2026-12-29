package io.github.xkg4real.leap.followup

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * 스토어에 올릴 화면을 실제 앱 화면으로 만든다 (docs/store-listing.md). 결과는 build/store-shots에 남는다.
 * 이름과 금액은 모두 지어낸 값이다. 다른 회사의 상표를 쓰지 않도록 서비스 이름도 일반 명칭으로 적는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreShotsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val month = YearMonth.parse("$today".take(7))

    /** 이번 달과 지난달 같은 날까지의 결제. 달의 어느 날에 만들어도 두 달을 모두 채운다. */
    private fun bought(id: String, name: String, amount: Long, back: Int, date: LocalDate = today): Payment {
        val day = date.withDayOfMonth((date.dayOfMonth - back).coerceAtLeast(1))
        return Payment("$id-$day", SHOP, amount, day.toEpochDay(), day.atTime(0, 1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), shop = name)
    }

    /** 목록에 있는 서비스는 상표가 보이므로 모두 직접 입력한 항목으로 만든다. */
    private fun own(id: String, name: String, amount: Long, day: Int, fixed: Boolean = false, every: Int = 1, first: Long? = null, merchant: String = "") =
        Expense(id, name, amount, day, fixed, service = CUSTOM_SERVICE, merchant = merchant, every = every, first = first)

    private fun worth(vararg values: Long) = values.reversed().mapIndexed { i, value -> month.minusMonths(i.toLong()) to value }.toMap()

    @get:Rule(order = -1)
    val test = TestName()

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clear() = listOf("follow-ups.v1", "detection.v1").forEach { File(context.noBackupFilesDir, it).delete() }

        override fun before() {
            clear()
            TestKeys.register()
            val day = today.toEpochDay()
            // 웹사이트의 소개 영상에는 가스레인지가 나온다. 영상과 앱 화면의 항목을 맞춘다.
            val site = test.methodName == "site"
            val bill = if (site) "도시가스" else "통신비"
            // 웹사이트는 월급에서 남는 돈을 항목별로 나누어 보여 준다. 월평균의 합이 867,950원이다 (web/README.md).
            val more = if (site) listOf(
                own("insurance", "보험료", 45_050, 15, fixed = true), own("mobile", "휴대폰 요금", 59_000, 20, fixed = true),
                own("upkeep", "관리비", 72_000, 25, fixed = true),
            ) else emptyList()
            val saving = BankPlan("save", BankKind.SAVINGS, "여행 적금", 300_000, 25)
            FollowUpStore.write(context, Ledger(
                emptyList(),
                listOf(
                    own("video", "영상 구독", 13_500, 1, merchant = "한빛영상"), own("music", "음악 구독", 10_900, 12),
                    own("cloud", "클라우드 저장", if (site) 30_000 else 29_000, 18, every = 12, first = month.plusMonths(1).atDay(18).toEpochDay()),
                    own("rent", "월세", 550_000, 1, fixed = true, merchant = "행복부동산"), own("phone", bill, 55_000, 28, fixed = true),
                    own("gym", "헬스장", 60_000, 27, fixed = true),
                ) + more,
                bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_100_000, 25), saving),
                goals = listOf(
                    Goal("trip", "가족 여행", GoalKind.SAVINGS, 3_000_000, month.minusMonths(5), month.plusMonths(6), setOf("save"),
                        (1L..5L).associate { month.minusMonths(it) to 300_000L }),
                    Goal("cap", "정기지출 줄이기", GoalKind.EXPENSE_CAP, if (site) 900_000 else 750_000, month),
                ),
                holdings = listOf(
                    Holding("1", AssetKind.DEPOSIT, "정기예금", worth(10_000_000, 10_000_000, 10_000_000, 10_000_000, 10_000_000, 10_000_000), day, day + 20, true),
                    Holding("2", AssetKind.SAVINGS, "여행 적금", worth(300_000, 600_000, 900_000, 1_200_000, 1_500_000, 1_800_000), day, day + 180),
                    Holding("3", AssetKind.CMA, "비상금 CMA", worth(2_300_000, 2_100_000, 2_900_000, 3_400_000, 3_100_000, 3_600_000), day),
                    Holding("4", AssetKind.LOAN, "학자금 대출", worth(9_000_000, 8_700_000, 8_400_000, 8_100_000, 7_800_000, 7_500_000), day),
                ),
            ))
            val last = today.minusMonths(1)
            // 두 달 모두 1일에 빠져나간 정기지출.
            val monthly = listOf(today, last).flatMap { listOf(bought("v", "한빛영상", 13_500, 31, it), bought("r", "행복부동산", 550_000, 31, it)) }
            DetectionStore.update(context) {
                it.copy(includeShops = true, payments = monthly + listOf(
                    bought("a", "새봄마트", 48_200, 1), bought("b", "골목서점", 27_000, 2), bought("c", "새봄카페", 6_500, 0),
                    bought("d", "새봄마트", 63_400, 0), bought("e", "초록약국", 8_900, 3),
                    bought("a", "새봄마트", 71_300, 1, last), bought("b", "새봄카페", 5_800, 2, last), bought("c", "골목식당", 32_000, 0, last),
                    bought("d", "초록서점", 52_000, 31, last),
                ))
            }
        }

        override fun after() = try { clear() } finally { TestKeys.unregister() }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun open(page: Page, shown: String) {
        rule.runOnUiThread {
            val pages = ViewModelProvider(rule.activity)[Navigation::class.java]
            if (page.isTab) pages.select(page) else pages.push(page, "", null)
        }
        rule.waitUntil(8_000) { rule.onAllNodesWithText(shown, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun shots(folder: String, width: Int, height: Int) {
        val out = File("build/store-shots/$folder").apply { deleteRecursively(); mkdirs() }
        fun shot(name: String) {
            rule.waitForIdle()
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            assertEquals("Play가 받는 크기", width to height, image.width to image.height)
            // Play는 투명도가 없는 이미지만 받는다.
            assertTrue(File(out, "$name.png").outputStream().use {
                image.copy(Bitmap.Config.ARGB_8888, false).apply { setHasAlpha(false) }.compress(Bitmap.CompressFormat.PNG, 100, it)
            })
        }
        open(Page.HOME, "정기지출"); shot("1-today")
        open(Page.MONEY, "영상 구독"); shot("2-recurring")
        open(Page.COMPARE, "새봄마트"); shot("3-compare")
        open(Page.ASSISTANT, "LEAP AI")
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 정기지출 얼마야?")
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitUntil(8_000) { rule.onAllNodesWithText("원", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("4-ask")
        open(Page.GOALS, "가족 여행"); shot("5-goals")
        open(Page.SPACES, "자산")
        rule.onNode(hasText("자산") and hasClickAction()).performClick()
        shot("6-assets")
        open(Page.DATA, "백업 파일 만들기"); shot("7-data")
    }

    @Config(qualifiers = "ko-rKR-w360dp-h640dp-xxhdpi")
    @Test fun phone() = shots("phone", 1080, 1920)

    @Config(qualifiers = "ko-rKR-w810dp-h1440dp-xhdpi")
    @Test fun tablet() = shots("tablet", 1620, 2880)

    /** 웹사이트의 휴대폰 그림에 넣는 화면 (web/README.md). */
    @Config(qualifiers = "ko-rKR-w360dp-h780dp-xxhdpi")
    @Test fun site() = shots("site", 1080, 2340)

    // 태블릿에서는 가운데 열에만 배경 무늬가 있다. 열의 양 끝이 바깥 배경과 이어져야 한다.
    @Config(qualifiers = "ko-rKR-w1280dp-h720dp-mdpi")
    @Test fun theBackgroundHasNoSeamOnAWideScreen() {
        open(Page.HOME, "정기지출")
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        for (edge in listOf(340, 940)) for (y in 20 until image.height step 50) {
            val pair = listOf(image.getPixel(edge - 2, y), image.getPixel(edge + 1, y))
            for (part in listOf(Color::red, Color::green, Color::blue)) {
                assertTrue("x=$edge y=$y ${pair.map(Integer::toHexString)}", abs(part(pair[0]) - part(pair[1])) <= 2)
            }
        }
    }
}
