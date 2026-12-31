package app.phonedive

/*
 * نفرتيتي (Nefertiti) planner.
 *
 * This file is part of a modified version of PhoneDive (https://github.com/tamtom/phonedive),
 * Copyright (C) 2026 Omar Altamimi, licensed GNU GPLv3 with Section 7(b) attribution terms.
 * The modification adds a first-party AI provider that talks to Ahmed Mohamed's own engine
 * («نفرتيتي») through its own gateway. See NOTICE-NEFERTITI.md.
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

/**
 * Talks to «نفرتيتي»'s own gateway. The gateway is a small JSON API over HTTPS:
 *
 *   POST /api/login  {"code": "..."}                        -> sets the session cookie
 *   POST /api/chat   {"text": "...", "chat_id": "...", "client_msg_id": "..."}
 *                    -> {"reply": "..."} or {"pending": true, "request_id": "..."}
 *   GET  /api/poll?request_id=...                            -> {"done": true, "reply": "..."}
 *
 * The engine answers in text. It has no image or realtime-voice endpoint yet, so the screen reaches
 * it as the accessibility text the app already writes into the turn, and the reply is spoken by the
 * app's own text-to-speech. Nothing here falls back to another model: if the engine is offline the
 * task fails and says so, as Ahmed asked.
 */
class NefertitiPlanner(
    private val baseUrl: String,
    private val code: String,
) : Planner {
    override val name = "nefertiti"

    private var cookie: String? = null
    private val chatId = "phonedive-" + UUID.randomUUID().toString().take(8)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    override suspend fun stream(turn: Turn, onText: (String) -> Unit) {
        val prompt = buildString {
            append(turn.system.trim())
            append("\n\n---\n\n")
            append(turn.text.trim())
        }
        val reply = ask(prompt)
        if (reply.isBlank()) throw PlannerError("نفرتيتي رجّعت رد فاضي")
        onText(reply)
    }

    override suspend fun warm(system: String) {
        if (code.isBlank()) return
        runCatching { withContext(Dispatchers.IO) { ensureSession() } }
    }

    private suspend fun ask(text: String): String {
        ensureSession()
        val payload = JSONObject()
            .put("text", text)
            .put("chat_id", chatId)
            .put("client_msg_id", UUID.randomUUID().toString())
        val first = runCatching { call("POST", "/api/chat", payload) }
            .getOrElse { e ->
                if (e !is PlannerError) throw e
                // A stale session answers 401: log in again once, then retry the same message.
                cookie = null
                ensureSession()
                call("POST", "/api/chat", payload)
            }
        first.optStringOrNull("reply")?.takeIf { it.isNotBlank() }?.let { return it }
        if (first.optBoolean("engine_offline")) throw PlannerError(OFFLINE)
        val requestId = first.optStringOrNull("request_id")
        if (requestId.isNullOrBlank()) {
            if (first.optBoolean("pending")) throw PlannerError("نفرتيتي استلمت الرسالة من غير رقم متابعة")
            throw PlannerError("نفرتيتي مرحّشت رد")
        }
        return poll(requestId)
    }

    private suspend fun poll(requestId: String): String {
        val deadline = System.currentTimeMillis() + MAX_WAIT_MS
        var interval = 1200L
        val encoded = URLEncoder.encode(requestId, "UTF-8")
        while (System.currentTimeMillis() < deadline) {
            delay(interval)
            interval = 2200L
            val res = call("GET", "/api/poll?request_id=" + encoded, null)
            if (res.optBoolean("done")) {
                res.optStringOrNull("reply")?.takeIf { it.isNotBlank() }?.let { return it }
            }
            val state = res.optStringOrNull("state")
            if (state == "failed" || state == "expired") throw PlannerError("نفرتيتي مقدرتش ترد على الرسالة دي")
            if (res.optBoolean("engine_offline")) throw PlannerError(OFFLINE)
        }
        throw PlannerError("محرك نفرتيتي اتأخر أكتر من ٣ دقايق")
    }

    private suspend fun ensureSession() {
        if (cookie != null) return
        val res = call("POST", "/api/login", JSONObject().put("code", code.trim()))
        if (cookie == null) throw PlannerError("مش قادر أفتح جلسة مع نفرتيتي")
        if (!res.optBoolean("ok")) throw PlannerError("كود نفرتيتي اترفض — اكتبه تاني من الإعدادات")
    }

    private suspend fun call(method: String, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url(baseUrl.trimEnd('/') + path)
                .header("Accept", "application/json")
            cookie?.let { builder.header("Cookie", it) }
            if (method == "POST") {
                builder.post((body ?: JSONObject()).toString().toRequestBody(jsonMedia))
            } else {
                builder.get()
            }
            Http.cloud.newCall(builder.build()).execute().use { res ->
                sessionFrom(res.headers.values("Set-Cookie"))?.let { cookie = it }
                val text = res.body?.string().orEmpty()
                if (res.code == 401) {
                    cookie = null
                    throw PlannerError("كود نفرتيتي غلط أو الجلسة انتهت — اكتبه تاني من الإعدادات")
                }
                if (!res.isSuccessful) throw PlannerError("نفرتيتي HTTP ${res.code} ${text.take(160)}".trim())
                runCatching { JSONObject(text) }
                    .getOrElse { throw PlannerError("رد نفرتيتي مش مفهوم") }
            }
        }

    private fun sessionFrom(setCookies: List<String>): String? {
        val pairs = setCookies.mapNotNull { raw ->
            val pair = raw.substringBefore(';').trim()
            if (pair.isEmpty() || !pair.contains('=')) null else pair
        }
        return pairs.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private companion object {
        const val MAX_WAIT_MS = 180_000L
        const val OFFLINE = "محرك نفرتيتي مش متصل دلوقتي — الرسالة محفوظة وهيرد عليها أول ما يتصل"
    }
}
