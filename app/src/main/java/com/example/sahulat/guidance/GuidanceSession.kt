package com.example.sahulat.guidance

internal enum class GuidanceStatus { IDLE, ACTIVE, PAUSED, SUSPENDED }

internal data class GuidanceCue(val target: ResolvedTarget, val isNewStep: Boolean)

internal class GuidanceSession {
    private data class Step(
        val phase: TaskPhase,
        val target: GuidanceTarget,
        val rideKey: String?,
    )

    var status = GuidanceStatus.IDLE
        private set
    var goal = GuidanceGoal.BOOK
        private set
    var mode = AssistanceMode.TEACH
        private set
    private var followingSpokenJourney = false
    val isContinuous get() = mode == AssistanceMode.TEACH || followingSpokenJourney

    private var lastStep: Step? = null
    private var dismissedStep: Step? = null
    private var assistedStep: Step? = null
    private var assistRequested = false

    fun selectGoal(goal: GuidanceGoal) {
        if (this.goal == goal) return
        this.goal = goal
        clearStepState()
    }

    fun selectMode(mode: AssistanceMode) {
        if (this.mode == mode) return
        this.mode = mode
        clearStepState()
    }

    fun startSpokenJourney() {
        followingSpokenJourney = true
        dismissedStep = null
        if (status == GuidanceStatus.IDLE) startOrResume()
    }

    fun startOrResume() {
        if (status != GuidanceStatus.IDLE && status != GuidanceStatus.PAUSED) return
        dismissedStep = null
        status = GuidanceStatus.ACTIVE
        requestAssistance()
    }

    fun requestAssistance() {
        if (status == GuidanceStatus.ACTIVE && !isContinuous) {
            assistRequested = true
            dismissedStep = null
        }
    }

    fun pause() {
        if (status != GuidanceStatus.ACTIVE) return
        status = GuidanceStatus.PAUSED
        clearAssistRequest()
    }

    fun end() {
        status = GuidanceStatus.IDLE
        followingSpokenJourney = false
        clearStepState()
    }

    fun suspend() {
        if (status != GuidanceStatus.ACTIVE) return
        status = GuidanceStatus.SUSPENDED
        clearAssistRequest()
    }

    fun enterInDrive() {
        if (status == GuidanceStatus.SUSPENDED) status = GuidanceStatus.ACTIVE
    }

    fun dismissCurrentStep() {
        if (status == GuidanceStatus.ACTIVE) {
            dismissedStep = lastStep
            clearAssistRequest()
        }
    }

    fun isDismissed(plan: TaskPlan): Boolean {
        val target = plan.target ?: return false
        return dismissedStep == Step(plan.phase, target.target, target.rideKey)
    }

    fun cueFor(plan: TaskPlan): GuidanceCue? {
        if (status != GuidanceStatus.ACTIVE) return null
        val target = plan.target ?: return null
        val step = Step(plan.phase, target.target, target.rideKey)
        if (step == dismissedStep) return null
        if (!isContinuous) {
            if (assistRequested) {
                assistedStep = step
                assistRequested = false
            } else if (assistedStep != step) {
                assistedStep = null
                return null
            }
        }
        val isNewStep = step != lastStep
        dismissedStep = null
        lastStep = step
        return GuidanceCue(target, isNewStep)
    }

    private fun clearAssistRequest() {
        assistedStep = null
        assistRequested = false
    }

    private fun clearStepState() {
        lastStep = null
        dismissedStep = null
        clearAssistRequest()
    }
}
