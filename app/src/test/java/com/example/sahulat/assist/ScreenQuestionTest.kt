package com.example.sahulat.assist

import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.SemanticScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenQuestionTest {
    private val screen = SemanticScreen(emptyMap())

    @Test fun fareLocationHasOneSemanticTargetAcrossLanguages() {
        val requests = listOf(
            "Where do I reduce the fare?",
            "کرایہ کم کرنے کے لیے کہاں دباؤں؟",
            "Kiraya kam karne ke liye kahan dabaun?",
            "How can I lower my offer?",
            "کرایہ گھٹاؤں کیسے؟",
        )
        requests.forEach { request ->
            val decision = requireNotNull(screenQuestion(request, screen)) { request }
            assertEquals(AssistIntent.EXPLAIN, decision.intent)
            assertEquals(GuidanceTarget.DECREASE_FARE, decision.target)
            assertTrue(decision.locateControl)
        }
    }

    @Test fun acQueriesUseObservedFactsAndDoNotSetPreferences() {
        listOf("Which ride has AC?", "اے سی والی گاڑی کون سی ہے؟", "AC wali gari konsi hai?").forEach {
            val decision = requireNotNull(screenQuestion(it, screen))
            assertEquals(AssistIntent.AC_LOOKUP, decision.intent)
            assertEquals(RidePreferences(), RidePreferences().applyRequest(decision))
        }
    }

    @Test fun budgetRequestsNormalizeDigitsAndSpokenNumbers() {
        val requests = listOf(
            "What options can I afford with 600 rupees?", "چھ سو روپے میں کون کون سی گاڑیاں ہیں؟",
            "600 ka budget hai options batao.", "۶۰۰ روپے میں کون سی گاڑی ہے؟",
        )
        requests.forEach { request ->
            val decision = requireNotNull(screenQuestion(request, screen)) { request }
            assertEquals(AssistIntent.OPTIONS, decision.intent)
            assertEquals(600, decision.budgetPkr)
        }
    }

    @Test fun openEndedQuestionsStayConversational() {
        assertNull(screenQuestion("What happens if I lower the fare?", screen))
        assertNull(screenQuestion("اگر کرایہ کم کر دوں تو کیا ہوگا؟", screen))
        assertNull(screenQuestion("Is it safe to pay cash?", screen))
        assertNull(screenQuestion("Which cars cost more than 600 rupees?", screen))
        assertNull(screenQuestion("Which cars are over my 600 rupee budget?", screen))
        assertEquals(GuidanceTarget.PAYMENT, screenQuestion("کیش والا آپشن کہاں ہے؟", screen)?.target)
    }
}
