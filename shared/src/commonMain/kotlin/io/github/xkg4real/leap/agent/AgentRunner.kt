package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.automation.shopNames
import io.github.xkg4real.leap.followup.names
import kotlin.coroutines.cancellation.CancellationException

private const val MAX_CALLS = 10
private const val MAX_RUNS = 30
private const val MAX_FIXES = 2
private const val WHOLE_MILLIS = 120_000L
private const val CALL_MILLIS = 60_000L
private const val HURRY_MILLIS = 75_000L
private const val MAX_BEFORE = 6
private const val MAX_ANSWER = 4_000
private const val MAX_ITEMS = 3

private const val HURRY = "이제 도구를 더 부르지 말고 지금까지 조회한 값으로 답해 주세요."
private const val HURRY_DAILY = "이제 더 조회하지 말고 지금까지 조회한 값으로 report_today를 불러 주세요."
private const val LATE = "답을 만드는 데 시간이 너무 오래 걸렸어요"
private const val REVIEW = "오늘 할 일을 살펴봐 주세요."
private const val TAX_OFFICE = "공제와 신고는 홈택스나 세무사에게 확인해 주세요"
private const val PENDING_CARD = "아직 저장하지 않았어요. 아래 카드에서 변경 내용을 확인해 주세요."

/** 묻고, 도구를 돌리고, 답을 검사하고, 틀리면 다시 쓰게 하는 반복. [clock]은 거꾸로 가지 않는 밀리초다. */
class AgentRunner internal constructor(
    private val brain: AgentBrain,
    override val provider: String,
    override val share: Share,
    private val clock: () -> Long,
    private val tools: (AgentBook, Handles, Facts, Curtain, Boolean) -> Toolbox,
) : Secretary {
    constructor(brain: AgentBrain, provider: String, share: Share, clock: () -> Long) : this(brain, provider, share, clock, ::AgentTools)

    override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome =
        Errand(book, watch, daily = false).ask(question, before)

    override suspend fun review(book: AgentBook, watch: AgentWatch): AgentOutcome = Errand(book, watch, daily = true).review()

    /** 질문 하나. 한도와 조회한 값은 질문마다 새로 센다. */
    private inner class Errand(book: AgentBook, private val watch: AgentWatch, private val daily: Boolean) {
        // 기록에 적힌 범위가 동의한 범위보다 넓어도 동의한 만큼만 보낸다.
        private val book = book.within(share)
        private val curtain = Curtain(this.book)
        private val known = Known(this.book.today)
        private val box = tools(this.book, Handles(this.book.ledger), known, curtain, daily)
        private val recorded by lazy { this.book.ledger.names() + this.book.payments.shopNames() }
        /** 답을 검사할 때 이름으로 볼 말. 알림에서 읽은 것을 보내지 않는 앱에서는 번호를 준 결제처만 넣는다. 비서가 어림해 적은 이름이 맞을 때만 지나가면 그곳에서 결제했는지 드러난다. */
        private val names: List<String> get() = recorded + (if (this.book.share.notices) this.book.hidden else curtain.given)
        private val started = clock()
        /** 답을 버린 까닭. 세금을 정해 주어서 버렸으면 어디서 확인하는지도 알려 준다. */
        private val unsure get() = if (daily) "오늘 할 일을 정리하지 못했어요" + if (taxed) ". $TAX_OFFICE" else ""
            else if (taxed) "세금은 정해 줄 수 없어 답을 보여 주지 않았어요. $TAX_OFFICE" else "확인하지 못한 값이 있어 답을 보여 주지 않았어요"
        /** 마지막으로 쓴 답이 이 사람의 세금을 정해 주었는지. */
        private var taxed = false
        private var calls = 0
        private var runs = 0
        private var fixes = 0
        /** 앞서 보여 준 마지막 카드의 상태. 카드를 보여 준 적이 없으면 null이다. */
        private var lastCardState: String? = null
        /** 대화에서는 카드에 앱의 안내를 붙일 수 있다. 매일 보고는 잘못 쓴 할 일 자체를 다시 받아야 한다. */
        private val prematureSave = Flaw("아직 저장하지 않았어요. 카드에서 확인하면 저장된다고 써 주세요", fatal = daily)
        /** 마지막으로 부른 `report_today`가 검사를 지났는지. */
        private var reported = false
        private val seen = mutableMapOf<Pair<String, String>, ToolResult>()
        /** 한도에 가까우면 이제 답하라고 전할 말. */
        private val hurry get() = (if (daily) HURRY_DAILY else HURRY).takeIf { calls >= MAX_CALLS - 2 || runs >= MAX_RUNS || clock() - started >= HURRY_MILLIS }

        suspend fun ask(question: String, before: List<Said>): AgentOutcome {
            // 번호는 대화에 나온 차례로 매긴다.
            if (!book.draftOnly) before.forEach { if (it.mine && it.original == null) curtain.question(it.text) }
            val asked = curtain.question(question) ?: return AgentOutcome.Failed("계좌번호나 카드번호처럼 보이는 숫자가 있어 보내지 않았어요")
            val said = if (book.draftOnly) emptyList() else before.takeLast(MAX_BEFORE).mapNotNull(::past)
            known.said(question)
            box.asked(question, before.lastOrNull()?.takeIf { !it.mine && it.state == "저장 전" }?.cards.orEmpty())
            val batch = if (brain is ScopedAgentBrain && !book.draftOnly && asked == question)
                box.amountBatch(question, before.lastOrNull()) else null
            val outcome = batch?.let { reviewAmounts(asked, it) } ?: talk(asked, said)
            if (book.share.notices) return outcome
            return when (outcome) {
                is AgentOutcome.Answered -> outcome
                is AgentOutcome.Failed -> outcome.copy(original = original(curtain.given, asked, null, emptyList()))
                is AgentOutcome.Reviewed -> outcome
            }
        }

        suspend fun review(): AgentOutcome {
            val result = talk(REVIEW, emptyList())
            if (book.share.notices || result !is AgentOutcome.Reviewed) return result
            val words = result.items.flatMap { listOf(it.title, it.reason) }
            val restored = curtain.given.filter { shop -> words.any { shop in it } }.toMutableList()
            val masked = box.maskedCards.map { card -> card.covered { curtain.renumber(it, restored) } }
            return result.copy(restored = restored, maskedCards = masked)
        }

        /** 앞말도 거름막을 지난다. 앞의 답과 카드는 이미 검사를 지났으므로 거기에 든 값을 다시 쓸 수 있다. */
        private fun past(said: Said): Said? {
            val original = if (!book.share.notices) curtain.repeat(said) else null
            val text = original?.text ?: (if (said.mine) curtain.question(said.text) else curtain.answered(said.text)) ?: return null
            if (said.mine) known.said(said.text) else known.shown(said.text)
            said.cards.forEach(::learn)
            if (said.cards.isNotEmpty()) lastCardState = said.state.orEmpty()
            return original ?: Said(said.mine, text, said.cards.map { card -> Card(card.entry, curtain.answered(card.title), card.rows.map { (label, value) -> label to curtain.answered(value) }) }, said.state)
        }

        private fun learn(card: Card) = card.rows.forEach { (_, value) -> known.shown(value) }

        /**
         * 한 번만 문장을 해석한다. 검증에 실패하면 같은 시간·호출 한도 안에서 기존 대화로 돌아간다.
         * 통신 중단이나 동의 철회는 재시도하지 않는다. 카드와 원장 검사는 두 경로가 공유한다.
         */
        private suspend fun reviewAmounts(first: String, batch: AmountBatch): AgentOutcome? {
            val step = send { millis ->
                brain.open(AmountBatch.instruction, listOf(AmountBatch.spec), emptyList(), false).say(first, millis)
            }
            if (step is AgentStep.Stopped) return AgentOutcome.Failed(step.reason)
            val call = (step as? AgentStep.Calls)?.calls?.singleOrNull() ?: return null
            val proposal = batch.proposal(call) ?: return null
            if (run(proposal).failed || box.cards.isEmpty()) return null
            return answered(first, "금액 변경과 점검을 함께 확인해 주세요\n아직 저장하지 않았어요. 카드를 승인하면 LEAP에만 기록돼요. 은행 예약은 직접 변경해 주세요.")
        }

        private suspend fun talk(first: String, before: List<Said>): AgentOutcome {
            lateinit var chat: AgentChat
            // 고정 도구 목록을 쓰는 회사 서버도 초안 요청에서는 다른 도구를 실행하지 않는다.
            val draft = book.draftOnly && !daily
            val specs = if (draft) box.specs.filter { it.name == "draft_budget" } else box.specs
            var step = send { millis -> brain.open(instructions(book, daily), specs, before, daily).also { chat = it }.say(first, millis) }
            // 다시 쓰다가 연결이 끊겨도 보여 줄 수 있는 답만 남긴다.
            var spare: AgentOutcome? = null
            while (true) step = when (val now = step) {
                is AgentStep.Stopped -> return spare ?: AgentOutcome.Failed(now.reason)
                is AgentStep.Calls -> {
                    if (draft && now.calls.singleOrNull()?.name != "draft_budget") {
                        return AgentOutcome.Failed("입력 조건만 따로 요청해 주세요.")
                    }
                    val results = now.calls.map(::run)
                    if (!daily && box.budget != null) {
                        if (box.cards.isNotEmpty() || box.cancel != null || now.calls.size != 1) {
                            return AgentOutcome.Failed("입력 조건 검토와 기록 변경을 따로 요청해 주세요.")
                        }
                        return answered(first, "입력할 조건을 정리했어요\n금액과 용도를 확인한 뒤 각 화면에서 고칠 수 있어요. 아직 저장한 내용은 없어요.")
                    }
                    if (reported) return reviewed()
                    if (fixes > MAX_FIXES) return AgentOutcome.Failed(unsure)
                    val note = hurry
                    send { chat.answer(results, note, it) }
                }
                is AgentStep.Says -> {
                    val text = now.text.plain()
                    val flaws = if (daily) listOf(Flaw("답을 쓰지 말고 report_today를 불러 주세요", true)) else flaws(curtain.reveal(text))
                    val fatal = flaws.any { it.fatal }
                    taxed = flaws.onlyTaxFailure()
                    if (!fatal) spare = answered(first, if (prematureSave in flaws) PENDING_CARD else text)
                    if (spare != null && (flaws.isEmpty() || fixes > 0 && !fatal)) return spare
                    if (fixes == MAX_FIXES) return spare ?: AgentOutcome.Failed(unsure)
                    fixes++
                    watch.doing("답을 다시 확인하고 있어요")
                    val again = listOfNotNull(curtain.result(redo(flaws)), hurry).joinToString("\n")
                    send { chat.say(again, it) }
                }
            }
        }

        /** 한도를 넘기지 않고 모델을 한 번 부른다. */
        private suspend fun send(call: suspend (Long) -> AgentStep): AgentStep {
            val left = WHOLE_MILLIS - (clock() - started)
            if (left <= 0) return AgentStep.Stopped(LATE)
            if (calls == MAX_CALLS) return AgentStep.Stopped("여러 번 확인했지만 답을 정리하지 못했어요")
            calls++
            return try {
                call(minOf(CALL_MILLIS, left))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AgentStep.Stopped("연결한 AI에서 답을 받지 못했어요")
            }
        }

        private fun run(call: ToolCall): ToolResult {
            // 매일 살펴보기는 이 도구로 끝난다. 이것까지 막으면 끝낼 길이 없다.
            val report = daily && call.name == REPORT
            if (runs >= MAX_RUNS && !report) return ToolResult(call.id, call.name, "도구를 더 쓸 수 없어요. 지금까지 조회한 값으로 답해 주세요", failed = true)
            runs++
            val key = call.name to call.arguments
            // 다시 준 기록은 보낸 내역에 두 번 세지 않는다.
            seen[key]?.let { return ToolResult(call.id, call.name, it.content) }
            // 앞의 것을 바꾸는 도구는 마지막에 부른 결과만 지금과 같다.
            if (call.name == PROPOSE || call.name == OFFER || call.name == REPORT) seen.keys.removeAll { it.first == call.name }
            val result = try {
                if (box.specs.any { it.name == call.name }) watch.doing(box.doing(call.name))
                box.run(call)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return ToolResult(call.id, call.name, "기록을 읽지 못했어요. 다른 도구로 확인하거나 모른다고 답해 주세요", failed = true)
            }
            if (report && !result.failed) {
                val flaws = box.maskedToday.orEmpty().flatMap { flaws(it.shown()) }.distinctBy { it.text }
                taxed = flaws.onlyTaxFailure()
                reported = flaws.none { it.fatal } && (flaws.isEmpty() || fixes > 0)
                if (!reported) {
                    fixes++
                    return ToolResult(call.id, call.name, curtain.result(redo(flaws)), failed = true, kinds = result.kinds)
                }
            }
            return ToolResult(call.id, call.name, curtain.result(result.content), result.failed, result.kinds).also { if (!it.failed) seen[key] = it }
        }

        /** 화면에 보일 글의 틀린 곳. */
        private fun flaws(text: String): List<Flaw> {
            if (text.none { it.isLetterOrDigit() }) return listOf(Flaw("답이 비어 있어요", true))
            if (text.length > MAX_ANSWER) return listOf(Flaw("답이 너무 길어요. 다섯 줄 안으로 줄여 주세요", true))
            // 카드에 적힌 값은 앱이 쓴 것이라 답에서 말해도 된다.
            box.cards.forEach(::learn)
            val saved = claimsSaved(text)
            return known.check(text, names) + listOfNotNull(when {
                box.cancel != null -> if (saved) Flaw("아직 해지하거나 저장한 것이 없어요. 아래 카드에서 고르면 시작한다고 쓰고, 전에 적힌 기록이면 ‘적혀 있어요’라고 써 주세요", true) else null
                box.cards.isNotEmpty() -> if (saved) prematureSave else null
                // 앞 제안을 가리킬 수는 있지만, 저장했다는 말은 실제로 저장한 카드가 있을 때만 허용한다.
                saved || claimsOffer(text) -> Flaw("propose_changes를 부르지 않아 저장하거나 제안한 것이 없어요. 바꿀 일이면 propose_changes를 부르고, 전에 적힌 기록이면 ‘적혀 있어요’라고 써 주세요",
                    fatal = if (saved) lastCardState != "저장함" else lastCardState == null)
                else -> null
            })
        }

        private fun redo(flaws: List<Flaw>) = "방금 쓴 것은 사용자에게 보이지 않았어요. 아래를 고쳐 처음부터 다시 써 주세요. 고쳤다는 말은 적지 마세요.\n" +
            flaws.take(10).joinToString("\n") { "- ${it.text}" }

        /** 값 자체도 틀렸다면 검증 실패가 먼저다. */
        private fun List<Flaw>.onlyTaxFailure() = any { it.fatal && it.tax } && none { it.fatal && !it.tax }

        /** 모델이 확인 안내를 빼더라도 세금 이야기에는 앱이 한 줄을 붙인다. */
        private fun withNotice(text: String) = if (known.involvesTax(text) && text.substringAfterLast('\n').trimEnd('.', ' ') != TAX_OFFICE)
            "$text\n$TAX_OFFICE" else text

        private fun answered(asked: String, text: String): AgentOutcome {
            val revealed = curtain.reveal(text)
            val clean = known.unlured(revealed, names)
            val shown = withNotice(clean)
            val (title, detail) = shown.titled()
            // 이름을 풀기 전 답을 쓴다. 앱이 이끄는 말을 지웠다면 지운 뒤의 글만 남긴다.
            val words = if (book.share.notices) null else {
                val masked = if (clean == revealed) text + shown.removePrefix(clean) else null
                val (heading, body) = masked?.titled() ?: (title to detail)
                original(curtain.given, asked, "$heading\n$body".trim(), box.maskedCards, maskedAnswer = masked != null)
            }
            return AgentOutcome.Answered(Reply(title, detail, box.link, usesDetection = false, cards = box.cards, cancel = box.cancel), checked(), words, box.budget)
        }

        private fun reviewed(): AgentOutcome {
            val items = box.maskedToday.orEmpty().take(MAX_ITEMS)
            return AgentOutcome.Reviewed(items.map { item ->
                // 제목과 까닭을 이어 읽어야 이끄는 말이 보인다.
                val lines = withNotice(known.unlured(item.shown(), names)).lines()
                val title = item.title.plain().lines().size
                item.copy(title = lines.take(title).joinToString("\n"), reason = lines.drop(title).joinToString("\n"))
            }, box.cards, checked())
        }

        private fun TodayItem.shown() = curtain.reveal("${title.plain()}\n${reason.plain()}")

        private fun checked() = box.checked + listOfNotNull(known.assumed.takeIf { it.isNotEmpty() }?.let { Checked("비서가 정한 가정", it) })
    }
}

private const val PROPOSE = "propose_changes"
private const val OFFER = "offer_cancel"
private const val REPORT = "report_today"

private val writes = listOf("기록", "저장", "추가", "등록", "변경", "수정", "설정", "삭제", "해지")
private val finished = listOf("했어요", "했습니다", "했죠", "됐어요", "됐습니다", "되었어요", "되었습니다", "해뒀", "해두었", "해놨", "해놓았", "해드렸",
    "완료됐어요", "완료됐습니다", "완료되었습니다", "완료예요", "완료입니다") +
    // "해지를 마쳤으면"과 "해지를 완료했다는"은 했다는 말이 아니다.
    listOf("을마쳤", "를마쳤", "완료했", "을완료했", "를완료했").flatMap { listOf(it + "어요", it + "습니다") }
private val changed = listOf("바꿨어요", "바꿨습니다", "바꿔뒀", "바꿔드렸", "지웠어요", "지웠습니다", "지워드렸", "적어뒀", "적어두었", "적어드렸", "넣어뒀", "넣어드렸", "고쳤어요", "고쳐드렸",
    "목표를만들었", "일정을만들었", "할일을만들었")
private val offered = listOf("제안했", "제안해드렸", "아래카드", "카드를만들었", "카드로만들었", "카드로정리했")

private fun String.tight() = filterNot { it.isWhitespace() }
/** 앱이 할 수 없는 "해지했어요"도 본다. "지출이 적었어요"와 "이체까지 반영했어요"는 기록을 바꿨다는 말이 아니라 넣지 않는다. */
private fun claimsSaved(text: String): Boolean {
    val said = text.tight()
    if (changed.any { it in said } || writes.any { write -> finished.any { write + it in said } }) return true
    return text.sentences().any { sentence ->
        val end = sentence.tight().trimEnd('.', '!', '。', '！')
        writes.any { end.endsWith(it + "완료") || end.endsWith(it + "했어") }
    }
}
private fun claimsOffer(text: String) = text.tight().let { said -> offered.any { it in said } }

/** 별표, 표, 제목 기호와 보이지 않는 글자를 걷어 낸다. 검사도 이 글을 보므로 "**17,000**원"을 바르게 읽는다. */
internal fun String.plain(): String = filterNot { it.category == CharCategory.FORMAT }.lines().mapNotNull { raw ->
    var line = raw.trim()
    if (line.isNotEmpty() && line.all { it in "|-:=_* " }) return@mapNotNull null
    if (line.count { it == '|' } > 1) line = line.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
    line = line.trimStart('#', '>').trimStart()
    if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("•")) line = line.drop(1).trimStart()
    line.unstarred().replace("__", "").replace("`", "").trim().ifEmpty { null }
}.joinToString("\n")

/** "3 * 4"처럼 수 사이에 있는 별표는 곱하기다. */
private fun String.unstarred(): String {
    val text = this
    var left = ' '
    return buildString {
        for ((at, char) in text.withIndex()) {
            if (char != '*') append(char)
            else if (left in '0'..'9' || left in "원%)") {
                var next = at + 1
                while (text.getOrNull(next) == ' ') next++
                if (text.getOrNull(next)?.let { it in '0'..'9' } == true) append('×')
            }
            if (char != ' ') left = char
        }
    }
}

/** 첫 문장은 제목으로, 나머지는 본문으로 나눈다. */
private fun String.titled(): Pair<String, String> {
    val first = sentences().first()
    return first.trimEnd('.', ':', ' ') to substringAfter(first).trim()
}
