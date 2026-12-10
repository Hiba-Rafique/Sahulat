package com.example.sahulat.overlay

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.example.sahulat.R
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.GuidanceExplanations
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceSession
import com.example.sahulat.guidance.GuidanceStatus
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.InDriveGuidance
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.PaymentMethod
import com.example.sahulat.guidance.ResolvedTarget
import com.example.sahulat.guidance.RideAdvice
import com.example.sahulat.guidance.ScreenStability
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.TaskGuidance
import com.example.sahulat.guidance.TaskPhase
import com.example.sahulat.guidance.TaskPlan
import com.example.sahulat.ui.AssistantIcon
import com.example.sahulat.voice.LocalVoiceIntent
import com.example.sahulat.voice.SpeechAvailability
import com.example.sahulat.voice.VoiceActivity
import com.example.sahulat.voice.VoiceIntent
import com.example.sahulat.voice.VoiceLanguage
import com.example.sahulat.voice.VoicePreferences
import com.example.sahulat.voice.VoiceSpeech
import com.example.sahulat.voice.followVoiceRequest
import com.example.sahulat.voice.label
import kotlin.math.roundToInt

internal class AssistantOverlayController(
    private val service: AccessibilityService,
    private val refreshScreen: () -> Unit,
    private val requestCapture: () -> Unit,
    private val debugLog: (String) -> Unit,
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val graphicsParams = overlayParams("Sahulat guidance", touchable = false)
    private val bubbleParams = overlayParams("Sahulat button", touchable = true)
    private val panelParams = overlayParams("Sahulat panel", touchable = true)
    private var graphics: GuidanceOverlayView? = null
    private var bubble: AssistantBubble? = null
    private var panel: AssistantPanel? = null
    private var context = SemanticScreen(emptyMap())
    private var plan = TaskPlan(TaskPhase.WAITING)
    private val stability = ScreenStability()
    private val session = GuidanceSession()
    private var activeTarget: ResolvedTarget? = null
    private var viewport: ScreenBounds? = null
    private var bubbleBounds: ScreenBounds? = null
    private var panelBounds: ScreenBounds? = null
    private var displayLeft = 0
    private var displayTop = 0
    private var xFraction = 1f
    private var yFraction = 0.66f
    private var dragStart: ScreenBounds? = null
    private var retryAfter = 0L
    private var keyboardOpen = false
    private val voicePreferences = VoicePreferences(service)
    private var language = voicePreferences.language
    private var uiContext = language.context(service)
    private val speech = VoiceSpeech(service, voicePreferences, debugLog)
    private var voiceGeneration = 0
    private var voiceReply: ((Context) -> String)? = null
    private var pendingVoice: Pair<Long, VoiceIntent>? = null
    private var voiceFocus: GuidanceTarget? = null
    private var requestedDestination: String? = null
    private var waitingForSpokenFare = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (voicePreferences.language != language) {
            language = voicePreferences.language
            uiContext = language.context(service)
            hide()
            requestCapture()
        }
        if (!voicePreferences.enabled) speech.stop()
        updatePanel()
    }

    init { voicePreferences.listen(preferenceListener) }

    fun update(snapshot: ScreenSnapshot, keyboardBounds: ScreenBounds?) {
        val usable = usableBounds(snapshot.windowBounds, keyboardBounds)
        if (usable == null) {
            hide()
            return
        }
        val keyboardVisible = keyboardBounds?.intersect(snapshot.windowBounds) != null
        if (viewport == null) speech.refreshVoices()
        if (keyboardVisible && !keyboardOpen) closePanel()
        keyboardOpen = keyboardVisible
        viewport = usable
        session.enterInDrive()
        val observed = InDriveGuidance.evaluate(snapshot, usable)
        val next = if (stability.accepts(observed.recognition)) observed else SemanticScreen(emptyMap())
        if (stability.needsConfirmation) requestCapture()
        if (context.screen != next.screen) {
            debugLog("inDrive screen ${context.screen} -> ${next.screen}")
            clearHighlight(animate = false)
            speech.invalidateReplay()
            voiceFocus = null
            voiceReply = null
        }
        context = next
        if (next.currentFare != null && next.destination != null) requestedDestination = null
        val nextPlan = TaskGuidance.plan(context, session.goal)
        if (plan.phase != nextPlan.phase) {
            voiceFocus = null
            voiceReply = null
        }
        plan = nextPlan
        if (!ensureWindows()) return
        positionControls()
        val request = pendingVoice?.takeIf { SystemClock.uptimeMillis() <= it.first }
        val voiceIntent = request?.second?.takeIf { plan.phase != TaskPhase.WAITING }
        pendingVoice = if (voiceIntent == null) request else null
        val reviewRequested = voiceIntent == VoiceIntent.Review && !beforeFare()
        if (voiceIntent != null) handleVoice(voiceIntent)
        val cue = session.cueFor(plan)
        val explicitTarget = voiceFocus?.let(::findVoiceTarget)
        val target = explicitTarget ?: cue?.target
        val highlighted = activeTarget
        val newStep = (voiceIntent != null && explicitTarget != null) ||
            (explicitTarget == null && cue?.isNewStep == true)
        if (target == null && highlighted != null) {
            debugLog("Target unavailable: ${highlighted.target}")
            clearHighlight(animate = false)
        } else if (target != null && (newStep || highlighted != target)) {
            showHighlight(target, emphasize = newStep)
        }
        if (voiceIntent != null) {
            val stepKey = when (voiceIntent) {
                is VoiceIntent.Goal, VoiceIntent.Next -> automaticSpeechKey(cue?.target)
                VoiceIntent.Fare, VoiceIntent.Review -> automaticSpeechKey(cue?.target).takeIf { beforeFare() }
                else -> null
            }
            voiceReply?.let { speech.say(stepKey, resume = voiceIntent is VoiceIntent.Goal, render = it) }
            if (panel == null) togglePanel()
            if (reviewRequested) panel?.showVoiceReview()
        } else if (session.status == GuidanceStatus.ACTIVE && voiceFocus == null) {
            val fare = context.currentFare
            if (waitingForSpokenFare && fare != null) {
                val quote: (Context) -> String = {
                    it.getString(R.string.voice_current_fare, GuidanceExplanations.formatFare(it, fare))
                }
                speech.automatic(automaticSpeechKey(cue?.target) ?: TaskPhase.REVIEW_RIDE, onQueued = {
                    waitingForSpokenFare = false
                    voiceReply = quote
                }, render = quote)
            } else {
                speakGuidance(cue?.target)
            }
        } else {
            speech.cancelAutomatic()
        }
        updatePanel()
    }

    private fun onSessionAction() {
        when (session.status) {
            GuidanceStatus.IDLE, GuidanceStatus.PAUSED -> {
                voiceFocus = null
                session.startOrResume()
                refreshScreen()
                if (activeTarget != null && session.goal !in setOf(GuidanceGoal.UNDERSTAND, GuidanceGoal.REVIEW)) {
                    closePanel()
                }
            }
            GuidanceStatus.ACTIVE -> {
                session.pause()
                speech.stop()
                voiceFocus = null
                clearHighlight(animate = true)
                updatePanel()
            }
            GuidanceStatus.SUSPENDED -> Unit
        }
    }

    fun clearScreen() {
        if (context.recognition.confidence > 0) debugLog("inDrive screen ${context.screen} -> none")
        context = SemanticScreen(emptyMap())
        plan = TaskPlan(TaskPhase.WAITING)
        clearHighlight(animate = false)
        closePanel()
        voiceFocus = null
        voiceReply = null
        speech.invalidateReplay()
    }

    fun hide(screenUnavailable: Boolean = false) {
        if (!screenUnavailable) session.suspend()
        stability.reset()
        clearScreen()
        removeWindow(bubble, "button")
        bubble = null
        removeWindow(graphics, "graphics")
        graphics = null
        viewport = null
        bubbleBounds = null
        dragStart = null
        keyboardOpen = false
        if (!screenUnavailable) speech.clear()
    }

    fun dispose() {
        hide()
        pendingVoice = null
        requestedDestination = null
        ++voiceGeneration
        voicePreferences.unlisten(preferenceListener)
        speech.close()
    }

    private fun showHighlight(target: ResolvedTarget, emphasize: Boolean) {
        activeTarget = target
        val instruction = if (voiceFocus != null) uiContext.getString(GuidanceExplanations.explain(target.target))
            else uiContext.getString(GuidanceExplanations.instruction(plan, target.target, session.mode))
        val (title, detail, icon) = when (target.target) {
            GuidanceTarget.DESTINATION, GuidanceTarget.TO ->
                Triple(R.string.spot_destination, R.string.spot_destination_detail, AssistantIcon.FLAG)
            GuidanceTarget.PICKUP, GuidanceTarget.FROM ->
                Triple(R.string.spot_pickup, R.string.spot_pickup_detail, AssistantIcon.PIN)
            GuidanceTarget.RIDE_CARD -> if (plan.phase == TaskPhase.COMPARE_RIDES) {
                Triple(R.string.spot_compare, R.string.spot_compare_detail, AssistantIcon.CAR)
            } else Triple(R.string.spot_control, target.target.instruction, AssistantIcon.CAR)
            GuidanceTarget.CURRENT_FARE ->
                Triple(R.string.spot_fare, R.string.spot_fare_detail, AssistantIcon.PRICE)
            GuidanceTarget.AUTO_ACCEPT, GuidanceTarget.FIND_DRIVERS ->
                Triple(R.string.spot_control, target.target.instruction, AssistantIcon.HELP)
            GuidanceTarget.PAYMENT -> Triple(R.string.spot_control,
                if (context.payment == PaymentMethod.CASH) target.target.instruction
                else R.string.voice_payment_generic, AssistantIcon.PRICE)
            else -> Triple(R.string.spot_control, target.target.instruction, AssistantIcon.PIN)
        }
        positionControls()
        graphics?.show(target.bounds, uiContext.getString(title), uiContext.getString(detail), icon, emphasize)
        debugLog("Target resolved: ${target.target}, bounds=${target.bounds}")
        bubble?.setInstruction(instruction, announce = emphasize)
    }

    private fun clearHighlight(animate: Boolean) {
        activeTarget = null
        graphics?.clear(animate)
        bubble?.setInstruction(null, announce = false)
    }

    private fun ensureWindows(): Boolean {
        if (SystemClock.uptimeMillis() < retryAfter) return false
        if (graphics == null) {
            val view = GuidanceOverlayView(uiContext).apply { applyLanguageDirection() }
            graphics = view.takeIf { addWindow(it, graphicsParams, "graphics") } ?: return false
        }
        if (bubble == null) {
            val view = AssistantBubble(uiContext, ::togglePanel, ::dragBubble) {
                dragStart = null
                positionControls()
            }
            view.applyLanguageDirection()
            positionControls()
            bubble = view.takeIf { addWindow(it, bubbleParams, "button") } ?: return false
        }
        return true
    }

    private fun togglePanel() {
        if (panel != null) {
            closePanel()
            return
        }
        val view = AssistantPanel(
            context = uiContext,
            onSessionAction = ::onSessionAction,
            onChooseGoal = { goal ->
                session.selectGoal(goal)
                voiceFocus = null
                voiceReply = null
                clearHighlight(animate = false)
                refreshScreen()
                if (goal == GuidanceGoal.REVIEW && viewport != null) speech.say(render = ::spokenReview)
                updatePanel()
            },
            onToggleMode = {
                session.selectMode(if (session.mode == AssistanceMode.TEACH) AssistanceMode.ASSIST else AssistanceMode.TEACH)
                voiceFocus = null
                clearHighlight(animate = false)
                refreshScreen()
                updatePanel()
            },
            onRequestHelp = {
                voiceFocus = null
                session.requestAssistance()
                refreshScreen()
                if (activeTarget != null) closePanel()
            },
            onContentChanged = ::updatePanel,
            onClear = {
                session.dismissCurrentStep()
                speech.cancelAutomatic()
                voiceFocus = null
                clearHighlight(animate = true)
                updatePanel()
            },
            onEnd = {
                session.end()
                requestedDestination = null
                waitingForSpokenFare = false
                voiceReply = null
                voiceFocus = null
                speech.clear()
                clearHighlight(animate = true)
                updatePanel()
            },
            onClose = ::closePanel,
            onSpeak = ::openVoiceInput,
            onReplay = { speech.replay { fallback -> instructionFor(fallback) }; updatePanel() },
            onPauseSpeech = { speech.pauseOrReplay { fallback -> instructionFor(fallback) }; updatePanel() },
            onMute = { voicePreferences.enabled = !voicePreferences.enabled; updatePanel() },
            onReadReview = { speech.say(render = ::spokenReview) },
            onExplainControls = {
                val target = plan.target?.target
                voiceFocus = target
                target?.let(::findVoiceTarget)?.let { showHighlight(it, emphasize = true) }
                speech.say { it.getString(target?.let(GuidanceExplanations::explain) ?: context.screen.message) }
            },
        )
        view.applyLanguageDirection()
        view.showGoalDetails(session.goal)
        renderPanel(view)
        if (!positionPanel(view)) return
        if (addWindow(view, panelParams, "panel")) {
            panel = view
        } else {
            panelBounds = null
        }
        updateGraphicsViewport()
    }

    private fun updatePanel() {
        val view = panel ?: return
        renderPanel(view)
        if (!positionPanel(view)) closePanel()
        updateGraphicsViewport()
    }

    private fun renderPanel(view: AssistantPanel) {
        val message = when {
            session.status == GuidanceStatus.PAUSED -> R.string.assistant_paused
            plan.phase == TaskPhase.COMPARE_RIDES -> R.string.assistant_task_compare
            plan.phase == TaskPhase.REVIEW_RIDE -> R.string.assistant_task_review
            session.status == GuidanceStatus.ACTIVE && plan.target == null ->
                R.string.assistant_target_missing
            else -> context.screen.message
        }
        val availability = speech.availability.value
        val showNote = voicePreferences.enabled && (availability == SpeechAvailability.UNAVAILABLE ||
            language == VoiceLanguage.URDU && availability == SpeechAvailability.ENGLISH_ONLY)
        view.update(
            message, session.status, session.goal, session.mode, session.isContinuous, activeTarget != null, context, plan,
            voiceReply?.invoke(uiContext), voicePreferences.enabled, speech.paused,
            if (showNote) availability.label(language) else null,
        )
    }

    private fun View.applyLanguageDirection() {
        layoutDirection = if (language == VoiceLanguage.URDU) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun openVoiceInput() {
        speech.stop()
        val request = ++voiceGeneration
        pendingVoice = null
        val callback = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (request != voiceGeneration || resultCode != Activity.RESULT_OK) return
                val text = resultData?.getString(VoiceActivity.RESULT_TEXT) ?: return
                pendingVoice = SystemClock.uptimeMillis() + 20_000L to LocalVoiceIntent.parse(text)
                requestCapture()
            }
        }
        try {
            service.startActivity(Intent(service, VoiceActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(VoiceActivity.RETURN_RECEIVER, callback))
        } catch (_: ActivityNotFoundException) {
            voiceReply = { it.getString(R.string.voice_recognizer_missing) }
            updatePanel()
        }
    }

    private fun handleVoice(intent: VoiceIntent) {
        voiceFocus = null
        val needsRoute = beforeFare()
        session.followVoiceRequest(intent, needsRoute)
        plan = TaskGuidance.plan(context, session.goal)
        voiceReply = when (intent) {
            is VoiceIntent.Goal -> {
                if (session.status == GuidanceStatus.PAUSED) voiceFocus = plan.target?.target
                val advice = plan.advice
                val reply: (Context) -> String = { localized ->
                    localized.getString(R.string.voice_goal_set, localized.getString(intent.goal.label)) +
                        " " + (advice?.let { renderAdvice(localized, it) } ?: instructionFor(localized))
                }
                reply
            }
            is VoiceIntent.Destination -> {
                requestedDestination = intent.name
                val reply: (Context) -> String = { it.getString(R.string.voice_destination_noted, intent.name) }
                reply
            }
            is VoiceIntent.Explain -> {
                voiceFocus = intent.element
                val visible = findVoiceTarget(intent.element) != null
                val detail = if (intent.element == GuidanceTarget.PAYMENT &&
                    context.payment != PaymentMethod.CASH
                ) R.string.voice_payment_generic else GuidanceExplanations.explain(intent.element)
                val reply: (Context) -> String = { localized ->
                    localized.getString(detail) +
                        if (visible) "" else " " + localized.getString(R.string.voice_explanation_missing)
                }
                reply
            }
            VoiceIntent.Fare -> {
                waitingForSpokenFare = needsRoute
                if (!needsRoute) voiceFocus = GuidanceTarget.CURRENT_FARE
                val fare = context.currentFare
                val reply: (Context) -> String = { localized ->
                    when {
                        fare != null -> localized.getString(R.string.voice_current_fare, GuidanceExplanations.formatFare(localized, fare))
                        needsRoute -> localized.getString(R.string.voice_follow_to_fare, instructionFor(localized))
                        else -> localized.getString(R.string.voice_check_fares)
                    }
                }
                reply
            }
            VoiceIntent.Review -> if (needsRoute) {
                { localized -> localized.getString(R.string.voice_follow_to_review, instructionFor(localized)) }
            } else ::spokenReview
            VoiceIntent.Next -> {
                if (session.status == GuidanceStatus.PAUSED) voiceFocus = plan.target?.target
                ::instructionFor
            }
            VoiceIntent.Unknown -> { localized -> localized.getString(R.string.voice_unknown) }
        }
    }

    private fun beforeFare() =
        context.screen != InDriveScreen.FARE_SELECTION && context.screen != InDriveScreen.RIDE_OPTIONS

    private fun findVoiceTarget(element: GuidanceTarget): ResolvedTarget? = when (element) {
        GuidanceTarget.PICKUP -> context.controls[GuidanceTarget.FROM] ?: context.controls[element]
        GuidanceTarget.DESTINATION -> context.controls[GuidanceTarget.TO] ?: context.controls[element]
        GuidanceTarget.RIDE_CARD -> plan.target?.takeIf { it.target == element }
        else -> context.controls[element]
    }

    private fun instructionFor(localized: Context): String {
        val destination = requestedDestination
        if (destination != null && plan.phase in setOf(TaskPhase.SET_ROUTE, TaskPhase.ENTER_DESTINATION)) {
            return localized.getString(R.string.voice_destination_noted, destination)
        }
        when (plan.phase) {
            TaskPhase.SET_ROUTE -> if (plan.target?.target == GuidanceTarget.DESTINATION) {
                return localized.getString(R.string.voice_open_route)
            }
            TaskPhase.ENTER_DESTINATION -> return localized.getString(R.string.voice_enter_destination)
            else -> Unit
        }
        return localized.getString(plan.target?.let {
            GuidanceExplanations.instruction(plan, it.target, session.mode)
        } ?: context.screen.message)
    }

    private fun spokenReview(localized: Context): String =
        localized.getString(R.string.voice_review, *GuidanceExplanations.reviewValues(localized, context).toTypedArray())

    private fun renderAdvice(localized: Context, advice: RideAdvice): String =
        buildList {
            val option = advice.option
            if (option?.fare != null) add(localized.getString(R.string.voice_recommendation,
                option.category, GuidanceExplanations.formatFare(localized, option.fare)))
            addAll(GuidanceExplanations.recommendationNotes(localized, advice))
        }.joinToString(" ")

    private fun speakGuidance(target: ResolvedTarget?) {
        val key = automaticSpeechKey(target)
        val phase = plan.phase
        val onQueued = { debugLog("Spoken guidance queued: $phase") }
        val advice = plan.advice
        when {
            session.goal == GuidanceGoal.REVIEW && plan.phase == TaskPhase.REVIEW_RIDE ->
                speech.automatic(key, onQueued, ::spokenReview)
            advice != null -> speech.automatic(key, onQueued) { renderAdvice(it, advice) }
            else -> speech.automatic(key, onQueued, ::instructionFor)
        }
    }

    private fun automaticSpeechKey(target: ResolvedTarget?): Any? {
        if (session.goal == GuidanceGoal.REVIEW && plan.phase == TaskPhase.REVIEW_RIDE && session.isContinuous) {
            return TaskPhase.REVIEW_RIDE
        }
        val advice = plan.advice
        if (advice != null && (target != null || session.isContinuous)) {
            return listOf(session.goal, plan.phase, advice.option?.key, advice.mismatch, advice.incomplete)
        }
        return target?.let { Triple(plan.phase, it.target, it.rideKey) }
    }

    private fun closePanel() {
        removeWindow(panel, "panel")
        panel = null
        panelBounds = null
        updateGraphicsViewport()
    }

    private fun dragBubble(dx: Float, dy: Float) {
        val start = dragStart ?: bubbleBounds?.also { dragStart = it } ?: return
        val movement = bubbleMovementBounds() ?: return
        closePanel()
        xFraction = fraction(start.left + dx, movement.left, movement.right)
        yFraction = fraction(start.top + dy, movement.top, movement.bottom)
        positionControls()
    }

    private fun positionControls() {
        val usable = assistantArea() ?: return
        val travel = bubbleMovementBounds() ?: return
        val x = (travel.left + travel.width * xFraction).roundToInt()
        val y = (travel.top + travel.height * yFraction).roundToInt()
        val size = service.dp(52).coerceAtMost(minOf(usable.width, usable.height))
        val preferred = ScreenBounds(x, y, x + size, y + size)
        val protected = listOfNotNull(
            activeTarget?.bounds,
            context.controls[GuidanceTarget.DESTINATION]?.bounds,
            context.controls[GuidanceTarget.FROM]?.bounds,
            context.controls[GuidanceTarget.TO]?.bounds,
            context.controls[GuidanceTarget.INCREASE_FARE]?.bounds,
            context.controls[GuidanceTarget.DECREASE_FARE]?.bounds,
        )
        fun isClear(bounds: ScreenBounds) = protected.none { bounds.intersect(it) != null }
        val placement = if (dragStart == null && !isClear(preferred)) {
            listOf(
                travel.left to y, travel.right to y, x to travel.top, x to travel.bottom,
                travel.left to travel.top, travel.right to travel.top,
                travel.left to travel.bottom, travel.right to travel.bottom,
            ).map { (left, top) -> ScreenBounds(left, top, left + size, top + size) }
                .filter(::isClear)
                .minByOrNull { kotlin.math.abs(it.left - x) + kotlin.math.abs(it.top - y) } ?: preferred
        } else {
            preferred
        }
        bubbleBounds = placement
        positionWindow(bubble, bubbleParams, placement, "button")
        updateGraphicsViewport()
    }

    private fun bubbleMovementBounds(): ScreenBounds? {
        val usable = assistantArea() ?: return null
        val size = service.dp(52).coerceAtMost(minOf(usable.width, usable.height))
        val margin = service.dp(10)
        val horizontal = minOf(margin, (usable.width - size) / 2)
        val vertical = minOf(margin, (usable.height - size) / 2)
        return ScreenBounds(
            usable.left + horizontal, usable.top + vertical,
            usable.right - horizontal - size, usable.bottom - vertical - size,
        )
    }

    private fun positionPanel(view: AssistantPanel): Boolean {
        val usable = assistantArea() ?: return false
        val button = bubbleBounds ?: return false
        val margin = service.dp(8)
        val width = minOf(service.dp(304), usable.width - 2 * margin)
        if (width < service.dp(144)) return false
        val left = usable.left + margin
        val right = usable.right - width - margin
        val anchor = (button.right - width).coerceIn(left, right)
        val target = activeTarget?.bounds ?: plan.target?.bounds
        val room = listOf(anchor, left, right).distinct().flatMap { x ->
            val spaces = listOf(
                ScreenBounds(x, usable.top + margin, x + width, minOf(button.top - margin, usable.bottom - margin)),
                ScreenBounds(x, maxOf(button.bottom + margin, usable.top + margin), x + width, usable.bottom - margin),
            )
            spaces.flatMap { space ->
                if (target != null && space.intersect(target) != null) {
                    listOf(space.copy(bottom = target.top - margin), space.copy(top = target.bottom + margin))
                } else listOf(space)
            }
        }.filter { it.height >= service.dp(110) }.maxByOrNull { it.height } ?: return false

        view.setAvailableRoom(width, room.height)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(room.height, View.MeasureSpec.AT_MOST),
        )
        val y = if (room.bottom <= button.top) room.bottom - view.measuredHeight else room.top
        val bounds = ScreenBounds(room.left, y, room.right, y + view.measuredHeight)
        panelBounds = bounds
        positionWindow(panel, panelParams, bounds, "panel")
        return true
    }

    private fun assistantArea(): ScreenBounds? = viewport?.let { area ->
        context.fareFooterTop?.let { area.copy(bottom = minOf(area.bottom, it)) } ?: area
    }

    private fun updateGraphicsViewport() {
        val usable = viewport ?: return
        val routeFields = listOf(GuidanceTarget.FROM, GuidanceTarget.TO,
            GuidanceTarget.INCREASE_FARE, GuidanceTarget.DECREASE_FARE)
            .mapNotNull { context.controls[it]?.bounds }
        val comparisonCards = if (plan.phase == TaskPhase.COMPARE_RIDES) {
            context.options.mapNotNull { it.targetBounds }
        } else emptyList()
        val footer = if (voiceFocus in setOf(GuidanceTarget.PAYMENT, GuidanceTarget.AUTO_ACCEPT, GuidanceTarget.FIND_DRIVERS) &&
            activeTarget?.target == voiceFocus) null else context.fareFooterTop
        graphics?.updateViewport(usable, listOfNotNull(bubbleBounds, panelBounds) + routeFields + comparisonCards, footer)
    }

    private fun usableBounds(appBounds: ScreenBounds, keyboard: ScreenBounds?): ScreenBounds? {
        val metrics = try {
            windowManager.currentWindowMetrics
        } catch (error: RuntimeException) {
            debugLog("Overlay metrics unavailable (${error.javaClass.simpleName})")
            return null
        }
        val display = metrics.bounds
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        displayLeft = display.left
        displayTop = display.top
        val screen = ScreenBounds(
            display.left + insets.left, display.top + insets.top,
            display.right - insets.right, display.bottom - insets.bottom,
        )
        val usable = screen.intersect(appBounds) ?: return null
        val covered = keyboard?.intersect(usable) ?: return usable
        return usable.copy(bottom = covered.top).takeIf { it.hasArea }
    }

    private fun positionWindow(view: View?, params: WindowManager.LayoutParams, bounds: ScreenBounds, name: String) {
        val x = bounds.left - displayLeft
        val y = bounds.top - displayTop
        if (params.x == x && params.y == y && params.width == bounds.width && params.height == bounds.height) return
        params.x = x
        params.y = y
        params.width = bounds.width
        params.height = bounds.height
        if (view != null) {
            try {
                windowManager.updateViewLayout(view, params)
            } catch (error: RuntimeException) {
                debugLog("Overlay update failed: $name (${error.javaClass.simpleName})")
            }
        }
    }

    private fun addWindow(view: View, params: WindowManager.LayoutParams, name: String): Boolean =
        try {
            windowManager.addView(view, params)
            debugLog("Overlay created: $name")
            true
        } catch (error: RuntimeException) {
            debugLog("Overlay creation failed: $name (${error.javaClass.simpleName})")
            retryAfter = SystemClock.uptimeMillis() + 1_000L
            false
        }

    private fun removeWindow(view: View?, name: String) {
        if (view == null) return
        try {
            windowManager.removeViewImmediate(view)
            debugLog("Overlay removed: $name")
        } catch (error: RuntimeException) {
            debugLog("Overlay removal failed: $name (${error.javaClass.simpleName})")
        }
    }

    private fun overlayParams(title: String, touchable: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setTitle(title)
    }

    private fun fraction(position: Float, start: Int, end: Int): Float =
        if (end > start) ((position - start) / (end - start)).coerceIn(0f, 1f) else 0f
}
