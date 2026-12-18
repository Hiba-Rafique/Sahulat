package com.example.sahulat.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.runBlocking

class UrduSpeechTextTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun routineClipSurvivesRecreatingTheCache() = runBlocking {
        val folder = temporary.newFolder()
        val phrase = "اگلی اسکرین کھولیں۔"
        val wave = ByteArray(48).apply {
            "RIFF".toByteArray().copyInto(this)
            "WAVE".toByteArray().copyInto(this, 8)
        }
        UrduSpeechCache(folder).write(phrase, wave)
        assertArrayEquals(wave, UrduSpeechCache(folder).read(phrase))
        assertNull(UrduSpeechCache(folder).read("دوسری ہدایت۔"))
    }

    @Test fun masksRouteDetailsWithoutRemovingUrduGuidance() {
        val text = "منزل Airport Terminal 1۔ کرایہ PKR 600۔"
        val masked = redactSpeech(text, listOf("Airport Terminal 1", "Airport"), "اسکرین پر لکھی جگہ")
        assertEquals("منزل اسکرین پر لکھی جگہ۔ کرایہ PKR 600۔", masked)
        assertEquals("منزل اسکرین پر لکھی جگہ۔ کرایہ چھ سو روپے۔", prepareUrduSpeech(masked))
    }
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
