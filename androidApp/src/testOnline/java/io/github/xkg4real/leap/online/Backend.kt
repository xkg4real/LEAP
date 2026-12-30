package io.github.xkg4real.leap.online

import com.sun.net.httpserver.HttpServer
import io.github.xkg4real.leap.gate.AiGate
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 회사 키 서버를 대신해 이 컴퓨터에서 답한다. 나간 요청을 모두 적어 둔다. 답의 모양은 ml/steps.json과 같다. */
internal class Backend : AutoCloseable {
    val sent = CopyOnWriteArrayList<Pair<String, String>>()
    /** 비서에게 나간 본문. */
    val asked get() = sent.filter { it.first == "/v1/agent" }.map { it.second }
    val bodies get() = asked.map(::JSONObject)
    /** 비서의 요청에 차례대로 하는 답. 다 쓰면 마지막 것을 거듭 쓴다. */
    val replies = CopyOnWriteArrayList<Pair<Int, String>>()
    /** 이만큼 받은 뒤의 요청에는 [open]할 때까지 답하지 않는다. */
    @Volatile var hold = Int.MAX_VALUE
    private val gate = CountDownLatch(1)
    fun open() = gate.countDown()
    @Volatile var session = 200
    /** 세션과 함께 휴대폰에 맡기는 글. */
    @Volatile var since = "first"

    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { call ->
            val path = call.requestURI.path
            val body = call.requestBody.readBytes().decodeToString()
            val order: Int
            synchronized(sent) {
                sent += path to body
                order = asked.size
            }
            val (status, text) = when (path) {
                "/v1/session" -> session to """{"token": "t", "expires_in": 900, "since": "$since"}"""
                "/v1/route" -> 200 to """{"intent": "TOTAL", "service": "none", "period": "none"}"""
                else -> {
                    if (order > hold) gate.await(20, TimeUnit.SECONDS)
                    replies[minOf(order, replies.size) - 1]
                }
            }
            val bytes = text.encodeToByteArray()
            // 앱이 먼저 끊었으면 답할 곳이 없다.
            runCatching {
                call.sendResponseHeaders(status, bytes.size.toLong().takeIf { it > 0 } ?: -1)
                call.responseBody.use { it.write(bytes) }
            }
        }
        start()
    }

    @Volatile var port = server.address.port
    fun connect(to: URL) = URL("http://127.0.0.1:$port${to.path}").openConnection() as HttpURLConnection
    val gateway = AiGate("https://api.example.com", listOf("openai"), { "0f8fad5b-d9cb-469f-a165-70867728950e" }, { "proof" }, { null }, {}, connect = ::connect, rest = 1)

    fun calls(vararg calls: Triple<String, String, String>, left: Int = 19, resets: Int = 43_200) = apply { replies += 200 to JSONObject().put("state", "state_${replies.size + 1}")
        .put("calls", JSONArray(calls.map { (id, name, arguments) -> JSONObject().put("id", id).put("name", name).put("arguments", arguments) })).put("left", left).put("resets_in", resets).toString() }
    fun says(text: String, left: Int = 19, resets: Int = 43_200) = apply { replies += 200 to JSONObject().put("state", "state_${replies.size + 1}").put("says", text).put("left", left).put("resets_in", resets).toString() }
    /** 하루가 지나면 풀리는 것에만 남은 시간이 있다. */
    fun fails(status: Int, code: String, resets: Int = 43_200) = apply { replies += status to if (code.startsWith("daily") || code.startsWith("monthly")) """{"code":"$code","resets_in":$resets}""" else """{"code":"$code"}""" }

    override fun close() {
        open()
        server.stop(0)
        pool.shutdownNow()
    }
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
