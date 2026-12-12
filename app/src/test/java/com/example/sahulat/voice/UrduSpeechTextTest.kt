package com.example.sahulat.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class UrduSpeechTextTest {
    @Test fun routesSpeechByPredominantLanguageAndSplitsLongUrduWithoutLosingText() {
        val mixed = "کرایہ دیکھیں، پھر Ride A/C والا کارڈ کھولیں۔"
        assertEquals(VoiceLanguage.URDU, speechLanguage(mixed, VoiceLanguage.ENGLISH))
        assertEquals(VoiceLanguage.ENGLISH, speechLanguage("Check the fare.", VoiceLanguage.URDU))
        val text = List(12) { mixed }.joinToString(" ")
        val parts = urduSpeechParts(text)
        assertEquals(text, parts.joinToString(" "))
        org.junit.Assert.assertTrue(parts.size > 1 && parts.all { it.length <= 160 })
    }
    @Test fun keepsDisplayValuesWhileSpeakingRupeesAndKnownAbbreviations() {
        val displayed = "Mini، PKR 600۔ Ride A/C۔"
        assertEquals("منی، چھ سو روپے۔ Ride اے سی۔", prepareUrduSpeech(displayed))
        assertEquals("PKR 600", displayed.substringAfter("، ").substringBefore("۔"))
        assertEquals("ایک روپیہ، بارہ ہزار تین سو پینتالیس روپے", prepareUrduSpeech("Rs 1، 12,345 روپے"))
    }

    @Test fun speaksUrduDigitsAndDecimalsWithoutRounding() {
        assertEquals("چھ سو روپے", prepareUrduSpeech("۶۰۰ روپے"))
        assertEquals("ایک سو پچیس اعشاریہ پانچ صفر روپے", prepareUrduSpeech("PKR 125.50"))
        assertEquals("صفر پانچ", prepareUrduSpeech("05"))
    }
}
