package io.github.xkg4real.leap.device

import android.os.Build
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 명시적으로 예시 설명을 눌러야 호출한다. 앱의 규칙·잔액·거래 원문은 인수로 받지 않는다. */
internal object DeviceAi {
    const val enabled = true

    suspend fun explainRule(): DeviceExplanation = withContext(Dispatchers.Default) {
        explainOnDevice(Build.VERSION.SDK_INT, ::NanoClient)
    }
}

internal interface RuleModel : AutoCloseable {
    suspend fun status(): Int
    suspend fun generate(): String?
}

// 수치와 경계가 바뀌는 오답을 그대로 표시하지 않는다. 예시에 맞는 문장만 선택한다.
private val prompt = """
    ‘잔액이 30만 원 미만이면 알려줘’를 정확히 설명하는 문장 한 줄만 그대로 출력하세요.
    잔액이 30만 원이거나 그보다 적을 때 알려줘요.
    $RULE_EXAMPLE
    잔액이 30만 원 이상일 때만 알려줘요.
""".trimIndent()

private class NanoClient : RuleModel {
    private val model = Generation.getClient()

    override suspend fun status(): Int = model.checkStatus()

    override suspend fun generate(): String? {
        val request = GenerateContentRequest.Builder(TextPart(prompt)).apply {
            maxOutputTokens = 96
        }.build()
        val candidate = model.generateContent(request).candidates.singleOrNull() ?: return null
        return candidate.text.takeIf { candidate.finishReason == Candidate.FinishReason.STOP }
    }

    override fun close() = model.close()
}

internal suspend fun explainOnDevice(
    sdk: Int,
    client: () -> RuleModel,
    timeoutMs: Long = 12_000,
): DeviceExplanation {
    fun fallback(reason: String) = DeviceExplanation("$reason\n$RULE_EXAMPLE", generated = false)
    if (sdk < 34) return fallback("이 Android 버전은 기기 내 AI를 지원하지 않아요.")
    return try {
        withTimeoutOrNull(timeoutMs) {
            client().use { model ->
                when (model.status()) {
                    FeatureStatus.AVAILABLE -> {
                        if (model.generate()?.trim() == RULE_EXAMPLE) DeviceExplanation(RULE_EXAMPLE, generated = true)
                        else fallback("모델의 답을 확인할 수 없어요.")
                    }
                    FeatureStatus.DOWNLOADABLE -> fallback("기기에 모델이 설치되지 않았어요.")
                    FeatureStatus.DOWNLOADING -> fallback("기기가 모델을 준비 중이에요.")
                    else -> fallback("이 기기에서 모델을 사용할 수 없어요.")
                }
            }
        } ?: fallback("기기 내 AI 응답이 늦어지고 있어요.")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        fallback("기기 내 AI를 실행할 수 없어요.")
    } catch (_: LinkageError) {
        fallback("이 기기와 모델이 호환되지 않아요.")
    }
}
