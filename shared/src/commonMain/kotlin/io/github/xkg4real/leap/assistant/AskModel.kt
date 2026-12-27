package io.github.xkg4real.leap.assistant

import kotlin.io.encoding.Base64
import kotlin.math.exp
import kotlin.math.sqrt

/** 문장의 뜻 코드를 고르는 작은 선형 모델과 이름 자리를 찾는 모델. 계산 순서는 spec.md 를 따른다. 기기 안에서만 돈다. */
internal class AskModel private constructor(private val intent: ByteArray, private val names: ByteArray) {
    /** 코드 번호(codes.tsv 순서)와 확률 */
    data class Guess(val code: Int, val probability: Double)

    private val bits = intent[4].toInt()
    val codeCount: Int = intent[5].toInt()
    private val scale = FloatArray(codeCount) { float(intent, 8 + 4 * it) }
    private val bias = FloatArray(codeCount) { float(intent, 8 + 4 * (codeCount + it)) }
    private val body = 8 + 8 * codeCount

    private val nameBits = names[4].toInt()
    private val nameScale = float(names, 8)
    private val nameBias = float(names, 12)
    private val nameSwitch = float(names, 16)

    /** 확률이 높은 순서로 [top]개. 글자가 하나도 남지 않는 문장이면 빈 목록. */
    fun read(text: String, top: Int = 3): List<Guess> {
        val features = features(text, bits)
        if (features.isEmpty()) return emptyList()
        val score = scores(sums(features), features.size)
        val high = score.max()
        val weight = DoubleArray(codeCount) { exp(score[it] - high) }
        val total = weight.sum()
        return weight.indices.sortedByDescending { weight[it] }.take(top).map { Guess(it, weight[it] / total) }
    }

    fun scores(sums: IntArray, count: Int): DoubleArray {
        val length = sqrt(maxOf(1, count).toDouble())
        return DoubleArray(codeCount) { bias[it] + scale[it].toDouble() * sums[it] / length }
    }

    /** 특징마다 4비트 무게를 코드별로 더한다. */
    fun sums(features: IntArray): IntArray {
        val out = IntArray(codeCount)
        for (feature in features) {
            var at = feature * codeCount
            for (code in 0 until codeCount) {
                val pair = intent[body + (at shr 1)].toInt()
                out[code] += (if (at and 1 == 0) pair and 15 else (pair shr 4) and 15) - 7
                at++
            }
        }
        return out
    }

    /** 문장 안의 이름들. 앞에서부터 차례대로. */
    fun names(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val inside = path(gains(text))
        val out = mutableListOf<String>()
        var i = 0
        while (i < inside.size) {
            if (!inside[i]) { i++; continue }
            var end = i
            while (end < inside.size && inside[end]) end++
            val name = text.substring(i, end).trim()
            if (name.isNotEmpty()) out += name
            i = end
        }
        return out
    }

    /** 글자마다 이름 안쪽일 정도. 0보다 크면 안쪽에 가깝다. */
    private fun gains(text: String): DoubleArray {
        val chars = keepLength(text)
        return DoubleArray(chars.size) { i ->
            var sum = 0
            nameFeatures(chars, i) { sum += names[20 + index(it, nameBits)] }
            nameBias + nameScale.toDouble() * sum
        }
    }

    /** [word]가 이 문장에서 이름으로 쓰였을 정도. 글자마다의 정도를 평균한다. 문장에 없는 말이면 null이다. */
    fun nameLike(text: String, word: String): Double? {
        val at = text.indexOf(word)
        return if (word.isEmpty() || at < 0) null else gains(text).slice(at until at + word.length).average()
    }

    /** 안팎이 바뀔 때마다 [nameSwitch]를 깎아 합이 가장 큰 길 */
    private fun path(gain: DoubleArray): BooleanArray {
        val fromIn = BooleanArray(gain.size)
        val stayIn = BooleanArray(gain.size)
        var outside = 0.0
        var inside = gain[0] - nameSwitch
        for (i in 1 until gain.size) {
            fromIn[i] = inside - nameSwitch > outside
            stayIn[i] = inside >= outside - nameSwitch
            val nextOutside = maxOf(outside, inside - nameSwitch)
            inside = maxOf(inside, outside - nameSwitch) + gain[i]
            outside = nextOutside
        }
        val out = BooleanArray(gain.size)
        var state = inside > outside
        for (i in gain.indices.reversed()) {
            out[i] = state
            state = if (state) stayIn[i] else fromIn[i]
        }
        return out
    }

    companion object {
        /** 처음 쓸 때 한 번 푼다. 화면을 그리는 곳이 아닌 데서 부른다. */
        val shared: AskModel by lazy { AskModel(join(AskIntentData.parts), join(AskNamesData.parts)) }

        private const val PRIME = 16777619
        private const val START = -2128831035 // 2166136261
        private const val MIX = -1640531535 // 0x9E3779B1
        private const val SPACE = 32
        private val FIRST = intArrayOf(
            0x3131, 0x3132, 0x3134, 0x3137, 0x3138, 0x3139, 0x3141, 0x3142, 0x3143, 0x3145,
            0x3146, 0x3147, 0x3148, 0x3149, 0x314A, 0x314B, 0x314C, 0x314D, 0x314E,
        )
        private val LAST = intArrayOf(
            0, 0x3131, 0x3132, 0x3133, 0x3134, 0x3135, 0x3136, 0x3137, 0x3139, 0x313A, 0x313B, 0x313C, 0x313D, 0x313E,
            0x313F, 0x3140, 0x3141, 0x3142, 0x3144, 0x3145, 0x3146, 0x3147, 0x3148, 0x314A, 0x314B, 0x314C, 0x314D, 0x314E,
        )

        /** 이름 모델이 보는 창: 시작 자리, 길이 */
        private val WINDOWS = intArrayOf(
            -1, 1, 0, 1, 1, 1, -2, 2, -1, 2, 0, 2, 1, 2, -3, 3, -2, 3, -1, 3, 0, 3, 1, 3,
            -3, 4, -2, 4, -1, 4, 0, 4, 2, 2, 2, 3, 1, 4, -4, 3, -4, 4,
        )

        private fun join(parts: List<String>): ByteArray {
            val pieces = parts.map { Base64.decode(it) }
            val out = ByteArray(pieces.sumOf { it.size })
            var at = 0
            for (piece in pieces) { piece.copyInto(out, at); at += piece.size }
            return out
        }

        private fun float(from: ByteArray, at: Int): Float {
            var value = 0
            for (i in 3 downTo 0) value = (value shl 8) or (from[at + i].toInt() and 255)
            return Float.fromBits(value)
        }

        private fun kept(c: Int): Boolean = c in 97..122 || c in 0xAC00..0xD7A3 || c in 0x3131..0x3163
        private fun lower(c: Int): Int = if (c in 65..90) c + 32 else c
        private fun digit(c: Char): Boolean = c in '0'..'9'
        private fun step(hash: Int, value: Int): Int = (hash xor value) * PRIME
        private fun seed(kind: Int): Int = (START xor kind) * PRIME
        private fun index(hash: Int, bits: Int): Int = ((hash xor (hash ushr 15)) * MIX) ushr (32 - bits)

        fun normalize(text: String): IntArray {
            val out = ArrayList<Int>(text.length + 2)
            out += SPACE
            var i = 0
            while (i < text.length) {
                if (digit(text[i])) {
                    i++
                    while (i < text.length && (digit(text[i]) || (text[i] == ',' || text[i] == '.') && i + 1 < text.length && digit(text[i + 1]))) i++
                    out += 48
                    continue
                }
                val c = lower(text[i].code)
                if (kept(c)) out += c else if (out.last() != SPACE) out += SPACE
                i++
            }
            if (out.last() != SPACE) out += SPACE
            return out.toIntArray()
        }

        private fun letters(chars: IntArray): IntArray {
            val out = ArrayList<Int>(chars.size * 3)
            for (c in chars) {
                val s = c - 0xAC00
                if (s in 0 until 11172) {
                    out += FIRST[s / 588]
                    out += 0x314F + s % 588 / 28
                    if (s % 28 != 0) out += LAST[s % 28]
                } else {
                    out += c
                }
            }
            return out.toIntArray()
        }

        /** 겹치지 않는 특징 번호, 작은 순서 */
        fun features(text: String, bits: Int): IntArray {
            val chars = normalize(text)
            val seen = HashSet<Int>()
            grams(chars, 1, 1, 3) { seen += index(it, bits) }
            grams(letters(chars), 2, 2, 6) { seen += index(it, bits) }
            return seen.toIntArray().apply { sort() }
        }

        private inline fun grams(chars: IntArray, kind: Int, low: Int, high: Int, use: (Int) -> Unit) {
            for (i in chars.indices) {
                var hash = seed(kind)
                for (n in 1..high) {
                    if (i + n > chars.size) break
                    hash = step(hash, chars[i + n - 1])
                    if (n >= low && !(n == 1 && chars[i] == SPACE)) use(hash)
                }
            }
        }

        /** 길이를 바꾸지 않는 다듬기 */
        private fun keepLength(text: String): IntArray = IntArray(text.length) {
            val c = lower(text[it].code)
            if (c in 48..57) 48 else if (kept(c)) c else SPACE
        }

        private inline fun nameFeatures(chars: IntArray, i: Int, use: (Int) -> Unit) {
            for (w in 0 until WINDOWS.size / 2) {
                var hash = seed(10 + w)
                for (k in 0 until WINDOWS[2 * w + 1]) {
                    val at = i + WINDOWS[2 * w] + k
                    hash = step(hash, if (at < 0) 1 else if (at >= chars.size) 2 else chars[at])
                }
                use(hash)
            }
            var start = i
            while (start > 0 && chars[start - 1] != SPACE) start--
            var end = i
            while (end < chars.size && chars[end] != SPACE) end++
            if (chars[i] != SPACE) {
                use(run(50, chars, start, end))
                use(run(51, chars, start, i + 1))
                use(run(52, chars, i, end))
                use(step(step(seed(53), minOf(i - start, 5)), minOf(end - i, 6)))
            }
            var next = end
            while (next < chars.size && chars[next] == SPACE) next++
            var stop = next
            while (stop < chars.size && chars[stop] != SPACE) stop++
            use(run(54, chars, next, stop))
            use(run(55, chars, next, minOf(stop, next + 2)))
        }

        private fun run(kind: Int, chars: IntArray, from: Int, to: Int): Int {
            var hash = seed(kind)
            for (i in from until to) hash = step(hash, chars[i])
            return hash
        }
    }
}
