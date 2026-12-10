package com.example.sahulat.voice

import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceSession
import com.example.sahulat.guidance.GuidanceTarget
import java.util.Locale

internal sealed interface VoiceIntent {
    data class Goal(val goal: GuidanceGoal) : VoiceIntent
    data class Explain(val element: GuidanceTarget) : VoiceIntent
    data class Destination(val name: String) : VoiceIntent
    data object Next : VoiceIntent
    data object Fare : VoiceIntent
    data object Review : VoiceIntent
    data object Unknown : VoiceIntent
}

internal fun GuidanceSession.followVoiceRequest(intent: VoiceIntent, beforeFare: Boolean) {
    when (intent) {
        is VoiceIntent.Goal -> {
            selectGoal(intent.goal)
            startSpokenJourney()
            startOrResume()
            return
        }
        VoiceIntent.Review -> {
            if (!beforeFare) return
            selectGoal(GuidanceGoal.REVIEW)
        }
        VoiceIntent.Fare -> if (!beforeFare) return
        is VoiceIntent.Destination, VoiceIntent.Next -> Unit
        is VoiceIntent.Explain, VoiceIntent.Unknown -> return
    }
    startSpokenJourney()
}

internal object LocalVoiceIntent {
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val marks = Regex("\\p{M}+")
    private val destinationPatterns = listOf(
        Regex("^(?:i (?:want|need) to go to|take me to) (.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:mujhe|muje|mujhay|hamen|hume) (.+?) (?:jana|jaana)(?: hai| he| hy)?$", RegexOption.IGNORE_CASE),
        Regex("^(?:مجھے|ہمیں) (.+?) (?:جانا|پہنچنا) ہے$"),
    )

    fun parse(input: String): VoiceIntent {
        val raw = input.trim().trimEnd('.', '!', '?', '؟', '۔').take(240)
        val phrase = " ${normalize(raw)} "
        fun has(vararg choices: String) = choices.any { " ${normalize(it)} " in phrase }
        val question = has("what", "why", "explain", "how", "kya", "kyun", "samjhao", "کیا", "کیوں", "سمجھائیں", "بتائیں")

        if (question) {
            val topic = when {
                has("auto accept", "autoaccept", "آٹو ایکسپٹ", "خود قبول", "آٹو قبول") -> GuidanceTarget.AUTO_ACCEPT
                has("cash", "payment", "naqd", "naqad", "کیش", "نقد", "ادائیگی") -> GuidanceTarget.PAYMENT
                has("increase fare", "fare barhao", "کرایہ بڑھانے", "کرایہ بڑھانا") -> GuidanceTarget.INCREASE_FARE
                has("decrease fare", "fare kam", "کرایہ کم", "کرایہ گھٹانا") -> GuidanceTarget.DECREASE_FARE
                has("find drivers", "driver dhoondo", "ڈرائیور ڈھونڈیں") -> GuidanceTarget.FIND_DRIVERS
                has("pickup", "pick up", "پک اپ", "لینے کی جگہ") -> GuidanceTarget.PICKUP
                has("destination", "manzil", "منزل") -> GuidanceTarget.DESTINATION
                else -> null
            }
            if (topic != null) return VoiceIntent.Explain(topic)
        }
        if (has("what should i do next", "next step", "what next", "ab kya karun", "agay kya", "aage kya",
                "اب کیا کروں", "اگلا قدم", "آگے کیا")) return VoiceIntent.Next
        if (has("review ride", "trip review", "review trip", "ride details", "safar ki tafseel",
                "سفر کی تفصیل", "سواری کی تفصیل", "سفر کا خلاصہ")) return VoiceIntent.Review

        for (pattern in destinationPatterns) {
            val name = pattern.matchEntire(raw)?.groupValues?.get(1)?.trim()?.take(100)
            if (!name.isNullOrBlank() && name.any(Char::isLetter)) return VoiceIntent.Destination(name)
        }
        val cheap = has("cheapest", "cheap", "affordable", "lowest fare", "sasti", "sasta", "sasti ride",
            "سستی", "سستا", "کم کرایہ")
        val car = has("car", "gari", "gaari", "گاڑی", "کار")
        val ac = has("ac", "a c", "air conditioned", "air conditioning", "اے سی", "ایئر کنڈیشنڈ")
        if ((cheap || ac) && has("no", "not", "without", "nahin", "nahi", "nhi", "نہیں", "بغیر")) {
            return VoiceIntent.Unknown
        }
        if (ac && (car || has("ride", "سواری"))) return VoiceIntent.Goal(GuidanceGoal.AC_CAR)
        if (cheap && car) return VoiceIntent.Goal(GuidanceGoal.AFFORDABLE_CAR)
        if (cheap) return VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE)

        if (has("how much", "price", "current fare", "kitne paise", "kitne paisay", "kitna kiraya",
                "کرایہ کتنا", "کتنے پیسے", "کتنا کرایہ", "قیمت کیا")) return VoiceIntent.Fare
        if (has("book a ride", "book ride", "ride chahiye", "سواری چاہیے", "سواری بک")) {
            return VoiceIntent.Goal(GuidanceGoal.BOOK)
        }
        if (has("understand the screen", "explain this screen", "screen samjhao", "اسکرین سمجھائیں")) {
            return VoiceIntent.Goal(GuidanceGoal.UNDERSTAND)
        }
        return VoiceIntent.Unknown
    }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace(marks, "").replace('ي', 'ی').replace('ك', 'ک').replace(punctuation, " ").trim()
}
