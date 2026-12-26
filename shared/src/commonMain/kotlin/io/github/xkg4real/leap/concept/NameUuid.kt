package io.github.xkg4real.leap.concept

private val shifts = intArrayOf(7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21)
// floor(2^32 * |sin(i + 1)|). 기기마다 sin의 끝자리가 달라질 수 있어 표로 적는다.
private val sines = (
    "d76aa478e8c7b756242070dbc1bdceeef57c0faf4787c62aa8304613fd469501698098d88b44f7afffff5bb1895cd7be6b901122fd987193a679438e49b40821" +
        "f61e2562c040b340265e5a51e9b6c7aad62f105d02441453d8a1e681e7d3fbc821e1cde6c33707d6f4d50d87455a14eda9e3e905fcefa3f8676f02d98d2a4c8a" +
        "fffa39428771f6816d9d6122fde5380ca4beea444bdecfa9f6bb4b60bebfbc70289b7ec6eaa127fad4ef308504881d05d9d4d039e6db99e51fa27cf8c4ac5665" +
        "f4292244432aff97ab9423a7fc93a039655b59c38f0ccc92ffeff47d85845dd16fa87e4ffe2ce6e0a30143144e0811a1f7537e82bd3af2352ad7d2bbeb86d391"
    ).chunked(8).map { it.toUInt(16).toInt() }.toIntArray()

/**
 * `java.util.UUID.nameUUIDFromBytes`와 같은 값. 안드로이드가 이미 저장한 제안의 이름을 두 앱이 똑같이 알아보게 한다.
 * 이름을 짧게 만드는 데만 쓴다. 비밀을 지키거나 위조를 막는 데 쓰지 않는다.
 */
internal fun nameUuid(text: String): String {
    val bytes = md5(text.encodeToByteArray())
    bytes[6] = (bytes[6].toInt() and 0x0f or 0x30).toByte()
    bytes[8] = (bytes[8].toInt() and 0x3f or 0x80).toByte()
    val hex = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    return listOf(hex.substring(0, 8), hex.substring(8, 12), hex.substring(12, 16), hex.substring(16, 20), hex.substring(20)).joinToString("-")
}

private fun md5(message: ByteArray): ByteArray {
    val blocks = (message.size + 8) / 64 + 1
    val padded = message.copyOf(blocks * 64)
    padded[message.size] = 0x80.toByte()
    val bits = message.size * 8L
    for (i in 0 until 8) padded[padded.size - 8 + i] = (bits ushr (8 * i)).toByte()
    val state = intArrayOf(0x67452301, 0xefcdab89.toInt(), 0x98badcfe.toInt(), 0x10325476)
    for (block in 0 until blocks) {
        val words = IntArray(16) { word ->
            (0 until 4).fold(0) { sum, i -> sum or ((padded[block * 64 + word * 4 + i].toInt() and 0xff) shl (8 * i)) }
        }
        var (a, b, c, d) = state
        for (i in 0 until 64) {
            val (mix, word) = when (i / 16) {
                0 -> (b and c or (b.inv() and d)) to i
                1 -> (d and b or (d.inv() and c)) to (5 * i + 1) % 16
                2 -> (b xor c xor d) to (3 * i + 5) % 16
                else -> (c xor (b or d.inv())) to (7 * i) % 16
            }
            val turned = (a + mix + sines[i] + words[word]).rotateLeft(shifts[i / 16 * 4 + i % 4])
            a = d
            d = c
            c = b
            b += turned
        }
        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
    }
    return ByteArray(16) { (state[it / 4] ushr (8 * (it % 4))).toByte() }
}
