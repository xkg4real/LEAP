package io.github.xkg4real.leap.agent

/** 사칙연산 도구. 금액 자리에는 [facts]가 아는 값만 받고 나온 금액과 비율을 [facts]에 적는다. */
internal fun calculate(expression: String, assume: String?, facts: Facts): ToolText = ToolText("계산할 수 없어요", failed = true)
