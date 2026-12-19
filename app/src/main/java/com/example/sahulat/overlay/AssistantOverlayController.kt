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
import com.example.sahulat.assist.ScreenEvidence
import com.example.sahulat.assist.ScreenEvidenceReader
import com.example.sahulat.assist.GeneralScreenReply
import com.example.sahulat.assist.asksAboutScreen
import com.example.sahulat.assist.asksAboutDriverPickup
import com.example.sahulat.assist.forLiveScreen
import com.example.sahulat.assist.observedTripStatusReply
import com.example.sahulat.assist.DriverOffer
import com.example.sahulat.assist.DriverOfferComparison
import com.example.sahulat.assist.DriverOfferScreen
import com.example.sahulat.assist.TripStage
import com.example.sahulat.assist.PassengerAnnouncements
import com.example.sahulat.assist.PassengerAnnouncement
import com.example.sahulat.assist.PassengerStage
import com.example.sahulat.assist.ScreenTopic
import com.example.sahulat.assist.passengerStage
import com.example.sahulat.assist.driverOfferPriority
import com.example.sahulat.assist.driverPickupFacts
import com.example.sahulat.assist.BookedRidePickup
import com.example.sahulat.assist.describe
import com.example.sahulat.assist.deliveryIntro
import com.example.sahulat.assist.safeExplanation
import com.example.sahulat.assist.generalScreenReply
import com.example.sahulat.assist.Clarification
import com.example.sahulat.assist.FollowUpAnswer
import com.example.sahulat.assist.FollowUpKind
import com.example.sahulat.assist.PendingQuestion
import com.example.sahulat.assist.VehiclePreference
import com.example.sahulat.assist.resolve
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
import com.example.sahulat.assist.PassengerGoal
import com.example.sahulat.assist.PassengerStep
import com.example.sahulat.assist.PastRideRequest
import com.example.sahulat.assist.cashRideRequest
import com.example.sahulat.assist.continuesPastRide
import com.example.sahulat.assist.isPastRideHelp
import com.example.sahulat.assist.finishesOnTransition
import com.example.sahulat.assist.pastRideRequest
import com.example.sahulat.assist.passengerGoal
import com.example.sahulat.assist.passengerConversation
import com.example.sahulat.assist.passengerScreenQuestion
import com.example.sahulat.assist.bookingReviewWarnings
import com.example.sahulat.assist.requiresCash
import com.example.sahulat.assist.step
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
import com.example.sahulat.voice.WakePhrase
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import com.example.sahulat.voice.VoiceActivity
import com.example.sahulat.voice.VoiceLanguageMode
import com.example.sahulat.voice.explicitLanguageRequest
import com.example.sahulat.voice.other
import com.example.sahulat.voice.responseLanguage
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
    private data class Question(
        val expires: Long, val text: String, val allowOnline: Boolean, val detected: VoiceLanguage? = null,
        val readyAt: Long = 0,
    )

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
    private var interfaceLanguage = voicePreferences.language
    private var language = voicePreferences.languageMode.fixed ?: interfaceLanguage
    private var uiContext = language.context(service)
    private val speech = VoiceSpeech(service, voicePreferences, debugLog = debugLog)
    private var voiceGeneration = 0
    private var voiceReply: ((Context) -> String)? = null
    private var pendingVoice: Question? = null
    private var voiceFocus: GuidanceTarget? = null
    private var requestedDestination: String? = null
    private val onlineSettings = AssistSettings(service)
    private val inlineVoice = InlineRecognition(service)
    private var wakeJob: Job? = null
    private var transcript: String? = null
    private var replyBeforeMic: Pair<String, VoiceLanguage>? = null
    private var replyLanguage: VoiceLanguage? = null
    private var retryVoiceLanguage: VoiceLanguage? = null
    private var recognitionFailed = false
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
    private var passengerGoal: PassengerGoal? = null
    private var rememberedCashPreference = false
    private var assistContext: AssistContext? = null
    private var screenVersion = 0
    private var onlineStatus: Int? = null
    private var onlineRide: String? = null
    private var evidenceSnapshot: ScreenSnapshot? = null
    private var recentDriverOffer: Pair<Int, DriverOffer>? = null
    private var driverRequestStage: TripStage? = null
    private var driverRequestSeenAt = 0L
    private val passengerAnnouncements = PassengerAnnouncements()
    private val bookedPickup = BookedRidePickup()
    private var proactiveSilenced = false
    private var proactiveMessage: PassengerAnnouncement? = null
    private var lastProactiveMessage: PassengerAnnouncement? = null
    private var proactiveTarget: ResolvedTarget? = null
    private var cachedEvidence: ScreenEvidence? = null
    private var generalFocus: Pair<ScreenEvidence, String>? = null
    private var recentGeneralItem: Pair<ScreenEvidence, String>? = null
    private var answerRides = emptyList<String>()
    private var onlineReply = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        voicePreferences.languageMode.fixed?.let(::setResponseLanguage)
        if (voicePreferences.language != interfaceLanguage) {
            interfaceLanguage = voicePreferences.language
            val reopenPanel = panel != null
            closePanel()
            if (reopenPanel) showAssistPanel()
            requestCapture()
        }
        if (!voicePreferences.enabled) speech.stop()
        else if (viewport != null) speech.prepareVoice()
        updatePanel()
    }

    init { voicePreferences.listen(preferenceListener) }

    private fun setResponseLanguage(next: VoiceLanguage) {
        if (language == next) return
        language = next
        uiContext = next.context(service)
        speech.responseLanguage = next
        speech.stop()
        graphics?.applyLanguageDirection()
        debugLog("response language=${next.tag}")
    }

    fun update(snapshot: ScreenSnapshot, keyboardBounds: ScreenBounds?) {
        val usable = usableBounds(snapshot.windowBounds, keyboardBounds)
        if (usable == null) {
            hide()
            return
        }
        val keyboardVisible = keyboardBounds?.intersect(snapshot.windowBounds) != null
        if (keyboardVisible) {
            proactiveMessage = null
            lastProactiveMessage?.let { speech.stopAutomatic(it.key) }
            speech.cancelAutomatic()
        }
        if (viewport == null) {
            speech.refreshVoices()
            speech.prepareVoice()
        }
        viewport = usable
        evidenceSnapshot = snapshot
        cachedEvidence = null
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
        if (observed.screen == InDriveScreen.UNKNOWN) {
            val stage = DriverOfferScreen.stage(snapshot, usable)
            if (stage != null) {
                if (!voiceActivityOpen && pendingVoice == null && voiceFocus == GuidanceTarget.FIND_DRIVERS &&
                    !conversation.waiting && !speech.conversationPlaying) {
                    clearOnlineReply()
                }
                driverRequestSeenAt = snapshot.capturedAtElapsedMillis
            }
            driverRequestStage = stage
            if (stage == null) bookedPickup.observe(snapshot, usable) else bookedPickup.clear()
        } else {
            driverRequestSeenAt = 0L
            driverRequestStage = null
            bookedPickup.clear()
        }
        if (stability.needsConfirmation) requestCapture()
        if (context.screen != next.screen) {
            debugLog("inDrive screen ${context.screen} -> ${next.screen} recognition_ms=${SystemClock.elapsedRealtime() - recognitionStarted}")
            clearHighlight(animate = false)
            if (!conversation.holdsGuidance) speech.invalidateReplay()
            if (!conversation.holdsGuidance) voiceReply = null
        }
        val routeChanged = context.screen == next.screen &&
            (context.pickup != next.pickup || context.destination != next.destination)
        val previousScreen = taskPosition?.screen ?: context.screen
        if (context.screen != next.screen && next.screen in setOf(InDriveScreen.HOME, InDriveScreen.ROUTE_SELECTION)) {
            passengerAnnouncements.reset()
        }
        if (passengerGoal?.finishesOnTransition(previousScreen, next) == true) passengerGoal = null
        context = next
        if (next.screen != InDriveScreen.UNKNOWN) recentDriverOffer = null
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
        val now = SystemClock.uptimeMillis()
        val expired = pendingVoice?.let { now > it.expires } == true
        val pending = pendingVoice.takeUnless { expired }
        val incoming = pending?.takeUnless { stability.needsConfirmation || now < it.readyAt }
        pendingVoice = if (incoming == null) pending else null
        if (expired || incoming != null) voiceActivityOpen = false
        if (expired) {
            showAssistMessage(R.string.ai_unavailable)
            return
        }
        val requestedLanguage = incoming?.let { explicitLanguageRequest(it.text) }
        val question = incoming?.let { it.copy(text = requestedLanguage?.remaining ?: it.text) }
        val control = question?.let { spokenControl(it.text) }
        if (incoming != null && (control == null || control == SpokenControl.RESUME)) {
            setResponseLanguage(responseLanguage(incoming.text, language, voicePreferences.languageMode, incoming.detected))
        }
        if (incoming != null && question?.text.isNullOrBlank()) {
            showAssistMessage(R.string.voice_language_ack)
            return
        }
        if (control != null) {
            debugLog("help route=local speech_control=$control")
            when (control) {
                SpokenControl.REPEAT -> {
                    val previous = replyBeforeMic
                    if (previous != null) showConversationAnswer(previous.first, playbackLanguage = previous.second)
                    else {
                        conversation.answered()
                        speech.replay { currentFareMessage(it) ?: instructionFor(it) }
                    }
                }
                SpokenControl.STOP_SPEAKING -> {
                    proactiveSilenced = true
                    speech.stop()
                    conversation.answered()
                }
                SpokenControl.PAUSE -> if (session.status == GuidanceStatus.ACTIVE) onSessionAction()
                    else conversation.answered()
                SpokenControl.END -> {
                    endGuidance()
                }
                SpokenControl.OPEN_TEXT -> {
                    conversation.answered()
                    openVoiceInput(text = true)
                }
                SpokenControl.RESUME -> {
                    proactiveSilenced = false
                    conversation.resumeGuidance()
                    if (session.status == GuidanceStatus.ACTIVE) {
                        clearOnlineReply()
                        refreshScreen()
                    } else onSessionAction()
                }
            }
            updatePanel()
            return
        }
        if (question != null && continueClarification(question.text)) return
        val cashRide = question?.let { cashRideRequest(it.text) }
        val voiceIntent = cashRide ?: question?.let {
            if (passengerGoal?.isPastRideHelp == true && continuesPastRide(it.text)) VoiceIntent.Next
            else explicitVoiceAction(it.text) ?: initialVoiceGoal(it.text)
        }
        val screenQuestionWithoutStep = voiceIntent == VoiceIntent.Next && passengerGoal == null &&
            (!context.screen.onlineSupported || context.screen == InDriveScreen.UNKNOWN ||
                !assistMemory.journey.active && session.status != GuidanceStatus.ACTIVE)
        if (question != null && (voiceIntent == null || screenQuestionWithoutStep)) {
            askContextual(question)
            return
        }
        if (voiceIntent != null) {
            debugLog("help route=local intent=${voiceIntent.javaClass.simpleName} options=${context.options.size}")
            clearOnlineReply()
            handleVoice(voiceIntent, cashRequested = cashRide != null)
            updateAssistContext()
        }
        val proactive = question == null && voiceIntent == null &&
            updatePassengerAnnouncements(snapshot, usable, keyboardVisible)
        val cue = if (conversation.holdsGuidance) null else session.cueFor(plan)
        val explicitTarget = onlineRide?.let(::findAssistRide) ?: voiceFocus?.let(::findVoiceTarget)
            ?: generalFocus?.let { (original, id) ->
                currentEvidence()?.targetFrom(original, id, SystemClock.elapsedRealtime())
            }
        val target = explicitTarget ?: proactiveTarget.takeIf { proactive && !conversation.holdsGuidance }
            ?: cue?.target.takeIf { !onlineReply || beforeFare() }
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
                replyLanguage = language
                speech.say(stepKey, resume = voiceIntent is VoiceIntent.Goal,
                    render = it)
            }
            if (panel == null) togglePanel()
        } else if (!proactive && !proactiveSilenced && (!keyboardVisible ||
                context.screen == InDriveScreen.ROUTE_SELECTION && snapshot.nodes.none { node ->
                    node.isEditable && node.isFocused && !node.text.isNullOrBlank() &&
                        node.text != node.hint && node.text?.lowercase() !in setOf("from", "to", "کہاں سے", "کہاں تک")
                }) &&
            session.status == GuidanceStatus.ACTIVE && !session.isDismissed(plan) &&
            voiceFocus == null && !conversation.holdsGuidance &&
            assistJob == null && !inlineVoice.active) {
            speakGuidance(cue?.target)
        } else if (!proactive) {
            speech.cancelAutomatic()
        }
        updatePanel()
    }

    private fun onSessionAction() {
        cancelAssist()
        clearOnlineReply()
        when (session.status) {
            GuidanceStatus.IDLE, GuidanceStatus.PAUSED -> {
                proactiveSilenced = false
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
        evidenceSnapshot = null
        proactiveMessage = null
        proactiveTarget = null
        if (!voiceActivityOpen && pendingVoice == null) {
            recentDriverOffer = null
            driverRequestSeenAt = 0L
            bookedPickup.clear()
        }
        driverRequestStage = null
        cachedEvidence = null
        generalFocus = null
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
            recognitionFailed = false
            retryVoiceLanguage = null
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
        val instruction = if (target == proactiveTarget && driverRequestStage == TripStage.OFFERS) {
            uiContext.getString(R.string.proactive_offer_highlight)
        } else if (onlineReply) voiceReply?.invoke(uiContext)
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
            val view = AssistantBubble(interfaceLanguage.context(service), ::togglePanel, ::dragBubble) {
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
            context = interfaceLanguage.context(service),
            onSessionAction = ::onSessionAction,
            onChooseGoal = { goal ->
                passengerGoal = null
                rememberClarification(null)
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
            onSpeak = { openVoiceInput() },
            onRetryVoice = { openVoiceInput(recognitionLanguage = retryVoiceLanguage ?: language.other) },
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
        view.layoutDirection = if (interfaceLanguage == VoiceLanguage.URDU) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        view.showGoalDetails(session.goal)
        renderPanel(view)
        positionPanel(view)
        if (addWindow(view, panelParams, "panel")) {
            panel = view
            listenForWakePhrase()
        } else {
            panelBounds = null
        }
        updateGraphicsViewport()
    }

    private fun canWake() = panel?.isShown == true && viewport != null && !voiceActivityOpen &&
        !inlineVoice.active && !speech.hasPendingAudio && pendingVoice == null && assistJob?.isActive != true &&
        service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listenForWakePhrase() {
        if (!WakePhrase.enabled(service)) return
        val templates = WakePhrase.load(service)
        if (templates.isEmpty()) return
        wakeJob = assistScope.launch {
            while (panel != null) {
                delay(300)
                if (!canWake()) continue
                val capture = async {
                    try { WakePhrase.listen(templates, enroll = false) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: RuntimeException) { null }
                }
                while (!capture.isCompleted && canWake()) delay(100)
                if (!canWake()) {
                    capture.cancelAndJoin()
                    continue
                }
                if (capture.await() == null) break
                beginVoiceInput(false, null, null)
            }
        }
    }

    private fun updatePanel() {
        val view = panel ?: return
        renderPanel(view)
        positionPanel(view)
        updateGraphicsViewport()
    }

    private fun renderPanel(view: AssistantPanel) {
        val passengerStep = passengerGoal?.step(context)
        val message = when {
            session.status == GuidanceStatus.PAUSED -> R.string.assistant_paused
            plan.phase == TaskPhase.COMPARE_RIDES -> R.string.assistant_task_compare
            plan.phase == TaskPhase.REVIEW_RIDE -> R.string.assistant_task_review
            passengerStep != null -> passengerStep.message
            !context.screen.onlineSupported -> context.screen.message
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
            onlineStatus?.let(view.context::getString) ?: voiceReply?.invoke((replyLanguage ?: language).context(service))
                ?: currentFareMessage(uiContext).takeUnless { conversation.holdsGuidance },
            voicePreferences.enabled, speech.paused,
            voiceNote,
            assistJob != null || inlineVoice.active, onlineReply || assistMemory != AssistMemory(),
            answerRides.ifEmpty {
                if (!conversation.holdsGuidance && assistMemory.showOptions && showsFare() && passengerGoal == null) {
                    budgetOptionsAnswer(context, assistMemory.preferences.withGoal(session.goal)).references
                } else emptyList()
            },
            transcript, reviewWarnings(uiContext), recognitionFailed, retryVoiceLanguage,
            language.other.takeIf { voicePreferences.languageMode == VoiceLanguageMode.AUTOMATIC },
        )
    }

    private fun View.applyLanguageDirection() {
        layoutDirection = if (language == VoiceLanguage.URDU) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun openVoiceInput(text: Boolean = false, draft: String? = null, recognitionLanguage: VoiceLanguage? = null) {
        val listener = wakeJob
        if (listener?.isActive == true) {
            val currentPanel = panel
            assistScope.launch {
                listener.cancelAndJoin()
                if (panel !== currentPanel || viewport == null || wakeJob !== listener) return@launch
                wakeJob = null
                beginVoiceInput(text, draft, recognitionLanguage)
                if (panel != null) listenForWakePhrase()
            }
        } else beginVoiceInput(text, draft, recognitionLanguage)
    }

    private fun beginVoiceInput(text: Boolean, draft: String?, recognitionLanguage: VoiceLanguage?) {
        val useInline = !text &&
            service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        speech.stop()
        val previousLanguage = replyLanguage ?: language
        replyBeforeMic = voiceReply?.invoke(previousLanguage.context(service))?.let { it to previousLanguage } ?: replyBeforeMic
        inlineVoice.cancel()
        cancelAssist()
        if (!useInline) {
            clearOnlineReply()
            voiceReply = null
            clearHighlight(animate = false)
        }
        conversation.begin()
        transcript = null
        retryVoiceLanguage = null
        recognitionFailed = false
        val request = ++voiceGeneration
        pendingVoice = null
        if (useInline) {
            startInlineVoice(request, recognitionLanguage ?: language, tryBoth = recognitionLanguage == null &&
                voicePreferences.languageMode == VoiceLanguageMode.AUTOMATIC)
            return
        }
        openVoiceActivity(request, text, draft)
    }

    private fun startInlineVoice(request: Int, locale: VoiceLanguage, tryBoth: Boolean) {
        val started = SystemClock.elapsedRealtime()
        inlineVoice.start(locale, tryBoth, stage = { listening ->
            onlineStatus = if (listening) R.string.voice_listening else R.string.ai_understanding
            if (listening) debugLog("inline voice ready ${locale.tag} latency_ms=${SystemClock.elapsedRealtime() - started}")
            updatePanel()
        }, result = { heard, detected ->
            debugLog("inline voice result requested=${locale.tag} detected=${detected?.tag} elapsed_ms=${SystemClock.elapsedRealtime() - started}")
            transcript = heard.takeIf(::mayShareQuery)
            onlineStatus = null
            submitQuestion(request, heard, onlineSettings.connection() != null && mayShareQuery(heard),
                detected ?: locale.takeUnless { tryBoth })
        }, failed = { error, ready ->
            debugLog("inline voice error=$error ready=$ready")
            onlineStatus = null
            if (request == voiceGeneration && error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                openVoiceActivity(request, false)
            } else if (request == voiceGeneration) {
                conversation.answered()
                onlineStatus = R.string.voice_failed
                recognitionFailed = true
                if (voicePreferences.languageMode == VoiceLanguageMode.AUTOMATIC &&
                    error in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                ) retryVoiceLanguage = locale.other
                updatePanel()
            }
        })
    }

    private fun submitQuestion(
        request: Int, question: String, allowOnline: Boolean, detected: VoiceLanguage? = null, returningFromInput: Boolean = false,
    ) {
        if (request != voiceGeneration) return
        if (pendingVoice != null || assistJob?.isActive == true) return
        val now = SystemClock.uptimeMillis()
        // The text activity can finish before Android has restored inDrive's window and orientation.
        val settleTime = if (returningFromInput) 750L else 0L
        pendingVoice = Question(now + 4_000L, question, allowOnline, detected, readyAt = now + settleTime)
        val handler = Handler(Looper.getMainLooper())
        if (settleTime == 0L) requestCapture() else handler.postDelayed({
            if (request == voiceGeneration && pendingVoice != null) requestCapture()
        }, settleTime)
        handler.postDelayed({
            if (request == voiceGeneration && pendingVoice != null) requestCapture()
        }, 4_100L)
    }

    private fun openVoiceActivity(request: Int, text: Boolean, draft: String? = null) {
        val callback = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (request != voiceGeneration) return
                val text = resultData?.getString(VoiceActivity.RESULT_TEXT)
                if (resultCode != Activity.RESULT_OK || text == null) {
                    voiceActivityOpen = false
                    conversation.answered()
                    onlineStatus = null
                    updatePanel()
                    return
                }
                submitQuestion(request, text, resultData.getBoolean(VoiceActivity.RESULT_SHARE), returningFromInput = true)
            }
        }
        try {
            voiceActivityOpen = true
            service.startActivity(Intent(service, VoiceActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(VoiceActivity.OPEN_TEXT, text)
                .putExtra(VoiceActivity.OPEN_DRAFT, draft)
                .putExtra(VoiceActivity.RECOGNITION_LANGUAGE, language.tag)
                .putExtra(VoiceActivity.MIC_DIALOG, !text)
                .putExtra(VoiceActivity.RETURN_RECEIVER, callback))
        } catch (_: ActivityNotFoundException) {
            voiceActivityOpen = false
            showAssistMessage(R.string.voice_recognizer_missing)
        }
    }

    private fun planFor(screen: SemanticScreen): TaskPlan {
        passengerGoal?.takeUnless { it.isPastRideHelp && screen.screen == InDriveScreen.UNKNOWN }?.step(screen)?.let {
            return TaskPlan(TaskPhase.EXPLAIN_SCREEN, it.target?.let(screen.controls::get))
        }
        val normal = TaskGuidance.plan(screen, session.goal)
        if (screen.screen !in setOf(InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS)) return normal
        val journey = assistMemory.journey
        if (journey.routeNeedsUpdate) return TaskPlan(TaskPhase.SET_ROUTE, screen.controls[GuidanceTarget.DESTINATION])
        val reviewTarget = screen.reviewedRequestTarget(
            assistMemory.preferences.withGoal(session.goal), rememberedCashPreference,
        )
        if (session.goal == GuidanceGoal.REVIEW) return normal.copy(target = reviewTarget ?: normal.target)
        val chosen = screen.options.singleOrNull { it.assistId == journey.rideChoice && it.targetBounds != null }
        if (chosen?.selected == true) return TaskPlan(TaskPhase.REVIEW_RIDE,
            reviewTarget ?: screen.controls[GuidanceTarget.CURRENT_FARE] ?: chosen.target())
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
        if (beforeFare() || showsFare()) {
            assistMemory = assistMemory.copy(journey = assistMemory.journey.observed(plan.phase,
                context.destination != null || showsFare()))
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
        generalFocus = null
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
        if (context.screen == InDriveScreen.UNKNOWN && answerDriverOfferQuestion(question.text)) return
        val pastRide = pastRideRequest(question.text, context.screen)
        if (pastRide != null) {
            handlePastRideRequest(pastRide)
            return
        }
        passengerConversation(question.text)?.let {
            presentPassengerStep(it)
            return
        }
        passengerScreenQuestion(question.text, context)?.let {
            presentPassengerStep(it)
            return
        }
        passengerGoal(question.text)?.takeIf { it.step(context) != null }?.let { requested ->
            if (requested == PassengerGoal.CASH && requiresCash(question.text)) rememberedCashPreference = true
            startPassengerGoal(requested, overview = requested.deliveryIntro)
            return
        }
        val destination = localIntent(question.text) as? VoiceIntent.Destination
        if (destination != null) {
            presentDecision(AssistDecision(AssistIntent.GUIDE, goal = GuidanceGoal.BOOK,
                journey = JourneyUpdate(TurnKind.GOAL, JourneyAction.START, destinationKind(destination.name))),
                destinationName = destination.name)
            return
        }
        val connection = onlineSettings.connection()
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
        val unfamiliar = !screen.screen.onlineSupported || screen.screen == InDriveScreen.UNKNOWN
        val evidence = currentEvidence().takeIf { unfamiliar || asksAboutScreen(question.text) }
        if (screen.screen == InDriveScreen.UNKNOWN) evidence?.let {
            if (asksAboutDriverPickup(question.text) || asksAboutScreen(question.text)) {
                (bookedPickup.current ?: driverPickupFacts(it))?.let { facts ->
                    presentGeneralReply(it, facts.render(uiContext, explainMissing = true), null, point = false)
                    return
                }
            }
            val status = observedTripStatusReply(question.text, it) ?: return@let
            presentGeneralReply(it, status.render(uiContext, it), null, point = false)
            return
        }
        val offlineNotice = when {
            !mayShareQuery(question.text) -> R.string.ai_private
            connection == null -> R.string.ai_help_disabled
            !question.allowOnline -> R.string.ai_private
            !connection.url.startsWith("http://") &&
                service.getSystemService(ConnectivityManager::class.java).activeNetwork == null -> R.string.ai_no_network
            else -> null
        }
        if (offlineNotice != null || connection == null) {
            evidence?.let {
                val local = localScreenReply(question.text, it, summaryFallback = false) ?: return@let
                presentGeneralReply(it, local.render(uiContext, it), local.item?.id, local.point)
                return
            }
            presentOffline(question, offlineNotice ?: R.string.ai_help_disabled)
            return
        }
        val sharedEvidence = evidence?.takeIf { unfamiliar && it.shareable.isNotEmpty() &&
            SystemClock.elapsedRealtime() - it.observedAt in 0..3000 }
        debugLog("help route=external screen=${screen.screen} items=${sharedEvidence?.shareable?.size ?: 0} options=${screen.rides.size}")
        val version = screenVersion
        val position = taskPosition
        val languageTag = language.tag
        val sessionId = assistSessionId
        val generation = voiceGeneration
        val memory = assistMemory
        onlineStatus = R.string.ai_understanding
        assistJob = assistScope.launch {
            val reply = withTimeoutOrNull(8_000) {
                assistClient.ask(connection, question.text, languageTag, sessionId, version, screen, memory,
                    debugLog, general = sharedEvidence)
            }
            if (generation != voiceGeneration || assistSessionId != sessionId || language.tag != languageTag) return@launch
            assistJob = null
            onlineStatus = null
            when {
                reply?.decision != null -> {
                    val original = reply.decision.forQuestion(assistMemory, question.text)
                    val moved = screen.screen != context.screen || position?.let { taskPosition?.differsFrom(it) } == true
                    val decision = original.forLiveScreen(screen, assistContext, moved)
                    if (decision == null) {
                        debugLog("help response=screen_changed prose=false")
                        showAssistMessage(R.string.ai_recheck_ride)
                        return@launch
                    }
                    decision.explanation?.let { assistMemory = assistMemory.rememberTurn(question.text, it) }
                    debugLog("help response=validated intent=${decision.intent} prose=${decision.explanation != null} adjusted=${decision != original}")
                    if (sharedEvidence != null && decision.explanation != null) {
                        presentGeneralReply(sharedEvidence, decision.explanation, reply.screenReference, point = true)
                    } else if (decision.intent == AssistIntent.GUIDE && !reply.conversation) {
                        presentOffline(question, R.string.ai_incompatible)
                    } else presentDecision(decision)
                }
                reply?.outcome == "refused" -> showAssistMessage(R.string.ai_refused)
                reply?.outcome == "private" -> presentOffline(question, R.string.ai_private)
                reply?.outcome == "access" -> presentOffline(question, R.string.ai_access_denied)
                reply?.outcome == "guest_disabled" -> presentOffline(question, R.string.ai_guest_unavailable)
                reply?.outcome == "invalid" -> presentOffline(question, R.string.ai_invalid_reply)
                reply?.outcome == "incompatible" -> presentOffline(question, R.string.ai_incompatible)
                reply?.outcome == "limited" -> presentOffline(question, R.string.ai_conversation_limit)
                reply == null || reply.outcome == "timeout" -> presentOffline(question, R.string.ai_timed_out)
                else -> presentOffline(question, R.string.ai_offline)
            }
        }
        showAssistPanel()
    }

    private fun rememberClarification(pending: PendingQuestion?) {
        assistMemory = assistMemory.awaiting(pending)
        val prompt = pending?.text ?: pending?.prompt?.let(uiContext::getString)
        prompt?.takeIf(::safeExplanation)?.let { assistMemory = assistMemory.copy(previousAnswer = it) }
    }

    private fun continueClarification(query: String): Boolean {
        val pending = assistMemory.pendingQuestion ?: return false
        val resolution = pending.resolve(query, context)
        if (resolution == null || resolution == FollowUpAnswer.ScreenReply) {
            if (pending.kind == FollowUpKind.SCREEN || explicitVoiceAction(query) != VoiceIntent.Next) return false
            repeatClarification(pending)
            return true
        }
        cancelAssist()
        conversation.begin()
        when (resolution) {
            is FollowUpAnswer.Decision -> {
                rememberClarification(null)
                if (resolution.decision.acRequired == false && session.goal == GuidanceGoal.AC_CAR ||
                    resolution.decision.vehicle in setOf(VehiclePreference.MOTORCYCLE, VehiclePreference.ANY) &&
                        session.goal in setOf(GuidanceGoal.AC_CAR, GuidanceGoal.AFFORDABLE_CAR)
                ) session.selectGoal(GuidanceGoal.BOOK)
                presentDecision(resolution.decision, resolution.destinationName)
            }
            is FollowUpAnswer.LostItem -> {
                rememberClarification(null)
                if (resolution.confirmed) handlePastRideRequest(PastRideRequest.LOST_ITEM)
                else presentPassengerStep(PassengerStep(R.string.trip_clarify_other))
            }
            FollowUpAnswer.Repeat -> repeatClarification(pending)
            FollowUpAnswer.ScreenReply -> return false
        }
        debugLog("help clarification=${pending.kind} resolved=${resolution != FollowUpAnswer.Repeat}")
        return true
    }

    private fun repeatClarification(pending: PendingQuestion) {
        clearAnswerTargets()
        showConversationAnswer(pending.prompt?.let(uiContext::getString) ?: pending.text
            ?: uiContext.getString(R.string.ai_clarify_reference))
    }

    private fun handlePastRideRequest(pastRide: PastRideRequest) {
        val goal = pastRide.goal
        if (goal == null) {
            presentPassengerStep(PassengerStep(R.string.trip_confirm_lost_item, followUp = FollowUpKind.LOST_ITEM))
            return
        }
        rememberClarification(null)
        val overview = when (pastRide) {
            PastRideRequest.LOST_ITEM -> R.string.trip_lost_overview
            PastRideRequest.ISSUE -> R.string.trip_issue_overview
            else -> null
        }
        startPassengerGoal(goal, overview.takeUnless {
            context.screen in setOf(InDriveScreen.TRIP_DETAILS, InDriveScreen.UNKNOWN)
        })
    }

    private fun currentEvidence(): ScreenEvidence? {
        cachedEvidence?.let { return it }
        val snapshot = evidenceSnapshot ?: return null
        val usable = viewport ?: return null
        return ScreenEvidenceReader.read(snapshot, usable).also { cachedEvidence = it }
    }

    private fun updatePassengerAnnouncements(snapshot: ScreenSnapshot, usable: ScreenBounds, keyboardVisible: Boolean): Boolean {
        proactiveTarget = null
        if (session.status != GuidanceStatus.ACTIVE || proactiveSilenced || speech.paused || keyboardVisible ||
            voiceActivityOpen || pendingVoice != null || inlineVoice.active || conversation.waiting || assistJob != null) {
            proactiveMessage = null
            return false
        }
        val evidence = if (context.screen == InDriveScreen.UNKNOWN && driverRequestStage == null) currentEvidence() else null
        val pickup = bookedPickup.current ?: evidence?.let(::driverPickupFacts)
        val stage = if (context.screen == InDriveScreen.PAYMENT_SELECTION) PassengerStage.PAYMENT
            else passengerStage(driverRequestStage, evidence) ?: when (pickup?.status) {
                ScreenTopic.ASSIGNED -> PassengerStage.ASSIGNED
                ScreenTopic.APPROACHING -> PassengerStage.APPROACHING
                ScreenTopic.ARRIVED -> PassengerStage.ARRIVED
                else -> null
            }
        val observation = if (stage == PassengerStage.OFFERS) DriverOfferScreen.read(snapshot, usable) else null
        val now = SystemClock.elapsedRealtime()
        val live = observation?.liveOffers(now).orEmpty()
        lastProactiveMessage?.let { last ->
            if (last.stage != stage || last.offers.isNotEmpty() && last.offers.any { previous ->
                    live.none { it.id == previous.id && it.fare == previous.fare &&
                        kotlin.math.abs((it.pickupMinutes ?: 0) - (previous.pickupMinutes ?: 0)) < 2 }
                }) {
                speech.stopAutomatic(last.key)
                lastProactiveMessage = null
            }
        }
        if (stage == null) {
            if (proactiveMessage != null) speech.cancelAutomatic()
            proactiveMessage = null
            return false
        }
        val preferences = assistMemory.preferences.withGoal(session.goal)
        val priorities = assistMemory.journey.preferences
        val topics = evidence?.items?.filter { it.canPoint || it.topic in setOf(ScreenTopic.PAYMENT, ScreenTopic.DESTINATION) }
            ?.mapNotNull { it.topic }?.toSet().orEmpty()
        val fare = evidence?.items?.filter { it.topic == ScreenTopic.DISPLAYED_FARE }
            ?.mapNotNull { it.value }?.distinct()?.singleOrNull()
        val message = passengerAnnouncements.next(stage, observation, now, preferences, priorities, pickup, topics, fare,
            preferCheapest = session.goal == GuidanceGoal.CHEAPEST_RIDE)
        val recommendation = message?.recommendation ?: lastProactiveMessage?.recommendation?.let { prior ->
            live.singleOrNull { it.id == prior.id && it.fare == prior.fare }
        }
        proactiveTarget = recommendation?.cardBounds?.let {
            ResolvedTarget(GuidanceTarget.SCREEN_CONTROL, it, false, screenKey = recommendation.id)
        } ?: evidence?.items?.singleOrNull {
            it.canPoint && stage == PassengerStage.ACTIVE && it.topic == ScreenTopic.SHARE
        }?.bounds?.let { ResolvedTarget(GuidanceTarget.SCREEN_CONTROL, it, false) }
        if (proactiveTarget == null && (message != null || lastProactiveMessage?.stage == stage)) {
            val label = evidence?.items?.singleOrNull {
                when (stage) {
                    PassengerStage.ASSIGNED, PassengerStage.APPROACHING, PassengerStage.ARRIVED ->
                        pickup?.car?.let { car -> it.label == car || it.label.endsWith(": $car") } == true
                    PassengerStage.COMPLETED -> fare != null && it.topic == ScreenTopic.DISPLAYED_FARE && it.value == fare
                    else -> false
                }
            }
            proactiveTarget = label?.contentBounds?.takeIf { it.width >= 32 && it.height >= 24 }
                ?.let { ResolvedTarget(GuidanceTarget.SCREEN_CONTROL, it, false, screenKey = label.id) }
        }
        if (proactiveTarget == null && stage == PassengerStage.PAYMENT) {
            proactiveTarget = context.selectedPayment?.let(context.controls::get)
        }
        proactiveMessage = message
        if (message == null || conversation.waiting) {
            speech.cancelAutomatic()
            return true
        }
        speech.automatic(message.key, onQueued = {
            passengerAnnouncements.announced(message)
            lastProactiveMessage = message
            debugLog("Spoken passenger update: $stage")
        }, waitForSpeech = true, valid = {
            proactiveMessage == message && session.status == GuidanceStatus.ACTIVE && !proactiveSilenced &&
                !voiceActivityOpen && pendingVoice == null && !inlineVoice.active && !conversation.waiting &&
                (message.offers.isEmpty() || evidenceSnapshot?.let {
                    SystemClock.elapsedRealtime() - it.capturedAtElapsedMillis in 0..5_000
                } == true)
        }, render = message::render)
        return true
    }

    private fun answerDriverOfferQuestion(query: String): Boolean {
        val priority = driverOfferPriority(query) ?: return false
        val snapshot = evidenceSnapshot ?: return false
        val usable = viewport ?: return false
        val observation = if (driverRequestStage == TripStage.OFFERS) DriverOfferScreen.read(snapshot, usable) else null
        if (observation == null) {
            if (driverRequestStage == null && currentEvidence()?.let { evidence ->
                    driverPickupFacts(evidence) != null || observedTripStatusReply(query, evidence) != null
                } == true) return false
            val message = when {
                driverRequestStage == TripStage.SEARCHING -> R.string.screen_status_searching
                driverRequestStage == TripStage.OFFERS -> R.string.driver_offers_unreadable
                driverRequestSeenAt > 0L && SystemClock.elapsedRealtime() - driverRequestSeenAt in 0..5_000 ->
                    R.string.driver_request_refreshing
                else -> return false
            }
            clearAnswerTargets()
            showAssistMessage(message)
            debugLog("help route=local reason=driver_request_status stage=$driverRequestStage")
            return true
        }
        val alternate = Regex("(?i)other (?:driver|one|offer)|doosr|دوسر").containsMatchIn(query)
        val reference = recentDriverOffer?.takeIf { (window, offer) ->
            window == observation.windowId && observation.offers.count { it == offer } == 1
        }?.second
        val recommendation = DriverOfferComparison.recommend(observation, assistMemory.preferences.withGoal(session.goal),
            assistMemory.journey.preferences, SystemClock.elapsedRealtime(), priority,
            reference?.id?.takeIf { alternate })
        recentDriverOffer = recommendation.offer?.let { observation.windowId to it }
        clearAnswerTargets()
        showConversationAnswer(recommendation.describe(uiContext, priority))
        debugLog("help route=local reason=driver_offers count=${observation.offers.size} gap=${recommendation.gap}")
        return true
    }

    private fun localScreenReply(query: String, evidence: ScreenEvidence, summaryFallback: Boolean): GeneralScreenReply? {
        val previous = recentGeneralItem?.takeIf { (screen, _) ->
            screen.windowId == evidence.windowId && screen.identity == evidence.identity
        }?.second
        return generalScreenReply(query, evidence, previous, summaryFallback)
    }

    private fun presentGeneralReply(evidence: ScreenEvidence, text: String, reference: String?, point: Boolean) {
        clearAnswerTargets()
        val target = reference?.takeIf { point }?.let {
            currentEvidence()?.targetFrom(evidence, it, SystemClock.elapsedRealtime())
        }
        if (reference != null) recentGeneralItem = evidence to reference
        if (target != null) generalFocus = evidence to requireNotNull(target.screenKey)
        assistMemory = assistMemory.copy(journey = assistMemory.journey.remember(
            AssistDecision(AssistIntent.CONTEXT_HELP), context.screen, emptyList(), null,
        ))
        if (text.trimEnd().endsWith('?') || text.trimEnd().endsWith('؟')) {
            rememberClarification(PendingQuestion(FollowUpKind.SCREEN, text = text))
        } else if (assistMemory.pendingQuestion?.kind == FollowUpKind.SCREEN) {
            rememberClarification(null)
        }
        showConversationAnswer(text, target)
        debugLog("help route=screen_evidence items=${evidence.items.size} highlighted=${target != null}")
    }

    private fun startPassengerGoal(goal: PassengerGoal, overview: Int? = null) {
        val step = goal.step(context)
        if (step != null) {
            rememberClarification(null)
            passengerGoal = goal
            session.startSpokenJourney()
            session.startOrResume()
            plan = planFor(context)
        }
        presentPassengerStep(step ?: PassengerStep(R.string.coverage_control_unavailable), overview)
    }

    private fun presentPassengerStep(step: PassengerStep, overview: Int? = null) {
        clearAnswerTargets()
        voiceFocus = step.target
        assistMemory = assistMemory.copy(journey = assistMemory.journey.remember(
            AssistDecision(AssistIntent.CONTEXT_HELP), context.screen, emptyList(), step.target,
        ))
        val message = uiContext.getString(step.message)
        step.followUp?.let { rememberClarification(PendingQuestion(it, prompt = step.message)) }
        val displayed = if (overview == null) message else uiContext.getString(overview, message)
        showConversationAnswer(displayed, step.target?.let(context.controls::get))
        debugLog("help route=local reason=passenger_screen screen=${context.screen} target=${step.target}")
    }

    private fun presentOffline(question: Question, notice: Int) {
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
        if (asksAboutScreen(question.text)) currentEvidence()?.let { evidence ->
            val local = localScreenReply(question.text, evidence, summaryFallback = true) ?: return@let
            presentGeneralReply(evidence, local.render(uiContext, evidence), local.item?.id, local.point)
            return
        }
        assistMemory.pendingQuestion?.let { pending ->
            repeatClarification(pending)
            return
        }
        debugLog("help route=local reason=online_unavailable screen=${context.screen} notice=${service.resources.getResourceEntryName(notice)}")
        showConversationAnswer("${uiContext.getString(notice)} ${uiContext.getString(R.string.ai_local_help_prompt)}")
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
            passengerGoal = null
            requestedDestination = destinationName
            journey = journey.copy(rideChoice = null, rejectedRide = null, routeNeedsUpdate = showsFare())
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
            showOptions = if (update?.hypothetical == true || response.allVisibleOptions) assistMemory.showOptions else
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
        val groundedMemory = assistMemory.copy(preferences = when {
            decision.intent == AssistIntent.REVIEW -> answerPreferences.withGoal(session.goal)
            decision.considerWithoutAc -> answerPreferences.copy(acRequired = false)
            else -> answerPreferences
        })
        val groundedDecision = if (decision.intent == AssistIntent.CHOICE &&
            action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE)) {
            decision.copy(rides = listOfNotNull(choice?.assistId), target = null, explanation = null)
        } else decision
        val result = answer(groundedDecision, context, groundedMemory, session.mode, ::instructionFor, ::spokenReview,
            requiresCash = rememberedCashPreference)
        val recommended = result.ride?.takeIf {
            !decision.considerWithoutAc && update?.hypothetical != true &&
                decision.intent in setOf(AssistIntent.RECOMMEND, AssistIntent.WHY_RECOMMEND) &&
                groundedMemory.preferences.matches(it)
        }
        assistMemory = assistMemory.copy(
            recentRides = (listOfNotNull(result.ride?.assistId) + result.references + assistMemory.recentRides)
                .distinct().take(2),
            recentControl = result.target ?: assistMemory.recentControl,
            lastRecommendation = recommended?.assistId ?: assistMemory.lastRecommendation,
            journey = assistMemory.journey.remember(decision, context.screen, result.references.ifEmpty {
                listOfNotNull(choice?.assistId)
            }, result.target ?: plan.target?.target?.takeIf { navigates }),
        )
        val clarification = result.clarification ?: Clarification.REFERENCE.takeIf {
            choice == null && action in setOf(JourneyAction.SELECT_RIDE, JourneyAction.REJECT_RIDE)
        }
        val spokenQuestion = decision.explanation?.trimEnd()?.takeIf { it.endsWith('?') || it.endsWith('؟') }
        if (clarification != null) {
            val continuedIntent = decision.intent.takeUnless { it == AssistIntent.CLARIFY }
            val references = (result.references.ifEmpty { decision.rides.ifEmpty { answerRides } }).take(2)
            val pending = PendingQuestion.ride(clarification, continuedIntent, action, references)
            rememberClarification(if (spokenQuestion != null) pending?.copy(text = spokenQuestion) else pending)
        } else if (spokenQuestion != null &&
            decision.intent in setOf(AssistIntent.ANSWER, AssistIntent.CONTEXT_HELP, AssistIntent.EXPLAIN)
        ) {
            rememberClarification(PendingQuestion(FollowUpKind.SCREEN, text = spokenQuestion))
        } else if (choice != null || decision.budgetPkr != null || navigates ||
            assistMemory.pendingQuestion?.kind == FollowUpKind.SCREEN && decision.explanation != null
        ) rememberClarification(null)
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
            replyLanguage = language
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
        text: String, target: ResolvedTarget? = null, playbackLanguage: VoiceLanguage = language,
    ) {
        conversation.answered()
        onlineReply = true
        voiceReply = { text }
        replyLanguage = playbackLanguage
        if (target != null) showHighlight(target, emphasize = true) else clearHighlight(animate = false)
        showAssistPanel()
        speech.sayConversation(text, playbackLanguage)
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

    private fun handleVoice(intent: VoiceIntent, cashRequested: Boolean = false) {
        voiceFocus = null
        if (cashRequested) rememberedCashPreference = true
        if (intent is VoiceIntent.Goal) {
            passengerGoal = null
            rememberClarification(null)
            assistMemory = assistMemory.copy(preferences = assistMemory.preferences.withGoal(intent.goal))
            if (intent.goal.comparesFares) {
                assistMemory = assistMemory.copy(
                    showOptions = false,
                    lastRecommendation = null,
                    journey = assistMemory.journey.copy(rideChoice = null),
                )
            }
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
                    val followup = when (intent.goal) {
                        GuidanceGoal.AFFORDABLE_CAR -> R.string.voice_route_then_compare
                        GuidanceGoal.CHEAPEST_RIDE -> R.string.voice_route_then_compare_rides
                        else -> null
                    }
                    val instruction = if (plan.phase == TaskPhase.SET_ROUTE && followup != null) {
                        localized.getString(followup, step)
                    } else step
                    if (cashRequested) localized.getString(R.string.cash_ride_remember, instruction) else instruction
                }
            }
            else -> ::instructionFor
        }
    }

    private fun beforeFare() =
        context.screen in setOf(InDriveScreen.HOME, InDriveScreen.ROUTE_SELECTION, InDriveScreen.MAP_LOCATION)

    private fun showsFare() =
        context.screen == InDriveScreen.FARE_SELECTION || context.screen == InDriveScreen.RIDE_OPTIONS

    private fun findVoiceTarget(element: GuidanceTarget): ResolvedTarget? = when (element) {
        GuidanceTarget.PICKUP -> context.controls[GuidanceTarget.FROM] ?: context.controls[element]
        GuidanceTarget.DESTINATION -> context.controls[GuidanceTarget.TO] ?: context.controls[element]
        GuidanceTarget.RIDE_CARD -> plan.target?.takeIf { it.target == element }
        else -> context.controls[element]
    }

    private fun instructionFor(localized: Context): String {
        passengerGoal?.step(context)?.let { return localized.getString(it.message) }
        if (session.goal.comparesFares) {
            val secondaryStep = when (context.screen) {
                InDriveScreen.PAYMENT_SELECTION, InDriveScreen.RIDE_PREFERENCES -> R.string.ride_back_to_fares
                InDriveScreen.SIDE_MENU -> R.string.ride_close_menu
                InDriveScreen.ORDER_HISTORY, InDriveScreen.SAVED_PLACES, InDriveScreen.PROFILE, InDriveScreen.SETTINGS ->
                    R.string.ride_back_to_home
                else -> null
            }
            if (secondaryStep != null) return localized.getString(secondaryStep)
        }
        if (plan.target?.target == GuidanceTarget.FIND_DRIVERS && context.reviewedRequestTarget(
                assistMemory.preferences.withGoal(session.goal), rememberedCashPreference) != null
        ) {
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
        if (context.screen == InDriveScreen.UNKNOWN) {
            when (driverRequestStage) {
                TripStage.SEARCHING -> return localized.getString(R.string.screen_status_searching)
                TripStage.OFFERS -> return localized.getString(R.string.driver_offers_unreadable)
                else -> Unit
            }
        }
        return localized.getString(plan.target?.let {
            GuidanceExplanations.instruction(plan, it.target, session.mode)
        } ?: context.screen.message)
    }

    private fun instructionHasPrivateRoute() = requestedDestination != null &&
        plan.phase in setOf(TaskPhase.SET_ROUTE, TaskPhase.ENTER_DESTINATION)

    private fun reviewWarnings(localized: Context): List<String> {
        if (!showsFare()) return emptyList()
        val preferences = assistMemory.preferences.withGoal(session.goal)
        return bookingReviewWarnings(context, preferences, rememberedCashPreference).map { warning ->
            if (warning == R.string.coverage_review_budget) localized.getString(warning, preferences.budgetPkr)
            else localized.getString(warning)
        }
    }

    private fun spokenReview(localized: Context): String = buildList {
        add(localized.getString(R.string.voice_review,
            *GuidanceExplanations.reviewValues(localized, context).toTypedArray()))
        val preferences = assistMemory.preferences.withGoal(session.goal)
        val warnings = reviewWarnings(localized)
        val budget = preferences.budgetPkr
        if (budget != null && R.string.coverage_review_budget !in
            bookingReviewWarnings(context, preferences, rememberedCashPreference)
        ) add(localized.getString(R.string.coverage_review_budget_reminder, budget))
        if (GuidanceTarget.OPEN_RIDE_PREFERENCES in context.controls) {
            add(localized.getString(R.string.coverage_review_options_reminder))
        }
        addAll(warnings)
    }.joinToString(" ")

    private fun currentFareMessage(localized: Context): String? {
        if (session.status == GuidanceStatus.ACTIVE && assistMemory.showOptions && showsFare() && passengerGoal == null) {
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
        if (assistMemory.showOptions && showsFare() && passengerGoal == null) {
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
        if (context.screen == InDriveScreen.UNKNOWN && passengerGoal != null) return null
        passengerGoal?.step(context)?.let {
            return listOf(context.screen, it.message, it.target)
        }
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
        wakeJob?.cancel()
        wakeJob = null
        removeWindow(panel, "panel")
        panel = null
        panelBounds = null
        updateGraphicsViewport()
    }

    private fun endGuidance() {
        proactiveSilenced = false
        passengerAnnouncements.reset()
        proactiveMessage = null
        lastProactiveMessage = null
        inlineVoice.cancel()
        cancelAssist()
        clearOnlineReply()
        assistMemory = AssistMemory()
        recentGeneralItem = null
        passengerGoal = null
        rememberedCashPreference = false
        assistSessionId = UUID.randomUUID().toString()
        session.end()
        dismissals = 0
        session.selectGoal(GuidanceGoal.BOOK)
        requestedDestination = null
        transcript = null
        replyBeforeMic = null
        recognitionFailed = false
        retryVoiceLanguage = null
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
        ) + context.dismissControls + context.controls.values.filterNot { it.target.onlineSupported }.map { it.bounds }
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
            context.dismissControls + listOfNotNull(activeTarget?.bounds, plan.target?.bounds)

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
