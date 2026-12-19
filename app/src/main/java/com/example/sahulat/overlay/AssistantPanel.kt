package com.example.sahulat.overlay


import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.example.sahulat.R
import com.example.sahulat.voice.VoiceLanguage
import com.example.sahulat.assist.assistId
import com.example.sahulat.guidance.AssistanceMode
import com.example.sahulat.guidance.FareKind
import com.example.sahulat.guidance.GuidanceExplanations
import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceStatus
import com.example.sahulat.guidance.InDriveScreen
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.TaskPlan
import com.example.sahulat.guidance.Vehicle
import com.example.sahulat.ui.AssistantIcon

internal class AssistantPanel(
    context: Context,
    private val onSessionAction: () -> Unit,
    private val onChooseGoal: (GuidanceGoal) -> Unit,
    private val onToggleMode: () -> Unit,
    private val onRequestHelp: () -> Unit,
    private val onContentChanged: () -> Unit,
    private val onClear: () -> Unit,
    private val onEnd: () -> Unit,
    private val onClose: () -> Unit,
    private val onSpeak: () -> Unit,
    private val onRetryVoice: () -> Unit,
    private val onType: () -> Unit,
    private val onEditTranscript: () -> Unit,
    private val onOnlineSettings: () -> Unit,
    private val onCancelOnline: () -> Unit,
    private val onReplay: () -> Unit,
    private val onPauseSpeech: () -> Unit,
    private val onMute: () -> Unit,
    private val onReadReview: () -> Unit,
    private val onExplainControls: () -> Unit,
) : LinearLayout(context) {
    private enum class Page { MAIN, GOALS, FARES, REVIEW, CONTROLS, MORE, SETTINGS }

    private data class FareCard(
        val id: String,
        val category: String,
        val vehicle: Vehicle,
        val amount: String,
        val estimated: Boolean,
        val selected: Boolean,
        val recommended: Boolean,
        val obscured: Boolean,
    )

    private data class Presentation(
        val message: Int,
        val status: GuidanceStatus,
        val goal: GuidanceGoal,
        val mode: AssistanceMode,
        val continuous: Boolean,
        val clear: Boolean,
        val stage: Int?,
        val fares: List<FareCard>,
        val comparisonNotes: List<String>,
        val concepts: List<Int>,
        val review: List<String>,
        val reviewWarnings: List<String>,
        val voiceMessage: String?,
        val voiceEnabled: Boolean,
        val speechPaused: Boolean,
        val voiceNote: Int?,
        val onlineBusy: Boolean,
        val hasConversation: Boolean,
        val answerRides: List<String>,
        val transcript: String?,
        val recognitionFailed: Boolean,
        val retryVoiceLanguage: VoiceLanguage?,
        val alternateVoiceLanguage: VoiceLanguage?,
    )

    private val pale = Color.rgb(226, 245, 234)
    private val secondary = Color.rgb(64, 89, 78)
    private val line = Color.rgb(188, 213, 200)
    private val title = label(19f, bold = true).apply {
        isAccessibilityHeading = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val back = button("", AssistantIcon.BACK) {
        show(if (page == Page.GOALS || page == Page.SETTINGS) Page.MORE else Page.MAIN)
    }.apply {
        contentDescription = context.getString(R.string.panel_back)
        gravity = Gravity.CENTER
    }
    private val body = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(12))
    }
    private val scroll = ScrollView(context).apply {
        clipToPadding = false
        addView(body)
    }
    private var page = Page.MAIN
    private var presentation: Presentation? = null
    private var compact = false
    private var sideBySide = true

    init {
        orientation = VERTICAL
        background = shape(AssistantSurface, 18, line)
        clipToOutline = true
        elevation = context.dp(8).toFloat()
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(context.dp(14), 0, context.dp(4), 0)
            addView(back, LayoutParams(context.dp(48), context.dp(48)).apply { marginEnd = context.dp(8) })
            addView(title, LayoutParams(0, -2, 1f))
            addView(button("", AssistantIcon.CLOSE) { onClose() }.apply {
                contentDescription = context.getString(R.string.assistant_close)
                gravity = Gravity.CENTER
            }, LayoutParams(context.dp(48), context.dp(48)))
        })
        addView(scroll, LayoutParams(-1, -2))
    }

    fun update(
        message: Int,
        status: GuidanceStatus,
        goal: GuidanceGoal,
        mode: AssistanceMode,
        continuous: Boolean,
        hasHighlight: Boolean,
        screen: SemanticScreen,
        plan: TaskPlan,
        voiceMessage: String?,
        voiceEnabled: Boolean,
        speechPaused: Boolean,
        voiceNote: Int?,
        onlineBusy: Boolean,
        hasConversation: Boolean,
        answerRides: List<String>,
        transcript: String?,
        reviewWarnings: List<String>,
        recognitionFailed: Boolean,
        retryVoiceLanguage: VoiceLanguage?,
        alternateVoiceLanguage: VoiceLanguage?,
    ) {
        val recommendation = plan.advice?.option
        val unavailable = context.getString(R.string.value_unavailable)
        val fares = screen.options.map {
            FareCard(
                it.assistId, it.category, it.vehicle,
                it.fare?.let { fare ->
                    context.getString(R.string.fare_amount, fare.currency, fare.amount.toPlainString())
                } ?: unavailable,
                it.fare?.kind == FareKind.ESTIMATED, it.selected, it == recommendation, it.targetBounds == null,
            )
        }.sortedWith(compareByDescending<FareCard> { it.recommended }.thenByDescending { it.selected })
        val updated = Presentation(
            message, status, goal, mode, continuous, hasHighlight,
            when (screen.screen) {
                InDriveScreen.HOME, InDriveScreen.ROUTE_SELECTION, InDriveScreen.MAP_LOCATION -> 0
                InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS ->
                    if (goal == GuidanceGoal.REVIEW || screen.selectedRide != null &&
                        (recommendation == null || recommendation.selected)) 2 else 1
                InDriveScreen.PAYMENT_SELECTION, InDriveScreen.RIDE_PREFERENCES -> 1
                else -> null
            },
            fares, GuidanceExplanations.recommendationNotes(context, plan.advice),
            GuidanceExplanations.concepts(screen, mode), GuidanceExplanations.reviewValues(context, screen),
            reviewWarnings,
            voiceMessage, voiceEnabled, speechPaused, voiceNote, onlineBusy, hasConversation, answerRides, transcript,
            recognitionFailed, retryVoiceLanguage, alternateVoiceLanguage,
        )
        val before = presentation
        presentation = updated
        val relevantChange = when (page) {
            Page.MAIN -> before?.message != updated.message || before.voiceMessage != updated.voiceMessage ||
                before.status != updated.status || before.continuous != updated.continuous ||
                before.stage != updated.stage || before.voiceEnabled != updated.voiceEnabled ||
                before.onlineBusy != updated.onlineBusy || before.answerRides != updated.answerRides ||
                before.recognitionFailed != updated.recognitionFailed || before.retryVoiceLanguage != updated.retryVoiceLanguage ||
                (updated.answerRides.size > 1 && before.fares != updated.fares)
            Page.GOALS -> before?.goal != updated.goal || before.mode != updated.mode
            Page.FARES -> before?.fares != updated.fares || before.comparisonNotes != updated.comparisonNotes ||
                before.answerRides != updated.answerRides
            Page.REVIEW -> before?.review != updated.review || before.reviewWarnings != updated.reviewWarnings ||
                before.stage != updated.stage
            Page.CONTROLS -> before?.concepts != updated.concepts
            Page.MORE -> before?.status != updated.status || before.continuous != updated.continuous ||
                before.stage != updated.stage || before.onlineBusy != updated.onlineBusy ||
                before.hasConversation != updated.hasConversation || before.transcript != updated.transcript ||
                before.alternateVoiceLanguage != updated.alternateVoiceLanguage
            Page.SETTINGS -> before?.clear != updated.clear || before.voiceEnabled != updated.voiceEnabled ||
                before.speechPaused != updated.speechPaused || before.voiceNote != updated.voiceNote
        }
        if (relevantChange) render()
    }

    fun showGoalDetails(goal: GuidanceGoal) {
        page = when (goal) {
            GuidanceGoal.REVIEW -> Page.REVIEW
            GuidanceGoal.UNDERSTAND -> Page.CONTROLS
            else -> Page.MAIN
        }
    }

    fun showAnswer() = show(Page.MAIN, announcePage = false)

    fun setAvailableRoom(width: Int, height: Int) {
        val compact = height < context.dp(200)
        val sideBySide = width >= context.dp(280) && resources.configuration.fontScale <= 1.15f
        if (this.compact == compact && this.sideBySide == sideBySide) return
        this.compact = compact
        this.sideBySide = sideBySide
        if (page == Page.REVIEW || page == Page.GOALS) render()
    }

    private fun show(next: Page, announcePage: Boolean = true) {
        page = next
        if (announcePage && next == Page.REVIEW) onReadReview()
        if (announcePage && next == Page.CONTROLS) onExplainControls()
        render(resetScroll = true)
        onContentChanged()
    }

    private fun render(resetScroll: Boolean = false) {
        val state = presentation ?: return
        val position = if (resetScroll) 0 else scroll.scrollY
        val heading = context.getText(when (page) {
            Page.MAIN -> R.string.app_name
            Page.GOALS -> R.string.panel_goals
            Page.FARES -> R.string.panel_fares
            Page.REVIEW -> R.string.panel_review
            Page.CONTROLS -> R.string.panel_controls
            Page.MORE -> R.string.panel_more
            Page.SETTINGS -> R.string.panel_settings
        })
        if (title.text != heading) title.text = heading
        back.visibility = if (page == Page.MAIN) GONE else VISIBLE
        body.removeAllViews()
        when (page) {
            Page.MAIN -> mainPage(state)
            Page.GOALS -> goalPage(state)
            Page.FARES -> faresPage(state)
            Page.REVIEW -> reviewPage(state)
            Page.CONTROLS -> {
                val concepts = state.concepts.ifEmpty { listOf(R.string.assistant_no_concepts) }
                concepts.forEach { body.addSpaced(label(15f).apply { setText(it) }) }
            }
            Page.MORE -> morePage(state)
            Page.SETTINGS -> settingsPage(state)
        }
        scroll.post { scroll.scrollTo(0, position) }
    }

    private fun mainPage(state: Presentation) {
        val status = label(17f).apply {
            if (state.voiceMessage == null) setText(state.message) else text = state.voiceMessage
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        if (state.onlineBusy) {
            body.addSpaced(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (state.voiceMessage == context.getString(R.string.voice_listening)) {
                    addView(ImageView(context).apply {
                        setImageDrawable(AssistantIcon.MIC.drawable(AssistantGreen, context.dp(24)))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LayoutParams(context.dp(32), context.dp(32)))
                }
                addView(status, LayoutParams(0, -2, 1f))
                addView(ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                    isIndeterminate = true
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(context.dp(24), context.dp(24)))
            })
            body.addSpaced(button(context.getString(R.string.ai_cancel), AssistantIcon.CLOSE, onClick = onCancelOnline))
            return
        }
        body.addSpaced(status)
        if (state.recognitionFailed) {
            val retry = state.retryVoiceLanguage
            if (retry != null) {
                val label = if (retry == VoiceLanguage.URDU) R.string.voice_retry_urdu else R.string.voice_retry_english
                body.addSpaced(button(context.getString(label), AssistantIcon.MIC, primary = true, onClick = onRetryVoice))
            } else body.addSpaced(button(context.getString(R.string.ai_ask), AssistantIcon.MIC, primary = true, onClick = onSpeak))
            body.addSpaced(button(context.getString(R.string.ai_type), AssistantIcon.HELP, onClick = onType))
            return
        }
        if (state.answerRides.isNotEmpty()) {
            val cards = state.answerRides.take(2).mapNotNull { id -> state.fares.firstOrNull { it.id == id } }
                .map { fare ->
                    infoCard(if (fare.vehicle == Vehicle.MOTORCYCLE) AssistantIcon.MOTO else AssistantIcon.CAR,
                        fare.category, fare.amount, emphasized = fare.id == state.answerRides.first())
                }
            if (cards.size == 2 && sideBySide) body.addSpaced(pair(cards[0], cards[1]))
            else cards.forEach { body.addSpaced(it) }
            if (state.answerRides.size > 2) {
                body.addSpaced(button(context.getString(R.string.panel_fares), AssistantIcon.PRICE) { show(Page.FARES) })
            }
        }
        val speak = button(context.getString(R.string.home_speak), AssistantIcon.MIC, primary = true, onClick = onSpeak)
        val type = button(context.getString(R.string.home_type), AssistantIcon.HELP, onClick = onType)
        body.addSpaced(pair(speak, type))
        when {
            state.voiceEnabled && state.voiceMessage != null -> body.addSpaced(
                button(context.getString(R.string.voice_replay), AssistantIcon.SPEAKER, onClick = onReplay),
            )
            state.answerRides.size > 1 || state.stage == 1 || state.stage == 2 -> body.addSpaced(
                button(context.getString(R.string.panel_fares), AssistantIcon.PRICE) { show(Page.FARES) },
            )
            else -> addGuidanceButton(state)
        }
        body.addSpaced(button(context.getString(R.string.panel_more), AssistantIcon.MORE) { show(Page.MORE) })
    }

    private fun addGuidanceButton(state: Presentation, showPause: Boolean = false) {
        val action = when (state.status) {
            GuidanceStatus.IDLE -> R.string.assistant_guide
            GuidanceStatus.PAUSED -> R.string.assistant_resume
            GuidanceStatus.ACTIVE -> when {
                showPause -> R.string.assistant_pause
                !state.continuous -> R.string.assistant_show_help
                else -> return
            }
            GuidanceStatus.SUSPENDED -> return
        }
        val icon = if (action == R.string.assistant_pause) AssistantIcon.PAUSE else AssistantIcon.PLAY
        body.addSpaced(button(context.getString(action), icon) {
            if (action == R.string.assistant_show_help) onRequestHelp() else onSessionAction()
        })
    }

    private fun goalPage(state: Presentation) {
        val cards = GuidanceGoal.entries.map { goal ->
            val selected = state.goal == goal
            val card = button(context.getString(shortGoal(goal)), goalIcon(goal)) {
                showGoalDetails(goal)
                onChooseGoal(goal)
                render(resetScroll = true)
                onContentChanged()
            }
            card.contentDescription = context.getString(goal.label)
            if (selected) {
                card.stateDescription = context.getString(R.string.panel_selected)
                card.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    goalIcon(goal).drawable(AssistantGreen, context.dp(22)), null,
                    AssistantIcon.CHECK.drawable(AssistantGreen, context.dp(19)), null,
                )
            }
            card
        }
        if (sideBySide) {
            cards.chunked(2).forEach { row ->
                body.addSpaced(if (row.size == 2) pair(row[0], row[1]) else row[0])
            }
        } else {
            cards.forEach { body.addSpaced(it) }
        }
        body.addSpaced(button(context.getString(state.mode.label), AssistantIcon.HELP, onClick = onToggleMode).apply {
            contentDescription = context.getString(R.string.panel_mode_action, context.getString(state.mode.label))
        })
    }

    private fun faresPage(state: Presentation) {
        if (state.fares.isEmpty()) body.addSpaced(label(15f).apply { setText(R.string.panel_no_fares) })
        state.fares.sortedBy { state.answerRides.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
            .forEach { ride ->
            val vehicle = when (ride.vehicle) {
                Vehicle.MOTORCYCLE -> AssistantIcon.MOTO
                Vehicle.CAR -> AssistantIcon.CAR
                Vehicle.UNKNOWN -> AssistantIcon.HELP
            }
            val tags = buildList {
                if (ride.recommended) add(context.getString(R.string.panel_suggested))
                if (ride.selected) add(context.getString(R.string.panel_selected))
                if (ride.estimated) add(context.getString(R.string.panel_estimate))
                if (ride.obscured) add(context.getString(R.string.panel_scroll_ride))
            }
            body.addSpaced(infoCard(vehicle, ride.category, ride.amount, tags.joinToString(" · "),
                ride.recommended || ride.id == state.answerRides.firstOrNull()))
        }
        state.comparisonNotes.forEach { note -> body.addSpaced(label(14f).apply { text = note }) }
    }

    private fun reviewPage(state: Presentation) {
        if (!compact) state.stage?.let { body.addSpaced(progress(it)) }
        state.reviewWarnings.forEach { body.addSpaced(label(16f).apply { text = it }) }
        val fields = listOf(
            R.string.panel_pickup to AssistantIcon.PIN, R.string.panel_destination to AssistantIcon.FLAG,
            R.string.panel_ride to AssistantIcon.CAR, R.string.panel_current_fare to AssistantIcon.PRICE,
            R.string.panel_payment to AssistantIcon.PRICE, R.string.panel_auto_accept to AssistantIcon.SETTINGS,
        )
        val cards = fields.zip(state.review).map { (field, value) ->
            infoCard(field.second, context.getString(field.first), value)
        }
        cards.take(2).forEach { body.addSpaced(it) }
        cards.drop(2).chunked(2).forEach { row ->
            body.addSpaced(if (row.size == 2) pair(row[0], row[1]) else row[0])
        }
    }

    private fun morePage(state: Presentation) {
        if (state.transcript != null) {
            body.addSpaced(label(14f).apply { text = context.getString(R.string.ai_you_said, state.transcript) })
            body.addSpaced(button(context.getString(R.string.ai_edit_question), AssistantIcon.HELP,
                onClick = onEditTranscript))
        }
        body.addSpaced(button(context.getString(R.string.ai_type), AssistantIcon.HELP, onClick = onType))
        if (state.transcript != null) state.alternateVoiceLanguage?.let { language ->
            val label = if (language == VoiceLanguage.URDU) R.string.voice_retry_urdu else R.string.voice_retry_english
            body.addSpaced(button(context.getString(label), AssistantIcon.MIC, onClick = onRetryVoice))
        }
        body.addSpaced(button(context.getString(R.string.panel_goals), AssistantIcon.FLAG) { show(Page.GOALS) })
        if (state.stage == 1 || state.stage == 2) {
            body.addSpaced(button(context.getString(R.string.panel_fares), AssistantIcon.PRICE) { show(Page.FARES) })
            body.addSpaced(button(context.getString(R.string.panel_review), AssistantIcon.REVIEW) { show(Page.REVIEW) })
        }
        if (state.status == GuidanceStatus.ACTIVE && !state.continuous) addGuidanceButton(state)
        addGuidanceButton(state, showPause = true)
        if (state.status != GuidanceStatus.IDLE || state.hasConversation || state.onlineBusy) {
            body.addSpaced(button(context.getString(R.string.assistant_end), AssistantIcon.CLOSE, onClick = onEnd))
        }
        body.addSpaced(button(context.getString(R.string.panel_settings), AssistantIcon.SETTINGS) { show(Page.SETTINGS) })
    }

    private fun settingsPage(state: Presentation) {
        state.voiceNote?.let { body.addSpaced(label(14f).apply { setText(it) }) }
        body.addSpaced(button(context.getString(if (state.voiceEnabled) R.string.voice_mute else R.string.voice_unmute),
            AssistantIcon.SPEAKER, onClick = onMute))
        if (state.voiceEnabled) body.addSpaced(button(
            context.getString(if (state.speechPaused) R.string.voice_resume_speech else R.string.voice_pause_speech),
            AssistantIcon.PAUSE, onClick = onPauseSpeech,
        ))
        body.addSpaced(button(context.getString(R.string.panel_controls), AssistantIcon.HELP) { show(Page.CONTROLS) })
        body.addSpaced(button(context.getString(R.string.ai_settings), AssistantIcon.SETTINGS, onClick = onOnlineSettings))
        if (state.clear) body.addSpaced(button(context.getString(R.string.assistant_clear), AssistantIcon.CLOSE, onClick = onClear))
    }

    private fun progress(stage: Int) = LinearLayout(context).apply {
        val stages = listOf(R.string.panel_route_step, R.string.panel_ride_step, R.string.panel_review_step)
        contentDescription = context.getString(R.string.panel_progress, stage + 1, context.getString(stages[stage]))
        isScreenReaderFocusable = true
        stages.forEachIndexed { index, name ->
            addView(label(13f, bold = index == stage).apply {
                text = context.getString(name)
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setTextColor(if (index == stage) Color.WHITE else secondary)
                setPadding(0, context.dp(5), 0, context.dp(5))
                background = shape(if (index == stage) AssistantGreen else pale, 8)
            }, LayoutParams(0, -1, 1f).apply { if (index != 0) marginStart = context.dp(4) })
        }
    }

    private fun infoCard(icon: AssistantIcon, heading: String, value: String, tags: String = "", emphasized: Boolean = false) =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(if (emphasized) pale else Color.WHITE, 12, if (emphasized) AssistantGreen else line)
            setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
            isScreenReaderFocusable = true
            addView(label(13f).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon.drawable(AssistantGreen, context.dp(25)), null, null, null)
            }, LayoutParams(context.dp(36), -2))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(label(13f).apply { text = heading; setTextColor(secondary) })
                addView(label(17f, bold = true).apply { text = value })
                if (tags.isNotEmpty()) addView(label(12f, bold = true).apply { text = tags; setTextColor(AssistantGreen) })
            }, LayoutParams(0, -2, 1f))
        }

    private fun pair(first: View, second: View) = LinearLayout(context).apply {
        if (sideBySide) {
            addView(first, LayoutParams(0, -1, 1f))
            addView(second, LayoutParams(0, -1, 1f).apply { marginStart = context.dp(6) })
        } else {
            orientation = VERTICAL
            addSpaced(first)
            addView(second, LayoutParams(-1, -2))
        }
    }

    private fun LinearLayout.addSpaced(view: View) =
        addView(view, LayoutParams(-1, -2).apply { bottomMargin = context.dp(6) })

    private fun label(size: Float, bold: Boolean = false) = TextView(context).apply {
        setTextSize(size)
        setTextColor(AssistantInk)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(text: String, icon: AssistantIcon, primary: Boolean = false, onClick: () -> Unit) =
        Button(context).apply {
            this.text = text
            isAllCaps = false
            setTextSize(14f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            minHeight = context.dp(48)
            minimumHeight = context.dp(48)
            minWidth = 0
            minimumWidth = context.dp(48)
            val horizontal = context.dp(if (text.isEmpty()) 13 else 9)
            setPaddingRelative(horizontal, context.dp(4), horizontal, context.dp(4))
            val foreground = if (primary) Color.WHITE else AssistantGreen
            setTextColor(foreground)
            compoundDrawablePadding = context.dp(6)
            val image = icon.drawable(foreground, context.dp(20))
            if (text.isEmpty()) setCompoundDrawablesWithIntrinsicBounds(image, null, null, null)
            else setCompoundDrawablesRelativeWithIntrinsicBounds(image, null, null, null)
            backgroundTintList = null
            stateListAnimator = null
            background = RippleDrawable(ColorStateList.valueOf(0x3034A873),
                shape(if (primary) AssistantGreen else pale, 10), null)
            setOnClickListener { onClick() }
        }

    private fun shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = context.dp(radius).toFloat()
        if (stroke != null) setStroke(context.dp(1), stroke)
    }

    private fun shortGoal(goal: GuidanceGoal): Int = when (goal) {
        GuidanceGoal.BOOK -> R.string.goal_book
        GuidanceGoal.CHEAPEST_RIDE -> R.string.panel_goal_cheapest
        GuidanceGoal.AFFORDABLE_CAR -> R.string.panel_goal_car
        GuidanceGoal.AC_CAR -> R.string.panel_goal_ac
        GuidanceGoal.UNDERSTAND -> R.string.panel_controls
        GuidanceGoal.REVIEW -> R.string.panel_review
    }

    private fun goalIcon(goal: GuidanceGoal): AssistantIcon = when (goal) {
        GuidanceGoal.BOOK -> AssistantIcon.PIN
        GuidanceGoal.CHEAPEST_RIDE -> AssistantIcon.PRICE
        GuidanceGoal.AFFORDABLE_CAR -> AssistantIcon.CAR
        GuidanceGoal.AC_CAR -> AssistantIcon.AC
        GuidanceGoal.UNDERSTAND -> AssistantIcon.HELP
        GuidanceGoal.REVIEW -> AssistantIcon.REVIEW
    }
}
