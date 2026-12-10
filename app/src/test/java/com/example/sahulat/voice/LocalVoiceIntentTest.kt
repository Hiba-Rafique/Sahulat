package com.example.sahulat.voice

import com.example.sahulat.guidance.GuidanceGoal
import com.example.sahulat.guidance.GuidanceTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalVoiceIntentTest {
    @Test fun detectsGoalsAcrossLanguages() {
        for (phrase in listOf("I want the cheapest ride.", "Sab se sasti ride", "سب سے سستی سواری چاہیے")) {
            assertEquals(VoiceIntent.Goal(GuidanceGoal.CHEAPEST_RIDE), LocalVoiceIntent.parse(phrase))
        }
        for (phrase in listOf("AC wali gari chahiye", "اے سی والی گاڑی چاہیے", "AC والی گاڑی چاہیے")) {
            assertEquals(VoiceIntent.Goal(GuidanceGoal.AC_CAR), LocalVoiceIntent.parse(phrase))
        }
        assertEquals(VoiceIntent.Goal(GuidanceGoal.AFFORDABLE_CAR), LocalVoiceIntent.parse("Find an affordable car"))
    }

    @Test fun preservesTheDestinationForManualEntry() {
        assertEquals(VoiceIntent.Destination("hospital"), LocalVoiceIntent.parse("Mujhe hospital jana hai."))
        assertEquals(VoiceIntent.Destination("ہسپتال"), LocalVoiceIntent.parse("مجھے ہسپتال جانا ہے۔"))
        assertEquals(VoiceIntent.Destination("City Hospital"), LocalVoiceIntent.parse("I need to go to City Hospital."))
    }

    @Test fun recognizesQuestionsAndLeavesUnsupportedRequestsUnresolved() {
        assertEquals(VoiceIntent.Next, LocalVoiceIntent.parse("What should I do next?"))
        assertEquals(VoiceIntent.Explain(GuidanceTarget.AUTO_ACCEPT), LocalVoiceIntent.parse("Auto accept kya hai?"))
        assertEquals(VoiceIntent.Fare, LocalVoiceIntent.parse("Kitne paise lagenge?"))
        assertEquals(VoiceIntent.Fare, LocalVoiceIntent.parse("کتنے پیسے لگیں گے؟"))
        assertEquals(VoiceIntent.Review, LocalVoiceIntent.parse("سفر کی تفصیل"))
        assertEquals(VoiceIntent.Unknown, LocalVoiceIntent.parse("Turn on auto accept"))
        assertEquals(VoiceIntent.Unknown, LocalVoiceIntent.parse("AC nahi chahiye"))
    }
}
