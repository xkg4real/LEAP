package io.github.xkg4real.leap.device

/** 기기 내 예시의 표시 결과. 규칙 저장이나 실행을 요청할 수 있는 데이터는 없다. */
internal data class DeviceExplanation(val message: String, val generated: Boolean)

internal const val RULE_EXAMPLE = "잔액이 30만 원보다 적을 때만 알려줘요. 정확히 30만 원이면 알리지 않아요."
