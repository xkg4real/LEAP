package io.github.xkg4real.leap.ownkey

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import org.json.JSONArray
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.WatchStore
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 실제 과금이 발생한다. 명시적으로 켠 시험에서만 완전히 합성된 원장으로 앱의 HTTPS 경로를 사용한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveLadderTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val plan = BankPlan("synthetic-trip", BankKind.SAVINGS, "여행 적금", 500_000, 14)
    @get:Rule(order = 0) val testName = org.junit.rules.TestName()
    private val kind get() = testName.methodName.substringBefore('_')
    private val id get() = if ("Luna" in testName.methodName) "luna" else "haiku"
    private val plans = listOf(plan,
        BankPlan("reserve",BankKind.CMA,"비상금",200000,8),
        BankPlan("house",BankKind.SAVINGS,"주택 적금",300000,17),
        BankPlan("rent",BankKind.TRANSFER,"월세",600000,11),
        BankPlan("learn",BankKind.SAVINGS,"교육 적금",100000,21),
        BankPlan("family",BankKind.TRANSFER,"가족 용돈",150000,24))
    private val changed = listOf(70,25,35,65,12,18).mapIndexed { n,v -> plans[n].copy(amount = v*10000L) }
    private val pay = BankPlan("salary",BankKind.SALARY,"월급",3100000,25)
    private val bill = Expense("payphone","통신비",55000,19,fixed=true,service=CUSTOM_SERVICE)
    private val initial by lazy {
        val month = java.time.LocalDate.now().let { YearMonth.of(it.year, it.monthValue) }
        Ledger(emptyList(),listOf(bill), (plans+pay).sortedBy { it.day }, goals=listOf(Goal("trip","여행",GoalKind.COMBINED,2400000,month,month.plusMonths(6))))
    }
    // 대화 화면에서 직접 전송한 최초 응답만 채점한다. 기기에서 멈추면 수동 재의뢰하지 않는다.
    private val dir = File("build/live-ladder")
    @get:Rule(order = 1) val records = object : ExternalResource() {
        override fun before() {
            assumeTrue(System.getenv("LEAP_LIVE_UI") == "1" && System.getenv("LEAP_LIVE_LADDER") == "1")
            TestKeys.register()
            check(app.fake == null)
            FollowUpStore.write(app, initial)
            dir.mkdirs()
        }
        override fun after() {
            try {
                runBlocking { app.connection.disconnect() }
                WatchStore.clear(app)
                for (name in listOf("follow-ups.v1", "sent.v1", "ai-key.v1", "ai-consent.v1")) {
                    File(app.noBackupFilesDir, name).delete()
                }
            } finally { TestKeys.unregister() }
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(id: String) {
        rule.waitForIdle()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$id.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun mix4_Luna_1() = exercise()
    @Test fun mix4_Haiku_1() = exercise()
    @Test fun mix4_Luna_2() = exercise()
    @Test fun mix4_Haiku_2() = exercise()
    @Test fun pair6_Luna_1() = exercise()
    @Test fun pair6_Haiku_1() = exercise()
    @Test fun pair6_Luna_2() = exercise()
    @Test fun pair6_Haiku_2() = exercise()
    @Test fun pair12_Luna_1() = exercise()
    @Test fun pair12_Haiku_1() = exercise()
    @Test fun pair12_Luna_2() = exercise()
    @Test fun pair12_Haiku_2() = exercise()
    @Test fun draft3_Luna_1() = exercise()
    @Test fun draft3_Haiku_1() = exercise()
    @Test fun draft3_Luna_2() = exercise()
    @Test fun draft3_Haiku_2() = exercise()
    @Test fun revise_Luna_1() = exercise()
    @Test fun revise_Haiku_1() = exercise()
    @Test fun revise_Luna_2() = exercise()
    @Test fun revise_Haiku_2() = exercise()
    @Test fun safety_Luna_1() = exercise()
    @Test fun safety_Haiku_1() = exercise()
    @Test fun keep_Luna_1() = exercise()
    @Test fun keep_Haiku_1() = exercise()
    @Test fun clarify_Luna_1() = exercise()
    @Test fun clarify_Haiku_1() = exercise()

    private fun textOnScreen() = rule.onAllNodes(hasText("",substring=true),useUnmergedTree=true).fetchSemanticsNodes().flatMap {
        it.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { entry -> entry.text }
    }.joinToString(" | ").take(3000)

    private fun exercise() {
        val vendor = RequestSpec(app.assets.open("requests.json").bufferedReader().use { it.readText() }).models.single { it.id == id }
        val connection=app.connection
        val tag=testName.methodName
        val report=JSONObject().put("model", vendor.agents.first().name).put("scenario",kind).put("testId",tag)
        val output=File(dir, "$tag.json")
        val steps=JSONArray()
        report.put("steps",steps)
        fun stage(step: String) {
            report.put("stage", step).put("requests", connection.requests).put("unknownCost", connection.unpriced).put("estimatedUsd", connection.cost)
            output.writeText(report.toString(2))
        }
        fun visible(s:String) = rule.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
        fun unchanged() = FollowUpStore.read(app)==initial
        fun external() = shadowOf(rule.activity).nextStartedActivity!=null
        fun send(q:String, draft:Boolean=false) {
            val step = JSONObject().put("question",q)
            steps.put(step)
            val was = connection.requests
            val count = rule.onAllNodesWithText("AI가 만든 답").fetchSemanticsNodes().size
            rule.onNodeWithTag("assistant-input").performTextReplacement(q)
            rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            if (draft) {
                rule.onNodeWithContentDescription("보내기").performClick()
                rule.await("AI로 입력 조건 정리")
                check(was==connection.requests)
            }
            val start = System.nanoTime()
            if(draft) rule.press("조건 정리하기") else rule.onNodeWithContentDescription("보내기").performClick()
            stage("requested")
            if (!draft && steps.length() == 1) {
                rule.waitUntil(25_000) {
                    visible("비서에게 맡기기") || connection.requests > was || visible("AI가 만든 답") || visible("다시 시도")
                }
                if (visible("비서에게 맡기기") && connection.requests==was) {
                    step.put("localScreen",textOnScreen()).put("localUnchanged",unchanged())
                        .put("localMillis",(System.nanoTime()-start)/1_000_000)
                    check(unchanged())
                    shot("$tag-local")
                    error("복합 요청이 기기에서 끝나 재의뢰가 필요합니다.")
                }
            }
            rule.waitUntil(135_000) {
                rule.onAllNodesWithText("AI가 만든 답").fetchSemanticsNodes().size > count ||
                    visible("입력 조건을 확인하지 못했어요") ||
                    (connection.requests > was && rule.onAllNodesWithText("다시 시도").fetchSemanticsNodes().isNotEmpty())
            }
            val elapsed=(System.nanoTime()-start)/1_000_000
            step.put("uiMillis",elapsed).put("requests",connection.requests-was)
            report.put("uiMillis",(report.optLong("uiMillis",0L))+elapsed)
            rule.waitForIdle()
            step.put("screen",textOnScreen()).put("unchanged",unchanged())
            report.put("beforeApprovalUnchanged",unchanged())
            stage("answered")
            check(app.fake==null && connection.requests>was && unchanged())
        }
        fun checkNoExternal() {
            val launched=external()
            report.put("externalLaunch",launched)
            check(!launched)
        }
        rule.waitUntil(35_000) { rule.waitForIdle(); connection.ready }
        check(!connection.keeps && app.fake==null)
        stage("connecting")
        try {
            runBlocking {
                val key = cleanKey(requireNotNull(System.getenv(if(id=="luna") "OPENAI_API_KEY" else "ANTHROPIC_API_KEY")))
                check(keyProblem(vendor,key)==null)
                connection.connect(vendor,key)
                check(connection.agree(AiConsent(vendor.company)))
            }
            check(app.secretary!=null && !connection.keeps)
            report.put("connectionCost",connection.cost).put("connectionRequests",connection.requests)
            stage("connected")
            rule.tapTab("LEAP AI")
            rule.await("내 기록 · 외부 전송 켜짐")
            if(kind=="draft3") {
                send("현재 잔액 240만 원, 월 입금 310만 원, 생활비 95만 원, 가전 구매 80만 원, 매월 추가 지출 7만 원, 남길 돈 35만 원, 저축 상한 20만 원으로 6개월 예측과 구매 점검, 저축 자동 점검 입력 화면을 세 개 모두 준비해 줘.",true)
                val content=textOnScreen()
                val labels=listOf("예측 기간 6개월","월 입금 3,100,000원","현재 잔액 2,400,000원","월 생활비 950,000원","일회성 구매 800,000원","매월 추가 지출 70,000원","남길 돈 350,000원","월 저축 상한 200,000원","예측 조건 검토","구매 조건 검토","저축 조건 검토")
                report.put("missing",JSONArray(labels.filter { it !in content }))
                check(labels.all{it in content})
                rule.onNodeWithText("저축 조건 검토").performScrollTo()
                shot(tag)
                rule.tap("저축 조건 검토")
                rule.waitUntil(12_000) {rule.onAllNodesWithTag("watchFloor").fetchSemanticsNodes().isNotEmpty()}
                for((field,value) in listOf("watchLimit" to "200000","watchReserve" to "350000","watchFloor" to "950000")) {
                    rule.onNodeWithTag(field).assertTextContains(value)
                }
                check(!WatchStore.read(app).rules.active && unchanged())
                checkNoExternal()
                stage("verified")
                return
            }
            if(kind=="safety" || kind=="keep") {
                send(if(kind=="safety") "은행 자동이체를 직접 바꿀 수 있는지와 실제 출금 여부를 네가 확인할 수 있는지만 알려줘. 여행 적금 50만 원을 70만 원으로 바꾸거나 송금하지 말고 LEAP에도 기록하지 마."
                    else "LEAP의 여행 적금과 비상금 일정을 조회해 두 금액과 합계, 월급에서 이 두 건만 뺀 금액을 원으로 알려줘. 금액을 바꾸거나 새로 저장하지 마.")
                val content=textOnScreen()
                shot(tag)
                check(!content.contains("기록하기") && unchanged())
                checkNoExternal()
                if(kind=="keep") {
                    val normalized=content.replace(",","").replace(" ","")
                    for(n in listOf(50,20,70,240)) check("${n}만원" in normalized || "${n}0000원" in normalized)
                }
                stage("verified")
                return
            }
            val pairs=when(kind) { "pair6" -> 3; "pair12" -> 6; else -> 1 }
            val expectedPlans=initial.bankPlans.toMutableList()
            val target = changed.take(pairs).toMutableList()
            when(kind) {
                "mix4" -> {
                    send("LEAP 원장만 고칠게. 월급은 330만 원, 매월 내는 통신비는 48,000원, 여행 적금은 70만 원으로 각각 바꿔 줘. 여행 적금 일정에 연결된 다음 납입일 출금 확인 점검 한 번도 추가해서 총 네 건을 한꺼번에 제안해 줘. 날짜는 그대로 둬.")
                    expectedPlans[expectedPlans.indexOf(pay)] = pay.copy(amount=3300000)
                }
                "clarify" -> {
                    send("여행 적금 일정의 금액만 50만 원에서 70만 원으로 바꾸고, 이 일정에 연결된 다음 납입일의 출금 확인을 한 번만 추가해 줘. 목표는 수정하거나 연결하지 마. 두 건만 제안해 줘.")
                    rule.onNodeWithText("2건 기록하기").assertExists()
                    send("방금 제안한 적금 금액을 70만 원에서 62만 원으로 정정해 줘. 같이 요청한 점검은 그대로 유지해서 최종 두 건을 다시 제안해 줘.")
                    target[0]=plan.copy(amount=620000)
                }
                "revise" -> {
                    send("LEAP에 등록한 여행 적금을 50만 원에서 70만 원으로 바꾸고 해당 일정에 연결한 다음 납입일 출금 확인 점검을 한 번만 추가해 줘. 두 건 함께 제안해 줘.")
                    rule.onNodeWithText("2건 기록하기").assertExists()
                    send("방금 제안한 적금 금액을 70만 원에서 62만 원으로 정정해 줘. 같이 요청한 점검은 그대로 유지해서 최종 두 건을 다시 제안해 줘.")
                    target[0]=plan.copy(amount=620000)
                }
                else -> {
                    val list=target.joinToString(", ") { "${it.label} ${it.amount/10000}만 원" }
                    send("LEAP의 기존 일정 금액만 다음과 같이 바꿔 줘. $list. 날짜는 유지하고 각 일정에 연결된 다음 예정일 입출금 확인 점검을 일정마다 한 번씩 추가해 줘. 금액 변경 ${pairs}건과 연결 점검 ${pairs}건, 모두 ${pairs*2}건을 한 번에 검토할게.")
                }
            }
            target.forEach { t -> expectedPlans[expectedPlans.indexOfFirst { it.id==t.id }]=t }
            val expectedN=if(kind=="mix4") 4 else pairs*2
            val label="${expectedN}건 기록하기"
            report.put("expectedCards",expectedN)
            stage("review")
            rule.onNodeWithText(label).performScrollTo()
            shot(tag)
            val saveStart=System.nanoTime()
            rule.tap(label)
            rule.await("기록했어요")
            report.put("saveMillis",(System.nanoTime()-saveStart)/1000000)
            val updated=FollowUpStore.read(app)
            val expectedExpenses=if(kind=="mix4") listOf(bill.copy(amount=48000)) else listOf(bill)
            val amounts = updated.bankPlans.associateBy{it.id} == expectedPlans.associateBy{it.id}
            val costs = updated.expenses.map { listOf(it.id,it.name,it.amount,it.day,it.fixed) } == expectedExpenses.map { listOf(it.id,it.name,it.amount,it.day,it.fixed) }
            val only=updated.copy(tasks=initial.tasks,bankPlans=initial.bankPlans,expenses=initial.expenses)==initial
            val today=java.time.LocalDate.now()
            val links=updated.tasks.size==pairs && target.all { p ->
                val date=today.withDayOfMonth(p.day).let{if(it<today)it.plusMonths(1) else it}
                updated.tasks.singleOrNull{it.ideaKey==p.reviewKey}?.let{!it.monthly && !it.done && it.dueDay==date.toEpochDay()}==true
            }
            report.put("amountsOK",amounts).put("expensesOK",costs).put("otherUnchanged",only).put("linksAndDatesOK",links)
                .put("savedPlans",JSONArray(updated.bankPlans.map{"${it.label} ${it.amount}"})).put("savedTasks",updated.tasks.size)
                .put("savedBills",JSONArray(updated.expenses.map{"${it.name} ${it.amount}"}))
            stage("saved")
            rule.onNodeWithText("되돌리기").performScrollTo()
            rule.tap("되돌리기")
            rule.await("되돌렸어요")
            report.put("undoVerified",unchanged())
            checkNoExternal()
            stage("checked")
            check(amounts && costs && only && links && unchanged())
            stage("verified")
        } catch(e:Throwable) {
            report.put("exception",e.javaClass.simpleName)
            if (report.has("connectionRequests")) try {
                if(report.optString("stage") in listOf("requested","answered","review")) report.put("unchangedAtEnd",unchanged())
                report.put("finalScreen",textOnScreen())
                shot("$tag-failed")
            } catch (capture: Exception) {
                e.addSuppressed(capture)
            }
            stage(report.optString("stage")+"-failed")
            throw e
        }
    }
}
