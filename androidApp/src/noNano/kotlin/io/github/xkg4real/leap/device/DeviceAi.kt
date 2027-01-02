package io.github.xkg4real.leap.device

/** 기존 네 가지 앱에는 ML Kit와 AICore 권한이 들어가지 않는다. */
internal object DeviceAi {
    const val enabled = false

    suspend fun explainRule() = DeviceExplanation(RULE_EXAMPLE, generated = false)
}
