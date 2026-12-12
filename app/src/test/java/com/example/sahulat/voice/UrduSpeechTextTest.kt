package com.example.sahulat.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class UrduSpeechTextTest {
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
