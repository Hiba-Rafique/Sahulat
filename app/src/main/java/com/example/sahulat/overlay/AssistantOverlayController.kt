package com.example.sahulat.overlay

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.net.ConnectivityManager
import com.example.sahulat.R
import com.example.sahulat.assist.AssistClient
import com.example.sahulat.assist.AssistContext
import com.example.sahulat.assist.AssistDecision
import com.example.sahulat.assist.AssistIntent
import com.example.sahulat.assist.AssistMemory
import com.example.sahulat.assist.AssistSettings
import com.example.sahulat.assist.Clarification
import com.example.sahulat.assist.ConversationPriority
import com.example.sahulat.assist.DestinationKind
import com.example.sahulat.assist.JourneyAction
import com.example.sahulat.assist.JourneyUpdate
import com.example.sahulat.assist.SoftPreference
import com.example.sahulat.assist.SpokenControl
import com.example.sahulat.assist.TurnKind
import com.example.sahulat.assist.answer
import com.example.sahulat.assist.applyRequest
import com.example.sahulat.assist.asksWhyThisRide
import com.example.sahulat.assist.budgetOptionsAnswer
import com.example.sahulat.assist.contextualBudgetFallback
import com.example.sahulat.assist.assistId
import com.example.sahulat.assist.describeContextualRecommendation
import com.example.sahulat.assist.destinationKind
import com.example.sahulat.assist.explicitVoiceAction
import com.example.sahulat.assist.forQuestion
import com.example.sahulat.assist.initialVoiceGoal
import com.example.sahulat.assist.describeRideGap
import com.example.sahulat.assist.localIntent
import com.example.sahulat.assist.mayShareQuery
import com.example.sahulat.assist.offlineDecision
import com.example.sahulat.assist.rideGap
import com.example.sahulat.assist.rideFollowup
import com.example.sahulat.assist.referencedFare
import com.example.sahulat.assist.recommendedRide
import com.example.sahulat.assist.resolveRideChoice
import com.example.sahulat.assist.reviewedRequestTarget
import com.example.sahulat.assist.spokenControl
import com.example.sahulat.assist.screenQuestion
import com.example.sahulat.assist.TaskPosition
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
import com.example.sahulat.guidance.RideComparison
import com.example.sahulat.guidance.ScreenStability
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.TaskGuidance
import com.example.sahulat.guidance.TaskPhase
import com.example.sahulat.guidance.TaskPlan
import com.example.sahulat.ui.AssistantIcon
import com.example.sahulat.voice.SpeechAvailability
import com.example.sahulat.voice.InlineRecognition
import com.example.sahulat.voice.VoiceActivity
import com.example.sahulat.voice.VoiceIntent
import com.example.sahulat.voice.VoiceLanguage
import com.example.sahulat.voice.VoicePreferences
import com.example.sahulat.voice.VoiceSpeech
import com.example.sahulat.voice.followVoiceRequest
import com.example.sahulat.voice.label
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.math.roundToInt

internal class AssistantOverlayController(
    private val service: AccessibilityService,
    private val refreshScreen: () -> Unit,
    private val requestCapture: () -> Unit,
    private val debugLog: (String) -> Unit,
) {
    private data class Question(val expires: Long, val text: String, val allowOnline: Boolean)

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
    private val assistancePreferences = service.getSharedPreferences("assistance_preferences", Context.MODE_PRIVATE)
    private val session = GuidanceSession().apply {
        if (assistancePreferences.getString("mode", null) == AssistanceMode.ASSIST.name) selectMode(AssistanceMode.ASSIST)
    }
    private var dismissals = 0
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
    private var routeResultsTop: Int? = null
    private val voicePreferences = VoicePreferences(service)
    private var language = voicePreferences.language
    private var uiContext = language.context(service)
    private val speech = VoiceSpeech(service, voicePreferences, debugLog = debugLog)
    private var voiceGeneration = 0
    private var voiceReply: ((Context) -> String)? = null
    private var pendingVoice: Question? = null
    private var voiceFocus: GuidanceTarget? = null
    private var requestedDestination: String? = null
    private val onlineSettings = AssistSettings(service)
    private val inlineVoice = InlineRecognition(service)
    private var transcript: String? = null
    private var replyBeforeMic: String? = null
    private val conversation = ConversationPriority()
    private var taskPosition: TaskPosition? = null
    private var voiceActivityOpen = false
    private var restoreAnswerPanel = false
    private val assistClient = AssistClient()
    private val assistScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var assistJob: Job? = null
    private var resumeAfterSpeech: Job? = null
    private var assistSessionId = UUID.randomUUID().toString()
    private var assistMemory = AssistMemory()
    private var assistContext: AssistContext? = null
    private var screenVersion = 0
    private var onlineStatus: Int? = null
    private var onlineRide: String? = null
    private var answerRides = emptyList<String>()
    private var onlineReply = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (voicePreferences.language != language) {
            language = voicePreferences.language
            uiContext = language.context(service)
            hide()
            requestCapture()
        }
        if (!voicePreferences.enabled) speech.stop()
        else if (viewport != null) speech.prepareVoice()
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
        if (viewport == null) {
            speech.refreshVoices()
            speech.prepareVoice()
        }
        viewport = usable
        session.enterInDrive()
        val recognitionStarted = SystemClock.elapsedRealtime()
        val observed = InDriveGuidance.evaluate(snapshot, usable)
        if (observed.screen == InDriveScreen.ROUTE_SELECTION) {
            routeResultsTop = snapshot.nodes.filter { node ->
                node.isVisibleToUser && node.resourceId?.substringAfterLast('/') in
                    setOf("autocomplete_departure_field", "autocomplete_destination_field")
            }.maxOfOrNull { it.bounds.bottom }
        } else if (observed.screen != InDriveScreen.UNKNOWN || !keyboardVisible) {
            routeResultsTop = null
        }
        if (keyboardVisible && observed.screen == InDriveScreen.UNKNOWN && context.screen != InDriveScreen.UNKNOWN) {
            clearHighlight(animate = false)
            speech.cancelAutomatic()
            positionControls()
            return
        }
        val next = if (stability.accepts(observed.recognition)) observed else SemanticScreen(emptyMap())
        if (stability.needsConfirmation) requestCapture()
        if (context.screen != next.screen) {
            debugLog("inDrive screen ${context.screen} -> ${next.screen} recognition_ms=${SystemClock.elapsedRealtime() - recognitionStarted}")
            clearHighlight(animate = false)
            if (!conversation.holdsGuidance) speech.invalidateReplay()
            if (!conversation.holdsGuidance) voiceReply = null
        }
        val routeChanged = context.screen == next.screen &&
            (context.pickup != next.pickup || context.destination != next.destination)
        context = next
        if (next.screen in setOf(InDriveScreen.HOME, InDriveScreen.ROUTE_SELECTION) && assistMemory.journey.routeNeedsUpdate) {
            assistMemory = assistMemory.copy(journey = assistMemory.journey.copy(routeNeedsUpdate = false))
        }
        val nextPlan = planFor(context)
        if (plan.phase != nextPlan.phase) {
            if (!conversation.holdsGuidance) voiceReply = null
        }
        plan = nextPlan
        updateAssistContext(routeChanged)
        if (next.screen != InDriveScreen.UNKNOWN) {
            val previous = taskPosition?.takeIf { it.screen == next.screen }
            val position = TaskPosition(next.screen, next.pickup ?: previous?.pickup,
                next.destination ?: previous?.destination, next.selectedRide?.key ?: previous?.ride)
            val moved = taskPosition?.let {
                position.differsFrom(it) || position.ride != null && position.ride != it.ride
            } == true
            taskPosition = position
            if (moved) {
                clearAnswerTargets()
                resumeAfterProgress()
            }
        }
        if (!ensureWindows()) return
        positionControls()
        if (restoreAnswerPanel) {
            restoreAnswerPanel = false
            showAssistPanel()
        }
        val expired = pendingVoice?.let { SystemClock.uptimeMillis() > it.expires } == true
        val pending = pendingVoice.takeUnless { expired }
        val question = pending?.takeUnless { stability.needsConfirmation }
        pendingVoice = if (question == null) pending else null
        if (expired) {
            showAssistMessage(R.string.ai_unavailable)
            return
        }
        val control = question?.let { spokenControl(it.text) }
        if (control != null) {
            debugLog("help route=local speech_control=$control")
            when (control) {
                SpokenControl.REPEAT -> {
                    val previous = replyBeforeMic
                    if (previous != null) showConversationAnswer(previous)
                    else {
                        conversation.answered()
                        speech.replay { currentFareMessage(it) ?: instructionFor(it) }
                    }
                }
                SpokenControl.STOP_SPEAKING -> {
                    speech.stop()
                    conversation.answered()
                }
                SpokenControl.PAUSE -> if (session.status == GuidanceStatus.ACTIVE) onSessionAction()
                    else conversation.answered()
                SpokenControl.END -> endGuidance()
            }
            updatePanel()
            return
        }
        val voiceIntent = question?.let {
            explicitVoiceAction(it.text) ?: initialVoiceGoal(it.text)
        }
        if (question != null && voiceIntent == null) {
            askContextual(question)
            return
        }
        if (voiceIntent != null) {
            debugLog("help route=local intent=${voiceIntent.javaClass.simpleName} options=${context.options.size}")
            clearOnlineReply()
            handleVoice(voiceIntent)
            updateAssistContext()
        }
        val cue = if (conversation.holdsGuidance) null else session.cueFor(plan)
        val explicitTarget = onlineRide?.let(::findAssistRide) ?: voiceFocus?.let(::findVoiceTarget)
        val target = explicitTarget ?: cue?.target.takeIf { !onlineReply || beforeFare() }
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
                else -> null
            }
            voiceReply?.let {
                speech.say(stepKey, resume = voiceIntent is VoiceIntent.Goal,
                    render = it)
            }
            if (panel == null) togglePanel()
        } else if (session.status == GuidanceStatus.ACTIVE && !session.isDismissed(plan) &&
            voiceFocus == null && !conversation.holdsGuidance &&
            assistJob == null && !inlineVoice.active) {
            speakGuidance(cue?.target)
        } else {
            speech.cancelAutomatic()
        }
        updatePanel()
    }

    private fun onSessionAction() {
        cancelAssist()
        clearOnlineReply()
        when (session.status) {
            GuidanceStatus.IDLE, GuidanceStatus.PAUSED -> {
                voiceFocus = null
                session.startOrResume()
                assistMemory = assistMemory.copy(journey = assistMemory.journey.copy(active = true))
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
        updateAssistContext()
        clearHighlight(animate = false)
        if (!conversation.holdsGuidance) {
            voiceReply = null
            speech.invalidateReplay()
        }
    }

    fun hide(screenUnavailable: Boolean = false) {
        val transient = screenUnavailable || voiceActivityOpen
        if (!transient) {
            inlineVoice.cancel()
            cancelAssist()
            pendingVoice = null
            voiceGeneration++
            transcript = null
            session.suspend()
            clearOnlineReply()
            taskPosition = null
        }
        stability.reset()
        clearScreen()
        restoreAnswerPanel = transient && conversation.holdsGuidance && (panel != null || restoreAnswerPanel)
        closePanel()
        removeWindow(bubble, "button")
        bubble = null
        removeWindow(graphics, "graphics")
        graphics = null
        viewport = null
        bubbleBounds = null
        dragStart = null
        routeResultsTop = null
        if (!transient) speech.clear()
    }

    fun dispose() {
        hide()
        pendingVoice = null
        requestedDestination = null
        ++voiceGeneration
        assistScope.cancel()
        assistClient.close()
        voicePreferences.unlisten(preferenceListener)
        speech.close()
    }

    private fun showHighlight(target: ResolvedTarget, emphasize: Boolean) {
        activeTarget = target
        val instruction = if (onlineReply) voiceReply?.invoke(uiContext)
            ?: uiContext.getString(GuidanceExplanations.instruction(plan, target.target, session.mode))
        else if (voiceFocus != null) uiContext.getString(GuidanceExplanations.explain(target.target))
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
        val heading = if (onlineReply) "" else uiContext.getString(title)
        val detailText = if (onlineReply) "" else uiContext.getString(detail)
        graphics?.show(target.bounds, heading, detailText, icon, emphasize)
        debugLog("Target resolved: ${target.target}, bounds=${target.bounds}")
        bubble?.setInstruction(instruction, announce = emphasize && !onlineReply)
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
                cancelAssist()
                clearOnlineReply()
                session.selectGoal(goal)
                voiceFocus = null
                voiceReply = null
                clearHighlight(animate = false)
                refreshScreen()
                if (goal == GuidanceGoal.REVIEW && viewport != null)
                    speech.say(render = ::spokenReview)
                updatePanel()
            },
            onToggleMode = {
                cancelAssist()
                clearOnlineReply()
                session.selectMode(if (session.mode == AssistanceMode.TEACH) AssistanceMode.ASSIST else AssistanceMode.TEACH)
                assistancePreferences.edit().putString("mode", session.mode.name).apply()
                dismissals = 0
                voiceFocus = null
                clearHighlight(animate = false)
                refreshScreen()
                updatePanel()
            },
            onRequestHelp = {
                cancelAssist()
                clearOnlineReply()
                voiceFocus = null
                session.requestAssistance()
                refreshScreen()
                if (activeTarget != null) closePanel()
            },
            onContentChanged = ::updatePanel,
            onClear = {
                clearOnlineReply()
                session.dismissCurrentStep()
                speech.cancelAutomatic()
                voiceFocus = null
                clearHighlight(animate = true)
                if (++dismissals == 2 && panel != null && session.mode == AssistanceMode.TEACH) {
                    onlineStatus = R.string.assist_less_help
                }
                updatePanel()
            },
            onEnd = ::endGuidance,
            onClose = {
                if (inlineVoice.active) {
                    inlineVoice.cancel()
                    onlineStatus = null
                    conversation.answered()
                }
                closePanel()
            },
            onSpeak = ::openVoiceInput,
            onType = { openVoiceInput(text = true) },
            onEditTranscript = { openVoiceInput(text = true, draft = transcript) },
            onOnlineSettings = {
                cancelAssist()
                service.startActivity(Intent(service, VoiceActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(VoiceActivity.OPEN_ONLINE_SETTINGS, true))
            },
            onCancelOnline = {
                inlineVoice.cancel()
                pendingVoice = null
                voiceGeneration++
                cancelAssist(R.string.ai_cancelled)
                conversation.answered()
                updatePanel()
            },
            onReplay = {
                speech.replay {
                    voiceReply?.invoke(it) ?: currentFareMessage(it) ?: instructionFor(it)
                }
                updatePanel()
            },
            onPauseSpeech = {
                speech.pauseOrReplay { fallback ->
                    voiceReply?.invoke(fallback) ?: instructionFor(fallback)
                }
                updatePanel()
            },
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
        positionPanel(view)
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
        positionPanel(view)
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
        val voiceNote = when {
            !voicePreferences.enabled -> null
            onlineReply && language == VoiceLanguage.URDU && availability == SpeechAvailability.ENGLISH_ONLY ->
                R.string.ai_urdu_read_only
            availability == SpeechAvailability.UNAVAILABLE ||
                language == VoiceLanguage.URDU && availability == SpeechAvailability.ENGLISH_ONLY ->
                availability.label(language)
            else -> null
        }
        view.update(
            message, session.status, session.goal, session.mode, session.isContinuous, activeTarget != null, context, plan,
            onlineStatus?.let(uiContext::getString) ?: voiceReply?.invoke(uiContext)
                ?: currentFareMessage(uiContext).takeUnless { conversation.holdsGuidance },
            voicePreferences.enabled, speech.paused,
            voiceNote,
            assistJob != null || inlineVoice.active, onlineReply || assistMemory != AssistMemory(),
            answerRides.ifEmpty {
                if (!conversation.holdsGuidance && assistMemory.showOptions && !beforeFare()) {
                    budgetOptionsAnswer(context, assistMemory.preferences.withGoal(session.goal)).references
                } else emptyList()
            },
            transcript,
        )
    }

    private fun View.applyLanguageDirection() {
        layoutDirection = if (language == VoiceLanguage.URDU) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun openVoiceInput(text: Boolean = false, draft: String? = null) {
        val useInline = !text &&
            service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        speech.stop()
        replyBeforeMic = voiceReply?.invoke(uiContext) ?: replyBeforeMic
        inlineVoice.cancel()
        cancelAssist()
        if (!useInline) {
            clearOnlineReply()
            voiceReply = null
            clearHighlight(animate = false)
        }
        conversation.begin()
        transcript = null
        val request = ++voiceGeneration
        pendingVoice = null
        if (useInline) {
            startInlineVoice(request)
            return
        }
        openVoiceActivity(request, text, draft)
    }

    private fun startInlineVoice(request: Int) {
        inlineVoice.start(language, stage = { listening ->
            onlineStatus = if (listening) R.string.voice_listening else R.string.ai_understanding
            if (listening) debugLog("inline voice ready ${language.tag} screen=${context.screen}")
            updatePanel()
        }, result = { heard ->
            debugLog("inline voice result ${language.tag} screen=${context.screen}")
            transcript = heard.takeIf(::mayShareQuery)
            onlineStatus = null
            submitQuestion(request, heard, onlineSettings.connection() != null && mayShareQuery(heard))
        }, failed = { error, ready ->
            debugLog("inline voice error=$error ready=$ready")
            onlineStatus = null
            if (request == voiceGeneration && error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                openVoiceActivity(request, false)
            } else if (request == voiceGeneration) {
                conversation.answered()
                onlineStatus = R.string.voice_failed
                updatePanel()
            }
        })
    }

    private fun submitQuestion(request: Int, question: String, allowOnline: Boolean) {
        if (request != voiceGeneration) return
        if (pendingVoice != null || assistJob?.isActive == true) return
        pendingVoice = Question(SystemClock.uptimeMillis() + 4_000L, question, allowOnline)
        requestCapture()
        Handler(Looper.getMainLooper()).postDelayed({
            if (request == voiceGeneration && pendingVoice != null) requestCapture()
        }, 4_100L)
    }

    private fun openVoiceActivity(request: Int, text: Boolean, draft: String? = null) {
        val callback = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (request != voiceGeneration) return
                voiceActivityOpen = false
                val text = resultData?.getString(VoiceActivity.RESULT_TEXT)
                if (resultCode != Activity.RESULT_OK || text == null) {
                    conversation.answered()
                    onlineStatus = null
                    updatePanel()
                    return
                }
                submitQuestion(request, text, resultData.getBoolean(VoiceActivity.RESULT_SHARE))
            }
        }
        try {
            voiceActivityOpen = true
            service.startActivity(Intent(service, VoiceActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(VoiceActivity.OPEN_TEXT, text)
                .putExtra(VoiceActivity.OPEN_DRAFT, draft)
                .putExtra(VoiceActivity.MIC_DIALOG, !text)
                .putExtra(VoiceActivity.RETURN_RECEIVER, callback))
        } catch (_: ActivityNotFoundException) {
            voiceActivityOpen = false
            showAssistMessage(R.string.voice_recognizer_missing)
        }
    }

    private fun planFor(screen: SemanticScreen): TaskPlan {
        val normal = TaskGuidance.plan(screen, session.goal)
        if (screen.screen !in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS)) return normal
        val journey = assistMemory.journey
        if (journey.routeNeedsUpdate) return TaskPlan(TaskPhase.SET_ROUTE, screen.controls[GuidanceTarget.DESTINATION])
        val chosen = screen.options.singleOrNull { it.assistId == journey.rideChoice && it.targetBounds != null }
        if (chosen?.selected == true) return TaskPlan(TaskPhase.REVIEW_RIDE,
            screen.reviewedRequestTarget() ?: screen.controls[GuidanceTarget.CURRENT_FARE] ?: chosen.target())
        if (chosen != null) return TaskPlan(TaskPhase.COMPARE_RIDES, chosen.target())
        if (session.goal in setOf(GuidanceGoal.REVIEW, GuidanceGoal.UNDERSTAND) ||
            !assistMemory.preferences.active && journey.preferences.isEmpty() && journey.rejectedRide == null
        ) return normal
        val priorities = if (session.goal in setOf(GuidanceGoal.CHEAPEST_RIDE, GuidanceGoal.AFFORDABLE_CAR)) {
            journey.preferences + SoftPreference.LOW_PRICE
        } else journey.preferences
        val option = recommendedRide(screen.options.filterNot { it.assistId == journey.rejectedRide },
            assistMemory.preferences, priorities)
        val mismatch = RideComparison.compare(session.goal, screen.options, screen.selectedRide)?.mismatch
        val advice = RideAdvice(option, incomplete = true, mismatch = mismatch, difference = null)
        return if (option?.selected == true) normal.copy(phase = TaskPhase.REVIEW_RIDE,
            target = screen.controls[GuidanceTarget.CURRENT_FARE] ?: option.target(), advice = advice)
        else TaskPlan(TaskPhase.COMPARE_RIDES, option?.target(), advice)
    }

    private fun updateAssistContext(routeChanged: Boolean = false) {
        val updated = AssistContext.from(context, plan.phase, session.goal, session.mode)
        if (updated.screen != InDriveScreen.UNKNOWN) {
            assistMemory = assistMemory.copy(journey = assistMemory.journey.observed(plan.phase,
                context.destination != null || !beforeFare()))
        }
        if (updated == assistContext && !routeChanged) return
        assistContext = updated
        screenVersion++
        if (routeChanged) assistMemory = assistMemory.copy(recentRides = emptyList(), lastRecommendation = null,
            journey = assistMemory.journey.copy(rideChoice = null, rejectedRide = null))
        if (updated.screen != InDriveScreen.UNKNOWN) assistMemory = assistMemory.onScreen(updated)
    }

    private fun clearOnlineReply() {
        resumeAfterSpeech?.cancel()
        resumeAfterSpeech = null
        conversation.resumeGuidance()
        if (onlineReply) {
            voiceReply = null
            speech.stop()
            speech.invalidateReplay()
        }
        onlineReply = false
        clearAnswerTargets()
        onlineStatus = null
    }

    private fun resumeAfterProgress() {
        if (conversation.onTaskAction(speech.conversationPlaying)) {
            clearOnlineReply()
            speech.invalidateReplay()
        } else if (conversation.answering && resumeAfterSpeech?.isActive != true) {
            resumeAfterSpeech = assistScope.launch {
                while (speech.conversationPlaying && conversation.answering) delay(250)
                resumeAfterSpeech = null
                if (conversation.onTaskAction(speechPlaying = false)) {
                    clearOnlineReply()
                    speech.invalidateReplay()
                    requestCapture()
                }
            }
        }
    }

    private fun clearAnswerTargets() {
        onlineRide = null
        voiceFocus = null
        answerRides = emptyList()
    }

    private fun cancelAssist(status: Int? = null) {
        assistJob?.cancel()
        assistJob = null
        onlineStatus = status
    }

    private fun askContextual(question: Question) {
        cancelAssist()
        conversation.begin()
        val screen = assistContext ?: return
        val destination = localIntent(question.text) as? VoiceIntent.Destination
        if (destination != null) {
            presentDecision(AssistDecision(AssistIntent.GUIDE, goal = GuidanceGoal.BOOK,
                journey = JourneyUpdate(TurnKind.GOAL, JourneyAction.START, destinationKind(destination.name))),
                destinationName = destination.name)
            return
        }
        val connection = onlineSettings.connection()?.takeIf {
            question.allowOnline && mayShareQuery(question.text) &&
                (it.url.startsWith("http://") ||
                    service.getSystemService(ConnectivityManager::class.java).activeNetwork != null)
        }
        val followup = rideFollowup(question.text, context, assistMemory)
        if (followup != null) {
            presentDecision(followup)
            return
        }
        screenQuestion(question.text, context)?.takeUnless { connection != null && it.budgetPkr != null }?.let { decision ->
            debugLog("help route=local reason=screen_question intent=${decision.intent} target=${decision.target}")
            presentDecision(decision)
            return
        }
        if (connection == null) {
            presentOffline(question, null)
            return
        }
        debugLog("help route=external reason=contextual options=${screen.rides.size}")
        val version = screenVersion
        val position = taskPosition
        val languageTag = language.tag
        val sessionId = assistSessionId
        val generation = voiceGeneration
        val memory = assistMemory
        onlineStatus = R.string.ai_understanding
        assistJob = assistScope.launch {
            val reply = withTimeoutOrNull(8_000) {
                assistClient.ask(connection, question.text, languageTag, sessionId, version, screen, memory, debugLog)
            }
            if (generation != voiceGeneration || assistSessionId != sessionId || language.tag != languageTag) return@launch
            assistJob = null
            onlineStatus = null
            when {
                reply?.decision != null -> {
                    val decision = reply.decision.forQuestion(assistMemory, question.text)
                    debugLog("help response=validated intent=${decision.intent} prose=${decision.explanation != null}")
                    when {
                        decision.intent == AssistIntent.GUIDE && !reply.conversation ->
                            presentOffline(question, null)
                        decision.intent == AssistIntent.PREFERENCES &&
                            decision.journey?.action !in setOf(JourneyAction.START, JourneyAction.CONTINUE) ->
                            presentDecision(decision.copy(target = null, rides = emptyList()))
                        context.screen == InDriveScreen.UNKNOWN -> showAssistMessage(R.string.ai_recheck_ride)
                        decision.rides.any { id -> context.options.none { it.assistId == id } } ->
                            showAssistMessage(R.string.ai_recheck_ride)
                        position?.let { taskPosition?.differsFrom(it) } == true ||
                            screen.rides.any { original -> assistContext?.rides?.find { it.id == original.id }
                                ?.let { it.fare != original.fare || it.selected != original.selected } == true } -> {
                            when {
                                decision.intent == AssistIntent.CHOICE || decision.rides.isNotEmpty() ->
                                    showAssistMessage(R.string.ai_recheck_ride)
                                else -> presentDecision(decision.copy(target = null))
                            }
                            if (speech.conversationPlaying) resumeAfterProgress()
                        }
                        else -> presentDecision(decision)
                    }
                }
                reply?.outcome == "refused" -> showAssistMessage(R.string.ai_refused)
                reply?.outcome == "private" -> presentOffline(question, R.string.ai_private)
                reply?.outcome == "access" -> presentOffline(question, R.string.ai_access_denied)
                reply?.outcome == "limited" -> presentOffline(question, R.string.ai_conversation_limit)
                else -> presentOffline(question, R.string.ai_offline)
            }
        }
        showAssistPanel()
    }

    private fun presentOffline(question: Question, notice: Int?) {
        val namedFare = referencedFare(question.text, context)
        val local = localIntent(question.text)
        val decision = contextualBudgetFallback(question.text, assistMemory)
            ?: screenQuestion(question.text, context) ?: when {
            namedFare != null -> AssistDecision(AssistIntent.FARE, rides = listOf(namedFare.assistId))
            asksWhyThisRide(question.text) -> AssistDecision(AssistIntent.WHY_RECOMMEND)
            local is VoiceIntent.Explain -> AssistDecision(AssistIntent.EXPLAIN, target = local.element)
            local == VoiceIntent.Fare -> AssistDecision(AssistIntent.FARE)
            local == VoiceIntent.Review -> AssistDecision(AssistIntent.REVIEW)
            else -> offlineDecision(question.text, assistMemory)?.let { fallback ->
                when {
                    !beforeFare() || fallback.intent == AssistIntent.OPTIONS -> fallback
                    assistMemory.journey.active -> fallback.copy(intent = AssistIntent.GUIDE)
                    else -> fallback.copy(intent = AssistIntent.PREFERENCES)
                }
            }
        }
        if (decision != null) {
            debugLog("help route=local reason=fallback intent=${decision.intent} options=${context.options.size}")
            presentDecision(decision)
            return
        }
        showAssistMessage(notice ?: R.string.ai_local_only)
    }

    private fun presentDecision(response: AssistDecision, destinationName: String? = null) {
        val started = SystemClock.elapsedRealtime()
        val update = response.journey
        val action = if (update?.hypothetical == true) JourneyAction.NONE else update?.action
        if (action == JourneyAction.ABANDON) {
            endGuidance()
            showAssistMessage(R.string.ai_journey_ended)
            return
        }
        val needsRoute = beforeFare() && assistMemory.journey.active &&
            response.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.OPTIONS)
        val navigates = update?.hypothetical != true && (response.intent == AssistIntent.GUIDE || needsRoute ||
            action == JourneyAction.CONTINUE || action == JourneyAction.START && (beforeFare() || update?.destination != null))
        val decision = if (navigates) response.copy(intent = AssistIntent.GUIDE, target = null, rides = emptyList())
            else response
        if (decision.pauseGuidance && update?.hypothetical != true) session.pause()
        val previousJourney = assistMemory.journey
        var journey = update?.let(previousJourney::updated) ?: previousJourney
        if (navigates) journey = journey.copy(active = true)
        val changesRoute = action == JourneyAction.START && update?.destination != null
        if (changesRoute) {
            requestedDestination = destinationName
            journey = journey.copy(rideChoice = null, rejectedRide = null, routeNeedsUpdate = !beforeFare())
        }
        val choice = if (action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE)) {
            resolveRideChoice(checkNotNull(action), decision.rides, assistMemory, context.options)
        } else null
        if (choice != null) journey = if (action == JourneyAction.SELECT_RIDE) {
            journey.copy(active = true, rideChoice = choice.assistId,
                rejectedRide = journey.rejectedRide.takeUnless { it == choice.assistId })
        } else journey.copy(rideChoice = journey.rideChoice.takeUnless { it == choice.assistId }, rejectedRide = choice.assistId)
        assistMemory = assistMemory.copy(
            preferences = assistMemory.preferences.applyRequest(decision),
            showOptions = if (update?.hypothetical == true) assistMemory.showOptions else
                response.intent == AssistIntent.OPTIONS || assistMemory.showOptions && response.intent != AssistIntent.RECOMMEND,
            previousAnswer = decision.explanation ?: assistMemory.previousAnswer,
            recentRides = if (changesRoute) emptyList() else assistMemory.recentRides,
            lastRecommendation = if (changesRoute || action == JourneyAction.REJECT_RIDE &&
                choice?.assistId == assistMemory.lastRecommendation) null else assistMemory.lastRecommendation,
            journey = journey,
        )
        if (action == JourneyAction.START || action == JourneyAction.SELECT_RIDE && choice != null) {
            decision.goal?.let(session::selectGoal)
            session.startSpokenJourney()
            session.startOrResume()
        } else if (update?.hypothetical != true && decision.goal != null && update?.kind == TurnKind.GOAL) {
            session.selectGoal(decision.goal)
        }
        if (navigates) {
            clearOnlineReply()
            if (session.status == GuidanceStatus.IDLE) decision.goal?.let(session::selectGoal)
            session.startSpokenJourney()
            session.startOrResume()
        }
        plan = planFor(context)
        updateAssistContext()
        val answerPreferences = if (update?.hypothetical == true) assistMemory.preferences.updated(decision)
            else assistMemory.preferences
        val groundedMemory = assistMemory.copy(preferences = if (decision.considerWithoutAc)
            answerPreferences.copy(acRequired = false) else answerPreferences)
        val groundedDecision = if (decision.intent == AssistIntent.CHOICE &&
            action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE)) {
            decision.copy(rides = listOfNotNull(choice?.assistId), target = null, explanation = null)
        } else decision
        val result = answer(groundedDecision, context, groundedMemory, session.mode, ::instructionFor, ::spokenReview)
        val recommended = result.ride?.takeIf {
            !decision.considerWithoutAc && update?.hypothetical != true &&
                decision.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.WHY_RECOMMEND) &&
                groundedMemory.preferences.matches(it)
        }
        assistMemory = assistMemory.copy(
            recentRides = (listOfNotNull(result.ride?.assistId) + result.references + assistMemory.recentRides)
                .distinct().take(2),
            recentControl = result.target ?: assistMemory.recentControl,
            clarification = when {
                action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE) && choice == null ->
                    Clarification.REFERENCE
                decision.intent == AssistIntent.CLARIFY -> decision.clarification
                choice != null || decision.budgetPkr != null || navigates -> Clarification.NONE
                else -> assistMemory.clarification
            },
            lastRecommendation = recommended?.assistId ?: assistMemory.lastRecommendation,
            journey = assistMemory.journey.remember(decision, context.screen, result.references.ifEmpty {
                listOfNotNull(choice?.assistId)
            }, result.target ?: plan.target?.target?.takeIf { navigates }),
        )
        onlineRide = result.ride?.assistId?.takeIf {
            decision.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.WHY_RECOMMEND) ||
                result.references.size == 1 && decision.intent in setOf(
                    AssistIntent.AC_LOOKUP, AssistIntent.FARE, AssistIntent.COMFORT, AssistIntent.OPTIONS, AssistIntent.CHOICE,
                )
        }?.takeUnless { result.ride?.selected == true && decision.intent in
            setOf(AssistIntent.RECOMMEND, AssistIntent.CHOICE) }
        answerRides = result.references
        voiceFocus = result.target.takeUnless { navigates }
        val cue = if (navigates) session.cueFor(plan) else null
        if (result.ride?.selected == true && decision.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.CHOICE)) {
            voiceFocus = context.controls[GuidanceTarget.CURRENT_FARE]?.target
        }
        val target = onlineRide?.let(::findAssistRide) ?: voiceFocus?.let(::findVoiceTarget) ?: cue?.target
        if (navigates) {
            if (target != null) showHighlight(target, emphasize = true) else clearHighlight(animate = false)
            voiceReply = result.text
            showAssistPanel()
            speech.say(automaticSpeechKey(cue?.target), resume = true, render = result.text)
        } else {
            val location = when {
                target != null -> null
                result.target != null -> when (result.target) {
                    GuidanceTarget.DECREASE_FARE, GuidanceTarget.INCREASE_FARE -> R.string.ai_where_fare_control
                    GuidanceTarget.PAYMENT -> R.string.ai_where_payment
                    else -> R.string.ai_where_control
                }
                result.references.any { id -> context.options.any { it.assistId == id && it.targetBounds == null } } ->
                    R.string.panel_scroll_ride
                else -> null
            }
            val text = result.text(uiContext)
            val displayed = if (location == null) text else "$text ${uiContext.getString(location)}"
            showConversationAnswer(displayed, target)
        }
        debugLog("help rendered intent=${decision.intent} target=${target?.target} render_ms=${SystemClock.elapsedRealtime() - started}")
    }

    private fun showAssistMessage(message: Int) = showConversationAnswer(uiContext.getString(message))

    private fun showConversationAnswer(
        text: String, target: ResolvedTarget? = null,
    ) {
        conversation.answered()
        onlineReply = true
        voiceReply = { text }
        if (target != null) showHighlight(target, emphasize = true) else clearHighlight(animate = false)
        showAssistPanel()
        speech.sayConversation(text)
    }

    private fun showAssistPanel() {
        if (viewport == null) {
            restoreAnswerPanel = true
            return
        }
        if (panel == null) togglePanel()
        panel?.showAnswer()
        updatePanel()
    }

    private fun findAssistRide(id: String): ResolvedTarget? =
        context.options.singleOrNull { it.assistId == id }?.target()

    private fun handleVoice(intent: VoiceIntent) {
        voiceFocus = null
        if (intent is VoiceIntent.Goal) {
            assistMemory = assistMemory.copy(preferences = assistMemory.preferences.withGoal(intent.goal))
        }
        session.followVoiceRequest(intent)
        assistMemory = assistMemory.copy(journey = assistMemory.journey.copy(active = true)
            .remember(AssistDecision(AssistIntent.GUIDE), context.screen, emptyList(), null))
        plan = planFor(context)
        voiceReply = when (intent) {
            is VoiceIntent.Goal -> {
                val advice = plan.advice
                { localized ->
                    val step = advice?.let { renderAdvice(localized, it) } ?: instructionFor(localized)
                    if (plan.phase == TaskPhase.SET_ROUTE && intent.goal == GuidanceGoal.AFFORDABLE_CAR) {
                        localized.getString(R.string.voice_route_then_compare, step)
                    } else step
                }
            }
            else -> ::instructionFor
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
        if (plan.target?.target == GuidanceTarget.FIND_DRIVERS && context.reviewedRequestTarget() != null) {
            return spokenReview(localized) + " " + localized.getString(R.string.ai_review_request_step)
        }
        val destination = requestedDestination
        if (assistMemory.journey.routeNeedsUpdate && plan.target == null) {
            return localized.getString(R.string.ai_return_to_route)
        }
        if (destination != null && instructionHasPrivateRoute()) {
            return localized.getString(
                if (plan.phase == TaskPhase.SET_ROUTE) R.string.ai_open_route_for else R.string.voice_destination_noted,
                destination,
            )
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

    private fun instructionHasPrivateRoute() = requestedDestination != null &&
        plan.phase in setOf(TaskPhase.SET_ROUTE, TaskPhase.ENTER_DESTINATION)

    private fun spokenReview(localized: Context): String =
        localized.getString(R.string.voice_review, *GuidanceExplanations.reviewValues(localized, context).toTypedArray())

    private fun currentFareMessage(localized: Context): String? {
        if (session.status == GuidanceStatus.ACTIVE && assistMemory.showOptions && !beforeFare()) {
            return budgetOptionsAnswer(context, assistMemory.preferences.withGoal(session.goal)).text(localized)
        }
        val advice = plan.advice?.takeIf { session.status == GuidanceStatus.ACTIVE } ?: return null
        val preferences = assistMemory.preferences.withGoal(session.goal)
        return advice.option?.let { describeContextualRecommendation(localized, it,
            assistMemory.copy(preferences = preferences), context.options) }
            ?: describeRideGap(localized, rideGap(context.options, preferences), preferences.budgetPkr)
    }

    private fun renderAdvice(localized: Context, advice: RideAdvice): String =
        buildList {
            val option = advice.option
            if (option?.fare != null) add(describeContextualRecommendation(
                localized, option, assistMemory.copy(preferences = assistMemory.preferences.withGoal(session.goal)), context.options,
            ))
            addAll(GuidanceExplanations.recommendationNotes(localized, advice.copy(incomplete = false)))
        }.joinToString(" ")

    private fun speakGuidance(target: ResolvedTarget?) {
        val preferences = assistMemory.preferences.withGoal(session.goal)
        if (assistMemory.showOptions && !beforeFare()) {
            val options = budgetOptionsAnswer(context, preferences)
            speech.automatic(listOf(TaskPhase.COMPARE_RIDES, preferences, options.references), render = options.text)
            return
        }
        val gap = plan.advice?.takeIf { it.option == null }
            ?.let { rideGap(context.options, preferences) }
        val key = automaticSpeechKey(target)?.let { if (gap == null) it else Triple(it, gap.reason, gap.ride?.key) }
        val phase = plan.phase
        val advice = plan.advice
        val onQueued = {
            advice?.option?.let { assistMemory = assistMemory.copy(lastRecommendation = it.assistId) }
            debugLog("Spoken guidance queued: $phase")
        }
        when {
            plan.target?.target == GuidanceTarget.FIND_DRIVERS ->
                speech.automatic(key, onQueued, render = ::instructionFor)
            session.goal == GuidanceGoal.REVIEW && plan.phase == TaskPhase.REVIEW_RIDE ->
                speech.automatic(key, onQueued, render = ::spokenReview)
            advice != null -> speech.automatic(key, onQueued) {
                if (gap != null) describeRideGap(it, gap, preferences.budgetPkr)
                else renderAdvice(it, advice)
            }
            else -> {
                speech.automatic(key, onQueued, render = ::instructionFor)
            }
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

    private fun endGuidance() {
        inlineVoice.cancel()
        cancelAssist()
        clearOnlineReply()
        assistMemory = AssistMemory()
        assistSessionId = UUID.randomUUID().toString()
        session.end()
        dismissals = 0
        session.selectGoal(GuidanceGoal.BOOK)
        requestedDestination = null
        transcript = null
        replyBeforeMic = null
        voiceReply = null
        voiceFocus = null
        speech.clear()
        clearHighlight(animate = true)
        updatePanel()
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
        panel?.let(::positionPanel)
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

    private fun positionPanel(view: AssistantPanel) {
        val usable = assistantArea()
        val button = bubbleBounds
        if (usable == null || button == null) {
            collapsePanel(view)
            return
        }
        val margin = service.dp(8)
        val left = usable.left + margin
        val protected = protectedControls() + button.copy(left = button.left - margin, right = button.right + margin)
        val standardWidth = minOf(service.dp(304), usable.width - 2 * margin)
        val sideWidth = minOf(standardWidth, usable.width - button.width - 3 * margin)
        val room = listOf(standardWidth, sideWidth).distinct().filter { it >= service.dp(144) }
            .firstNotNullOfOrNull { width ->
                val right = usable.right - width - margin
                val anchor = (button.right - width).coerceIn(left, right)
                listOf(anchor, left, right).distinct().flatMap { x ->
                    val column = ScreenBounds(x, usable.top + margin, x + width, usable.bottom - margin)
                    availablePanelBands(column, protected, margin)
                }.filter { it.height >= service.dp(80) }.maxByOrNull { it.height }
            }
        if (room == null) {
            collapsePanel(view)
            return
        }

        view.setAvailableRoom(room.width, room.height)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(room.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(room.height, View.MeasureSpec.AT_MOST),
        )
        val y = if (room.bottom <= button.top) room.bottom - view.measuredHeight else room.top
        val bounds = ScreenBounds(room.left, y, room.right, y + view.measuredHeight)
        panelBounds = bounds
        positionWindow(panel, panelParams, bounds, "panel")
        view.visibility = View.VISIBLE
    }

    private fun collapsePanel(view: AssistantPanel) {
        panelBounds = null
        view.visibility = View.INVISIBLE
    }

    private fun assistantArea(): ScreenBounds? = viewport?.let { area ->
        val bottom = minOf(area.bottom, context.fareFooterTop ?: area.bottom, routeResultsTop ?: area.bottom)
        area.copy(bottom = bottom).takeIf { it.hasArea }
    }

    private fun protectedControls(): List<ScreenBounds> =
        context.controls.values.map { it.bounds } + context.options.mapNotNull { it.targetBounds } +
            listOfNotNull(activeTarget?.bounds, plan.target?.bounds)

    private fun updateGraphicsViewport() {
        val usable = viewport ?: return
        val routeFields = listOf(GuidanceTarget.FROM, GuidanceTarget.TO,
            GuidanceTarget.INCREASE_FARE, GuidanceTarget.DECREASE_FARE)
            .mapNotNull { context.controls[it]?.bounds }
        val comparisonCards = if (plan.phase == TaskPhase.COMPARE_RIDES) {
            context.options.mapNotNull { it.targetBounds }
        } else emptyList()
        val footer = context.fareFooterTop.takeUnless {
            activeTarget?.target in setOf(GuidanceTarget.PAYMENT, GuidanceTarget.AUTO_ACCEPT, GuidanceTarget.FIND_DRIVERS)
        }
        val searchResults = routeResultsTop?.let { usable.copy(top = maxOf(usable.top, it)) }?.takeIf { it.hasArea }
        val obstacles = listOfNotNull(bubbleBounds, panelBounds, searchResults) +
            routeFields + comparisonCards + protectedControls()
        graphics?.updateViewport(usable, obstacles.distinct(), footer, showHintCard = routeResultsTop == null)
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
