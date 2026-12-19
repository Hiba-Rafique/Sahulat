package com.example.sahulat.voice

import com.example.sahulat.assist.SpokenControl
import com.example.sahulat.assist.spokenControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationLanguageTest {
    private val auto = VoiceLanguageMode.AUTOMATIC
    private val english = VoiceLanguage.ENGLISH
    private val urdu = VoiceLanguage.URDU

    @Test fun switchesBetweenEnglishUrduScriptAndRomanUrdu() {
        assertEquals(english, responseLanguage("Where can I change my pickup?", urdu, auto))
        assertEquals(urdu, responseLanguage("Mere paas sirf 600 rupay hain.", english, auto))
        assertEquals(english, responseLanguage("No bike please.", urdu, auto))
        assertEquals(urdu, responseLanguage("AC wali kitne ki hai?", english, auto))
        assertEquals(urdu, responseLanguage("Package deliver krwana hai", english, auto))
        assertEquals(urdu, responseLanguage("Refund karwaana hai", english, auto))
        assertEquals(urdu, responseLanguage("مجھے Mini ride چاہیے، budget 500 ہے۔", english, auto))
        assertEquals(english, responseLanguage("Okay, show me where.", urdu, auto))
    }

    @Test fun shortRepliesKeepTheConversationLanguage() {
        for (reply in listOf("600", "Okay.", "yes", "Mini", "AC", "Ji")) {
            assertEquals(urdu, responseLanguage(reply, urdu, auto))
            assertEquals(english, responseLanguage(reply, english, auto))
        }
    }

    @Test fun explicitLanguageAndFixedModeAreRespected() {
        val request = explicitLanguageRequest("Reply in Urdu, how much is the fare?")
        assertEquals(LanguageRequest(urdu, "how much is the fare?"), request)
        assertEquals(LanguageRequest(urdu, ""), explicitLanguageRequest("اردو میں بتائیں۔"))
        assertEquals(urdu, responseLanguage("Urdu mein batao", english, auto))
        assertEquals(LanguageRequest(english, ""), explicitLanguageRequest("Mainay English mein baat krni hai."))
        assertEquals(LanguageRequest(english, ""), explicitLanguageRequest("I wanna talk in English"))
        assertEquals(LanguageRequest(english, ""), explicitLanguageRequest("مجھے انگلش میں بات کرنی ہے۔"))
        assertEquals(LanguageRequest(english, ""), explicitLanguageRequest("آئی وانا ٹاک ان انگلش"))
        assertEquals(LanguageRequest(english, ""), explicitLanguageRequest("English please"))
        assertEquals(english, responseLanguage("Mujhay samajh nahi aayi.", urdu, VoiceLanguageMode.ENGLISH))
        assertEquals(urdu, responseLanguage("How do I go back?", english, VoiceLanguageMode.URDU))
    }

    @Test fun assistantCommandsAreLocalAndDoNotSwallowRideQuestions() {
        assertEquals(SpokenControl.END, spokenControl("I don't need help anymore."))
        assertEquals(SpokenControl.END, spokenControl("Bas ab rehnay do"))
        assertEquals(SpokenControl.END, spokenControl("بس اب رہنے دیں۔"))
        assertEquals(SpokenControl.STOP_SPEAKING, spokenControl("Chup ho jao"))
        assertEquals(SpokenControl.OPEN_TEXT, spokenControl("Mujhe likh kar poochna hai"))
        assertEquals(SpokenControl.OPEN_TEXT, spokenControl("Let me write my question."))
        assertEquals(SpokenControl.RESUME, spokenControl("Acha, ab batao"))
        assertEquals(SpokenControl.REPEAT, spokenControl("Phir se bolo"))
        assertNull(spokenControl("How do I stop a ride request?"))
        assertNull(spokenControl("Can you tell the driver to stop talking?"))
    }
}
