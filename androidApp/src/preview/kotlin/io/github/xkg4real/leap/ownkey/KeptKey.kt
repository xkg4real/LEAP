package io.github.xkg4real.leap.ownkey

import android.content.Context
import io.github.xkg4real.leap.outside.LockedFile
import org.json.JSONObject

/** 사용자가 보관을 켰을 때만 있는 키. LEAP의 백업 파일에도 Android 백업에도 들어가지 않는다. */
internal class KeptKey(context: Context) {
    class Saved(val model: String, val key: String)

    private val file = LockedFile(context, "ai-key.v1", "leap.key.v1")

    /** 보관한 키가 없으면 null이다. 있는데 열지 못하면 예외를 던진다. */
    @Synchronized
    fun read(): Saved? = file.read()?.let { JSONObject(it.decodeToString(throwOnInvalidSequence = true)) }
        ?.let { Saved(it.getString("model"), it.getString("key")) }

    /** 열 수 없게 된 파일이 있어도 새로 보관할 수 있게 먼저 지운다. */
    @Synchronized
    fun write(saved: Saved) {
        file.clear()
        file.write(JSONObject().put("model", saved.model).put("key", saved.key).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() = file.clear()
}
