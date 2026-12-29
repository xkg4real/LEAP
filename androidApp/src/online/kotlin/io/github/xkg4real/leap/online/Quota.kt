package io.github.xkg4real.leap.online

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 오늘 비서에게 더 물을 수 있는 횟수. 스스로 세지 않고 서버가 알려 준 것만 적는다. 서버와 같이 한국 시각으로 날이 바뀌고, 바뀌면 모르는 것이 된다.
 * 날짜와 횟수뿐이라 암호화하지 않는다. 적어 두므로 다 쓴 날에는 앱을 다시 켜도 질문이 나가지 않는다.
 */
internal class Quota(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private data class Seen(val day: Long, val left: Int?, val looked: Boolean)

    private val saved = context.getSharedPreferences("outside", Context.MODE_PRIVATE)
    private var seen by mutableStateOf(saved.getString("quota", null)?.split(" ")?.takeIf { it.size == 3 }?.let { (day, left, looked) ->
        day.toLongOrNull()?.let { Seen(it, left.toIntOrNull(), looked == "1") }
    })
    private val today get() = Math.floorDiv(now() + 9 * 3_600_000L, 86_400_000L)
    private val current get() = seen?.takeIf { it.day == today }

    /** 아직 모르면 null이다. */
    val left: Int? get() = current?.left
    /** 오늘은 먼저 살펴보기를 더 할 수 없다. 물을 수 있는 횟수와 따로 세므로, 횟수를 다 썼어도 이것은 될 수 있다. */
    val looked get() = current?.looked == true

    fun tell(left: Int) = write(Seen(today, left, looked))
    fun tellLooked() = write(Seen(today, left, looked = true))

    @SuppressLint("UseKtx")
    private fun write(next: Seen) {
        seen = next
        saved.edit().putString("quota", "${next.day} ${next.left ?: "-"} ${if (next.looked) 1 else 0}").apply()
    }
}
