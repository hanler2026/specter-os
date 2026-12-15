package com.spectreos.social.data

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One authenticated Supabase Realtime channel for an open conversation. */
class SpectreRealtimeChat(
    private val client: OkHttpClient,
    private val realtimeUrl: String,
    private val anonKey: String,
    private val conversationId: String,
    private val userId: String,
    private val accessToken: () -> String?,
    private val refreshAccessToken: () -> String?,
    private val onSubscribed: () -> Unit,
    private val onMessageChange: () -> Unit,
    private val onReadStateChange: () -> Unit,
    private val onTyping: (String, Boolean) -> Unit,
    private val onError: (String) -> Unit
) : Closeable {
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "spectre-chat-realtime").apply { isDaemon = true }
    }
    private val sequence = AtomicInteger(0)
    private val topic = "realtime:chat:$conversationId"
    private val joinRef = "1"
    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed = false
    @Volatile private var joined = false
    @Volatile private var reconnectPending = false
    private var heartbeatTask: ScheduledFuture<*>? = null
    private var tokenRefreshTask: ScheduledFuture<*>? = null
    @Volatile private var lastTypingSentAt = 0L

    init { connect(forceRefresh = false) }

    private fun connect(forceRefresh: Boolean) {
        if (closed) return
        if (forceRefresh) refreshAccessToken()
        val socketUrl = realtimeUrl.trimEnd('/') +
            "/realtime/v1/websocket?apikey=${URLEncoder.encode(anonKey, "UTF-8")}&vsn=1.0.0"
        val request = Request.Builder().url(socketUrl).build()
        client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closed) { webSocket.close(1000, "Conversation closed"); return }
                socket = webSocket
                joined = false
                reconnectPending = false
                sendJoin(webSocket)
                startHeartbeat()
                startTokenRefresh()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val packet = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (packet.optString("event")) {
                    "phx_reply" -> {
                        val payload = packet.optJSONObject("payload") ?: return
                        if (payload.optString("status") == "ok") {
                            val wasJoined = joined
                            joined = true
                            if (!wasJoined) onSubscribed()
                        }
                        else {
                            val reason = payload.optJSONObject("response")?.optString("reason").orEmpty()
                            if (reason.isNotBlank()) onError("Live chat is reconnecting: $reason")
                            if (reason.contains("expired", ignoreCase = true)) reconnect(forceRefresh = true)
                        }
                    }
                    "postgres_changes" -> {
                        val table = packet.optJSONObject("payload")?.optJSONObject("data")?.optString("table")
                        if (table == "messages") onMessageChange()
                        else if (table == "conversation_members") onReadStateChange()
                    }
                    "broadcast" -> {
                        val payload = packet.optJSONObject("payload") ?: return
                        if (payload.optString("event") == "typing") {
                            val data = payload.optJSONObject("payload") ?: return
                            val remoteUser = data.optString("user_id")
                            if (remoteUser.isNotBlank() && remoteUser != userId) {
                                onTyping(remoteUser, data.optBoolean("is_typing"))
                            }
                        }
                    }
                    "phx_error", "phx_close" -> reconnect(forceRefresh = true)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!closed) {
                    onError("Live chat disconnected; reconnecting.")
                    reconnect(forceRefresh = true)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!closed) reconnect(forceRefresh = true)
            }
        })
    }

    private fun sendJoin(webSocket: WebSocket) {
        val messagesChange = JSONObject()
            .put("event", "*")
            .put("schema", "public")
            .put("table", "messages")
            .put("filter", "conversation_id=eq.$conversationId")
        val membersChange = JSONObject()
            .put("event", "UPDATE")
            .put("schema", "public")
            .put("table", "conversation_members")
            .put("filter", "conversation_id=eq.$conversationId")
        val config = JSONObject()
            .put("broadcast", JSONObject().put("ack", false).put("self", false))
            .put("presence", JSONObject().put("enabled", false))
            .put("postgres_changes", JSONArray().put(messagesChange).put(membersChange))
            .put("private", true)
        val payload = JSONObject()
            .put("config", config)
            .put("access_token", accessToken().orEmpty())
        sendPacket(webSocket, topic, "phx_join", payload, joinRef, joinRef)
    }

    private fun startHeartbeat() {
        heartbeatTask?.cancel(false)
        heartbeatTask = scheduler.scheduleAtFixedRate({
            if (!closed) socket?.let {
                sendPacket(it, "phoenix", "heartbeat", JSONObject(), sequence.incrementAndGet().toString(), null)
            }
        }, 20, 20, TimeUnit.SECONDS)
    }

    private fun startTokenRefresh() {
        tokenRefreshTask?.cancel(false)
        tokenRefreshTask = scheduler.scheduleAtFixedRate({
            if (!closed && joined) {
                val token = refreshAccessToken().orEmpty()
                if (token.isNotBlank()) {
                    socket?.let {
                        sendPacket(it, topic, "access_token", JSONObject().put("access_token", token), sequence.incrementAndGet().toString(), joinRef)
                    }
                }
            }
        }, 25, 25, TimeUnit.MINUTES)
    }

    fun sendTyping(isTyping: Boolean) {
        if (!joined || closed) return
        val now = System.currentTimeMillis()
        if (isTyping && now - lastTypingSentAt < 1200) return
        lastTypingSentAt = now
        val payload = JSONObject()
            .put("event", "typing")
            .put("payload", JSONObject().put("user_id", userId).put("is_typing", isTyping))
        socket?.let { sendPacket(it, topic, "broadcast", payload, sequence.incrementAndGet().toString(), joinRef) }
    }

    private fun sendPacket(
        webSocket: WebSocket,
        packetTopic: String,
        event: String,
        payload: JSONObject,
        ref: String,
        packetJoinRef: String?
    ) {
        val packet = JSONObject()
            .put("topic", packetTopic)
            .put("event", event)
            .put("payload", payload)
            .put("ref", ref)
        if (packetJoinRef != null) packet.put("join_ref", packetJoinRef)
        webSocket.send(packet.toString())
    }

    private fun reconnect(forceRefresh: Boolean) {
        if (closed || reconnectPending) return
        reconnectPending = true
        joined = false
        heartbeatTask?.cancel(false)
        tokenRefreshTask?.cancel(false)
        socket?.cancel()
        scheduler.schedule({
            reconnectPending = false
            connect(forceRefresh)
        }, if (forceRefresh) 2 else 1, TimeUnit.SECONDS)
    }

    override fun close() {
        if (closed) return
        closed = true
        joined = false
        heartbeatTask?.cancel(false)
        tokenRefreshTask?.cancel(false)
        socket?.let { sendPacket(it, topic, "phx_leave", JSONObject(), sequence.incrementAndGet().toString(), joinRef); it.close(1000, "Conversation closed") }
        scheduler.shutdownNow()
    }
}
