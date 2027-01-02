package io.github.xkg4real.leap.followup

import android.content.Context
import io.github.xkg4real.leap.concept.ForecastHistory
import io.github.xkg4real.leap.concept.LivingSample
import io.github.xkg4real.leap.date.YearMonth
import org.json.JSONArray

/** 이 기기에만 저장한다. 명세서 원문, 결제처, 개별 거래, 가상 구매 조건은 기록하지 않는다. */
internal object ForecastStore {
    private val file = PrivateFile("forecast.v1", "leap.forecast.v1")

    @Synchronized
    fun read(context: Context): ForecastHistory {
        val rows = JSONArray(file.read(context) ?: return ForecastHistory())
        require(rows.length() <= 24)
        return ForecastHistory(List(rows.length()) { index ->
            val row = rows.getJSONArray(index)
            require(row.length() in 3..4)
            LivingSample(YearMonth.parse(row.getString(0)), row.getString(1).toLong(), row.getString(2).toLong(),
                if (row.length() == 4) row.getString(3).toLong() else null)
        })
    }

    @Synchronized
    fun save(context: Context, before: ForecastHistory, next: ForecastHistory) {
        check(read(context) == before)
        val rows = JSONArray()
        for (s in next.samples) {
            val row = JSONArray().put(s.month.toString()).put(s.planned.toString()).put(s.predicted.toString())
            s.actual?.let { row.put(it.toString()) }
            rows.put(row)
        }
        file.write(context, rows.toString())
        check(read(context) == next)
    }

    @Synchronized
    fun clear(context: Context) = file.delete(context)
}
