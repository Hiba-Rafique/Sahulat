package com.example.sahulat.assist

import com.example.sahulat.R
import com.example.sahulat.guidance.AirConditioning
import com.example.sahulat.guidance.PaymentMethod
import com.example.sahulat.guidance.SemanticScreen
import com.example.sahulat.guidance.Vehicle

internal fun bookingReviewWarnings(screen: SemanticScreen, preferences: RidePreferences, requiresCash: Boolean): List<Int> =
    buildList {
        val budget = preferences.budgetPkr
        val selected = screen.selectedRide
        val fare = screen.currentFare
        if (budget != null && fare != null && fare.isRupees && fare.amount > budget.toBigDecimal()) {
            add(R.string.coverage_review_budget)
        }
        val vehicleConflict = when (preferences.vehicle) {
            VehiclePreference.CAR, VehiclePreference.NO_MOTORCYCLE -> selected?.vehicle == Vehicle.MOTORCYCLE
            VehiclePreference.MOTORCYCLE -> selected?.vehicle == Vehicle.CAR
            VehiclePreference.ANY -> false
        }
        if (vehicleConflict) add(R.string.coverage_review_vehicle)
        if (preferences.vehicle != VehiclePreference.ANY && (selected == null || selected.vehicle == Vehicle.UNKNOWN)) {
            add(R.string.coverage_review_vehicle_unknown)
        }
        if (preferences.acRequired) {
            when (selected?.airConditioning) {
                AirConditioning.NO -> add(R.string.coverage_review_ac)
                AirConditioning.UNKNOWN, null -> add(R.string.coverage_review_ac_unknown)
                AirConditioning.YES -> Unit
            }
        }
        if (requiresCash) {
            when (screen.payment) {
                PaymentMethod.CASH -> Unit
                null -> add(R.string.coverage_review_cash_unknown)
                else -> add(R.string.coverage_review_cash)
            }
        }
    }
