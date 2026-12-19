package com.example.sahulat.assist

import android.os.SystemClock
import com.example.sahulat.guidance.Fare
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.EmptyCoroutineContext

internal data class AssistReply(
    val outcome: String, val decision: AssistDecision? = null, val conversation: Boolean = false,
    val screenReference: String? = null,
)

internal class AssistClient {
    private class AccessDenied : IOException()
    private val executor = Executors.newFixedThreadPool(2)
    @Volatile private var legacyServer: String? = null
    @Volatile private var nonContextualServer: String? = null
    @Volatile private var conversationServer: String? = null

    suspend fun ask(
        settings: AssistSettings.Connection,
        query: String,
        language: String,
        sessionId: String,
        version: Int,
        screen: AssistContext,
        memory: AssistMemory,
        log: (String) -> Unit,
        general: ScreenEvidence? = null,
    ): AssistReply = suspendCancellableCoroutine { continuation ->
        val requestId = UUID.randomUUID().toString()
        val activeConnection = AtomicReference<HttpURLConnection?>()
        val future = executor.submit {
            val started = System.nanoTime()
            val reply = try {
                fun post(extended: Boolean, contextual: Boolean, withHistory: Boolean = false): Pair<Int, JSONObject?> {
                    val path = if (settings.token == null) "/guest/assist" else "/assist"
                    val connection = URI(settings.url + path).toURL().openConnection() as HttpURLConnection
                    activeConnection.set(connection)
                    try {
                        if (!continuation.isActive) throw IOException()
                        val body = requestBody(requestId, sessionId, version, query, language, screen, memory,
                            extended, contextual, general, withHistory)
                        connection.requestMethod = "POST"
                        connection.connectTimeout = 2_000
                        connection.readTimeout = 7_500
                        connection.instanceFollowRedirects = false
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.setRequestProperty("X-Sahulat-Conversation",
                            if (withHistory) "4" else if (contextual) "3" else "2")
                        connection.setRequestProperty("X-Sahulat-Trace", "1")
                        settings.token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                        val bytes = body.toString().toByteArray(Charsets.UTF_8)
                        connection.setFixedLengthStreamingMode(bytes.size)
                        connection.outputStream.use { it.write(bytes) }
                        val status = connection.responseCode
                        return status to if (status == 200) connection.inputStream.use { stream ->
                            val data = ByteArray(8193)
                            var size = 0
                            while (size < data.size) {
                                val read = stream.read(data, size, data.size - size)
                                if (read == -1) break
                                size += read
                            }
                            if (size == data.size) throw IOException()
                            JSONObject(String(data, 0, size, Charsets.UTF_8))
                        } else null
                    } finally {
                        activeConnection.compareAndSet(connection, null)
                        connection.disconnect()
                    }
                }
                val contextual = nonContextualServer != settings.url
                val extended = (contextual || screen.rides.isNotEmpty() || memory.previousAnswer != null) &&
                    legacyServer != settings.url
                var (status, response) = post(extended, contextual,
                    contextual && conversationServer == settings.url && memory.turns.isNotEmpty())
                if (status == 422 && (general != null || !screen.screen.onlineSupported || screen.screen == InDriveScreen.UNKNOWN)) {
                    log("AI request $requestId HTTP 422 screen_context")
                    if (continuation.isActive) continuation.resume(AssistReply("incompatible"))
                    return@submit
                }
                if (status == 422 && contextual && continuation.isActive) {
                    val retry = post(extended, false)
                    status = retry.first
                    response = retry.second
                    if (status == 200) nonContextualServer = settings.url
                }
                if (status == 422 && extended && continuation.isActive) {
                    val retry = post(false, false)
                    status = retry.first
                    response = retry.second
                    if (status == 200) {
                        legacyServer = settings.url
                        if (contextual) nonContextualServer = settings.url
                    }
                }
                if (status == 401 || status == 403) throw AccessDenied()
                if (status == 404 && settings.token == null) {
                    log("AI request $requestId HTTP 404 guest_route")
                    if (continuation.isActive) continuation.resume(AssistReply("guest_disabled"))
                    return@submit
                }
                if (status == 429) {
                    if (continuation.isActive) continuation.resume(AssistReply("limited"))
                    return@submit
                }
                if (response == null) {
                    log("AI request " + requestId + " HTTP " + status)
                    throw IOException()
                }
                if (response.optInt("conversation_api") >= 4) conversationServer = settings.url
                else if (conversationServer == settings.url) conversationServer = null
                val trace = response.optJSONObject("diagnostics")
                if (trace != null) {
                    val provider = trace.optString("provider").takeIf { it in setOf("gemini", "groq") }
                    val result = trace.optString("result").takeIf { it.matches(Regex("[a-z_]{1,32}")) }
                    log("AI request $requestId provider=$provider attempts=${trace.optInt("attempts")} result=$result")
                }
                val parsed = runCatching { parseReply(response, requestId, sessionId, version, screen, query, general) }
                    .getOrElse { AssistReply("invalid") }
                if (parsed.outcome == "offline") when (trace?.optString("result")) {
                    "quota" -> AssistReply("limited")
                    "ungrounded", "invalid_response", "truncated" -> AssistReply("invalid")
                    "timeout" -> AssistReply("timeout")
                    else -> parsed
                } else parsed
            } catch (_: AccessDenied) {
                AssistReply("access")
            } catch (error: Exception) {
                if (continuation.isActive) log("AI request " + requestId + " failed " + error.javaClass.simpleName)
                AssistReply("offline")
            }
            if (continuation.isActive) {
                log("AI request " + requestId + " " + reply.outcome + " " +
                    ((System.nanoTime() - started) / 1_000_000) + "ms")
                continuation.resume(reply)
            }
        }
        continuation.invokeOnCancellation {
            future.cancel(true)
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { activeConnection.get()?.disconnect() })
        }
    }

    fun close() { executor.shutdownNow() }

    private fun requestBody(
        requestId: String, sessionId: String, version: Int, query: String, language: String,
        screen: AssistContext, memory: AssistMemory, extended: Boolean, contextual: Boolean, general: ScreenEvidence?,
        withHistory: Boolean,
    ) = JSONObject()
        .put("request_id", requestId).put("session_id", sessionId).put("screen_version", version)
        .put("query", query).put("language", language)
        .put("context", JSONObject()
            .put("screen", if (screen.screen.onlineSupported) screen.screen.name else "UNKNOWN")
            .put("phase", screen.phase.name).put("goal", screen.goal.name)
            .put("mode", screen.mode.name).put("controls", JSONArray(screen.controls.filter { it.onlineSupported }.map { it.name }))
            .putNullable("focused", screen.focused?.takeIf { it.onlineSupported }?.name).putNullable("payment", screen.payment)
            .putNullable("auto_accept", screen.autoAccept).putNullable("current_fare", screen.fare?.json())
            .put("rides", JSONArray(screen.rides.map {
                JSONObject().put("id", it.id).put("vehicle", it.vehicle.name).put("ac", it.ac.name)
                    .put("visible", it.visible).put("selected", it.selected).putNullable("fare", it.fare?.json())
                    .apply {
                        if (extended) {
                            putNullable("category", it.category)
                            putNullable("passengers", it.passengers)
                            putNullable("eta_minutes", it.etaMinutes)
                        }
                    }
            })).apply {
                if (general != null) {
                    put("screen_age_ms", (SystemClock.elapsedRealtime() - general.observedAt).coerceIn(0, 3000))
                    put("screen_items", JSONArray(general.shareable.map {
                        JSONObject().put("id", it.id).put("topic", it.topic?.name).put("role", it.role.name)
                            .put("enabled", it.enabled).put("selected", it.selected)
                            .put("pointable", it.canPoint && it.topic !in consequentialTopics)
                            .putNullable("group", it.group)
                            .putNullable("pickup_minutes", it.value.takeIf { _ -> it.topic == ScreenTopic.PICKUP })
                            .putNullable("fare_pkr", it.value.takeIf { _ -> it.topic == ScreenTopic.DISPLAYED_FARE })
                    }))
                }
            })
        .put("memory", JSONObject()
            .putNullable("budget_pkr", memory.preferences.budgetPkr)
            .put("vehicle", memory.preferences.vehicle.name).put("ac_required", memory.preferences.acRequired)
            .put("recent_rides", JSONArray(memory.recentRides))
            .putNullable("recent_control", memory.recentControl?.takeIf { it.onlineSupported }?.name)
            .put("clarification", memory.clarification.name)
            .apply {
                if (extended) memory.previousAnswer?.takeIf(::safeExplanation)?.let { put("previous_answer", it) }
                if (contextual) put("journey", memory.journeyJson())
                if (withHistory) put("turns", JSONArray(memory.turns.map {
                    JSONObject().put("question", it.question).put("answer", it.answer)
                }))
            })

    private fun AssistMemory.journeyJson() = JSONObject()
        .put("active", journey.active)
        .putNullable("destination", journey.destination?.name)
        .put("destination_confirmed", journey.destinationConfirmed)
        .put("destination_observed", journey.destinationObserved)
        .put("budget_flexible", preferences.budgetFlexible)
        .put("preferences", JSONArray(journey.preferences.map { it.name }))
        .putNullable("recommendation", lastRecommendation)
        .putNullable("ride_choice", journey.rideChoice)
        .putNullable("rejected_ride", journey.rejectedRide)
        .put("pending", journey.pending.name)
        .put("history", JSONArray(journey.history.filter { it.screen.onlineSupported }.map {
            JSONObject().put("kind", it.kind.name).put("intent", it.intent.name).put("screen", it.screen.name)
                .put("rides", JSONArray(it.rides)).putNullable("control", it.control?.takeIf { control -> control.onlineSupported }?.name)
        }))

    private fun parseReply(
        json: JSONObject, request: String, session: String, version: Int,
        screen: AssistContext, query: String, general: ScreenEvidence?,
    ): AssistReply {
        if (json.getString("request_id") != request || json.getString("session_id") != session ||
            json.getInt("screen_version") != version) return AssistReply("stale")
        return when (val outcome = json.getString("outcome")) {
            "private", "refused", "offline" -> AssistReply(outcome)
            "ok" -> {
                val value = json.getJSONObject("decision")
                val prose = (value.opt("answer") as? String)?.trim()?.takeIf(::safeExplanation)
                if (general != null || !screen.screen.onlineSupported || screen.screen == InDriveScreen.UNKNOWN) {
                    val answer = prose
                        ?: return AssistReply("invalid")
                    val requested = (value.opt("screen_ref") as? String)?.takeIf { id ->
                        general?.shareable?.singleOrNull { it.id == id && it.canPoint &&
                            it.topic !in consequentialTopics } != null
                    }
                    return AssistReply(outcome, AssistDecision(AssistIntent.ANSWER, explanation = answer),
                        screenReference = requested)
                }
                val decision = runCatching { parseDecision(value, screen, query, prose) }.getOrNull()
                    ?: prose?.let { AssistDecision(AssistIntent.ANSWER, explanation = it) }
                if (decision != null) AssistReply(outcome, decision, value.has("answer")) else AssistReply("invalid")
            }
            else -> AssistReply("invalid")
        }
    }

    private fun parseDecision(value: JSONObject, screen: AssistContext, query: String, prose: String?): AssistDecision? {
        val rides = value.getJSONArray("rides")
        if (rides.length() > 12) return null
        val journey = value.optJSONObject("journey")?.journeyUpdate()
        val rawRides = List(rides.length()) { rides.opt(it) as? String }
        val liveRides = rawRides.filterNotNull().filter { id -> screen.rides.any { it.id == id } }.distinct()
        if (journey?.action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE) &&
            rawRides.size != liveRides.size) return null
        val decision = AssistDecision(
            enumValueOf(value.getString("intent")),
            value.enum<GuidanceGoal>("goal"),
            value.get("budget_pkr").let { if (it == JSONObject.NULL) null else it as Int },
            value.get("clear_budget") as Boolean,
            value.enum<VehiclePreference>("vehicle"),
            value.get("ac_required").let { if (it == JSONObject.NULL) null else it as Boolean },
            (value.opt("target") as? String)?.let { name ->
                 screen.controls.firstOrNull { it.onlineSupported && it.name == name }
            },
            liveRides,
            value.get("cheaper_alternative") as Boolean,
            enumValueOf(value.getString("clarification")),
            prose,
            value.opt("pause_guidance") == true,
            value.opt("consider_without_ac") == true,
            journey = journey,
        )
        return decision.takeIf { it.grounded(screen, query) }
    }

    private fun JSONObject.putNullable(key: String, value: Any?) = put(key, value ?: JSONObject.NULL)
    private fun Fare.json() = JSONObject().put("amount", amount.toPlainString()).put("currency", currency)
        .put("kind", kind.name)
    private fun JSONObject.journeyUpdate() = JourneyUpdate(
        kind = enumValueOf(getString("kind")),
        action = enum<JourneyAction>("action") ?: JourneyAction.NONE,
        destination = enum<DestinationKind>("destination"),
        confirmDestination = opt("confirm_destination") == true,
        preferences = preferences("preferences"),
        removePreferences = preferences("remove_preferences"),
        budgetFlexible = opt("budget_flexible") as? Boolean,
        budgetDelta = opt("budget_delta") as? Int,
        hypothetical = opt("hypothetical") == true,
    )

    private fun JSONObject.preferences(key: String): Set<SoftPreference> {
        val values = optJSONArray(key) ?: return emptySet()
        return (0 until values.length()).map { enumValueOf<SoftPreference>(values.getString(it)) }.toSet()
    }
    private inline fun <reified T : Enum<T>> JSONObject.enum(key: String): T? =
        if (isNull(key)) null else enumValueOf<T>(get(key) as String)

    private companion object {
        val consequentialTopics = setOf(ScreenTopic.CANCEL, ScreenTopic.CONTACT, ScreenTopic.SHARE, ScreenTopic.PAYMENT)
    }
}
