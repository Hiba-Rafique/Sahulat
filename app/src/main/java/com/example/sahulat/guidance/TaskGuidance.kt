package com.example.sahulat.guidance

import androidx.annotation.StringRes
import com.example.sahulat.R

internal enum class GuidanceGoal(@get:StringRes val label: Int, val comparesFares: Boolean = false) {
    BOOK(R.string.goal_book),
    CHEAPEST_RIDE(R.string.goal_cheapest, true),
    AFFORDABLE_CAR(R.string.goal_car, true),
    AC_CAR(R.string.goal_ac, true),
    UNDERSTAND(R.string.goal_understand),
    REVIEW(R.string.goal_review),
}

internal enum class AssistanceMode(@get:StringRes val label: Int) {
    TEACH(R.string.mode_teach), ASSIST(R.string.mode_assist),
}

internal enum class TaskPhase {
    WAITING, SET_ROUTE, CHECK_PICKUP, ENTER_DESTINATION, COMPARE_RIDES, REVIEW_RIDE, EXPLAIN_SCREEN,
}

internal data class TaskPlan(
    val phase: TaskPhase,
    val target: ResolvedTarget? = null,
    val advice: RideAdvice? = null,
)

internal object TaskGuidance {
    fun plan(screen: SemanticScreen, goal: GuidanceGoal): TaskPlan {
        val controls = screen.controls
        val step = when (screen.screen) {
            InDriveScreen.HOME -> TaskPlan(
                TaskPhase.SET_ROUTE, controls[GuidanceTarget.DESTINATION] ?: controls[GuidanceTarget.PICKUP],
            )
            InDriveScreen.ROUTE_SELECTION -> {
                val from = controls[GuidanceTarget.FROM]
                val to = controls[GuidanceTarget.TO]
                if (from != null && (from.isFocused || to == null || (screen.pickup == null && !to.isFocused))) {
                    TaskPlan(TaskPhase.CHECK_PICKUP, from)
                } else {
                    TaskPlan(TaskPhase.ENTER_DESTINATION, to)
                }
            }
            InDriveScreen.FARE_SELECTION, InDriveScreen.RIDE_OPTIONS -> {
                val advice = RideComparison.compare(goal, screen.options, screen.selectedRide)
                val recommended = advice?.option
                val fare = controls[GuidanceTarget.CURRENT_FARE] ?: controls[GuidanceTarget.INCREASE_FARE]
                    ?: controls[GuidanceTarget.DECREASE_FARE]
                if (goal.comparesFares && (recommended == null || recommended.key != screen.selectedRide?.key)) {
                    TaskPlan(TaskPhase.COMPARE_RIDES, recommended?.target(), advice)
                } else {
                    TaskPlan(TaskPhase.REVIEW_RIDE, fare ?: screen.selectedRide?.target(), advice)
                }
            }
            InDriveScreen.UNKNOWN -> TaskPlan(TaskPhase.WAITING)
            else -> TaskPlan(TaskPhase.EXPLAIN_SCREEN)
        }
        return if (goal == GuidanceGoal.UNDERSTAND && step.phase != TaskPhase.WAITING) {
            step.copy(phase = TaskPhase.EXPLAIN_SCREEN)
        } else step
    }
}
