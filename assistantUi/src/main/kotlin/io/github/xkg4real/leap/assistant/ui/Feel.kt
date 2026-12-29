package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring

/**
 * 움직임의 빠르기. 화면마다 따로 정하지 않고 이름으로만 쓴다.
 * 감쇠와 강성은 토스가 공개한 화면 부품(tds-react-native 2.0.5)의 스프링과 같은 크기로 맞췄다.
 */
object Feel {
    /** 손가락이 닿은 순간. */
    fun <T> rapid() = spring<T>(.87f, 1_000f)
    /** 손을 뗀 뒤와, 고른 표시나 알림이 자리를 옮길 때. */
    fun <T> quick() = spring<T>(.97f, 800f)
    /** 금액처럼 튕기면 안 되는 것. */
    fun <T> basic() = spring<T>(1f, 220f)
    /** 작은 그림이 나타날 때. 아주 조금 넘쳤다가 돌아온다. */
    fun <T> medium() = spring<T>(.76f, 270f)
    /** 잘 끝났다는 체크에만 쓴다. 금액과 카드에는 쓰지 않는다. */
    fun <T> bounce() = spring<T>(.5f, 380f)
    /** 빠르게 시작해 길게 멈춘다. 나타나는 것에 쓴다. */
    val expo = CubicBezierEasing(.16f, 1f, .3f, 1f)
}
