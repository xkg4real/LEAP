package io.github.xkg4real.leap.online

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * 오늘 비서에게 더 물을 수 있는 횟수. 스스로 세지 않고 서버가 알려 준 것만 적는다.
 * 언제까지 믿을지도 서버가 알려 준 남은 시간으로 정한다. 휴대폰의 날짜로 적으면 자정에 걸친 답이나 조금 빠른 시계 때문에
 * 어제의 0이 오늘의 것이 되어 하루 종일 묻지 못한다. 횟수와 시각뿐이라 암호화하지 않는다.
 */
internal class Quota(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private data class Seen(val until: Long, val left: Int?, val looked: Boolean, val month: Boolean)

    private val saved = context.getSharedPreferences("outside", Context.MODE_PRIVATE)
    private var seen by mutableStateOf(saved.getString("quota", null)?.split(" ")?.takeIf { it.size == 4 }?.let { (until, left, looked, month) ->
        until.toLongOrNull()?.let { Seen(it, left.toIntOrNull(), looked == "1", month == "1") }
    })
    /** 시계를 뒤로 돌려 하루가 넘게 남은 것은 믿지 않는다. */
    private val current get() = seen?.takeIf { it.until - now() in 1..DAY }

    /** 아직 모르면 null이다. */
    val left: Int? get() = current?.left
    /** 이번 달에 모두가 쓸 비용을 다 썼다. 상한을 올렸을 수 있어 하루에 한 번은 다시 물어본다. */
    val month get() = current?.month == true
    /** 오늘은 먼저 살펴보기를 더 할 수 없다. 물을 수 있는 횟수와 따로 세므로, 횟수를 다 썼어도 이것은 될 수 있다. */
    val looked get() = current?.looked == true

    fun tell(left: Int, until: Long) = write(until) { copy(left = left, month = false) }
    fun tellLooked(until: Long) = write(until) { copy(looked = true) }
    fun tellMonth(until: Long) = write(until) { copy(month = true) }

    @SuppressLint("UseKtx")
    private fun write(until: Long, change: Seen.() -> Seen) {
        // 자정을 넘겨 온 답은 어제의 것이다. 새 날에 이미 들은 것을 덮어쓰지 않는다.
        if (now() >= until) return
        val next = (current?.takeIf { abs(it.until - until) < DAY / 2 } ?: Seen(until, null, looked = false, month = false)).change().copy(until = until)
        seen = next
        saved.edit().putString("quota", "${next.until} ${next.left ?: "-"} ${if (next.looked) 1 else 0} ${if (next.month) 1 else 0}").apply()
    }

    private companion object { const val DAY = 86_400_000L }
}
