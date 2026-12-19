package com.example.sahulat.voice

import com.example.sahulat.R
import java.util.Locale

internal enum class VoiceLanguageMode(val label: Int, val fixed: VoiceLanguage? = null) {
    AUTOMATIC(R.string.voice_automatic_language),
    ENGLISH(R.string.voice_english, VoiceLanguage.ENGLISH),
    URDU(R.string.voice_urdu, VoiceLanguage.URDU),
}

private val tokens = Regex("""[\p{L}\p{M}]+""")
private val commonRomanUrdu = setOf(
    "mujhe", "mujhay", "muje", "chahiye", "chahye", "chahiy", "jana", "jaana", "jani", "mera", "meri", "mere",
    "paas", "rupay", "rupaye", "kitne", "kitni", "kitna", "kidhar", "kahan", "kahaan", "kyun", "kyu", "kaise",
    "kaisy", "karna", "karo", "karoon", "karain", "karein", "wala", "wali", "walay", "sasta", "sasti",
    "mehnga", "mehngi", "kiraya", "gari", "gaari", "sawari", "batao", "batain", "batayein", "dikhao", "dikha",
    "dobara", "dubara", "phir", "rehne", "rehnay", "samajh", "likhna", "likh", "poochna", "kholo", "nahi",
    "nahin", "mat", "acha", "achha", "ammi", "abba", "sirf", "lekin", "zyada", "doosri", "pehli", "pichli",
)
private val weakRomanUrdu = setOf("me", "mein", "main", "ka", "ki", "ke", "ko", "hai", "hain", "kya", "ab", "aur", "se", "tak")
private val romanUrduVerbs = Regex("""k(?:a)?r(?:w(?:a|aa)n[aeiy]|n[aeiy])|(?:bhej|bhijw)(?:na|ni|ana|ani|wa|wana)""")
private val englishCues = setOf(
    "the", "i", "my", "you", "your", "is", "are", "can", "could", "would", "should", "how", "why", "where",
    "which", "want", "need", "please", "without", "under", "show", "tell", "choose", "cheapest", "again", "stop",
    "help", "no", "instead", "thanks", "more", "cheaper", "expensive", "cost", "take", "go", "left", "forgot", "a",
)
private val neutral = setOf("yes", "yeah", "yep", "no", "ok", "okay", "sure", "haan", "han", "ji", "nahi", "nahin")

internal data class LanguageRequest(val language: VoiceLanguage, val remaining: String)

private val languageRequests = listOf(
    """(?:please\s+)?(?:speak|reply|answer|respond|explain|tell me|say it)(?:\s+to me)?\s+in\s+(english|urdu)""",
    """(?:i (?:want|would like|need) to|i wanna|can we|could we|let['’]?s) (?:speak|talk|chat|continue) in (english|urdu)""",
    """(?:(?:main(?:ay|ne)?|mein(?: ne)?|mujh[ea]y?|hum(?: ne)?|humein) )?(english|angrezi|inglish|urdu) (?:mein|main|me) (?:batao|bataiye|batayein|bolo|bolain|samjhao|(?:baat|bat|guftagu) (?:karni|karna|krni|krna|karein|karain)(?: hai| he| hy)?)""",
    """(?:(?:میں نے|مجھے|ہمیں|میں|ہم) )?(انگریزی|انگلش|اردو) میں (?:بتائیں|بتاؤ|بولیں|سمجھائیں|(?:بات|گفتگو) (?:کرنی|کرنا|کریں|کرو)(?: ہے| (?:چاہتا|چاہتی) ہوں)?)""",
    """آئی (?:وانا|وانٹ ٹو) (?:ٹاک|سپیک|اسپیک) (?:ان|اِن) (انگلش|انگریزی|اردو)""",
).map { Regex("""^${it}(?:\s+(?:please|پلیز))?(?:\s*[,،:؛.?!؟۔]\s*|\s+|$)""", RegexOption.IGNORE_CASE) }
private val languageOnly = Regex(
    """^(?:in )?(english|angrezi|inglish|urdu|انگریزی|انگلش|اردو)(?:\s+(?:please|mein|main|میں|پلیز))?[.?!؟۔]*$""",
    RegexOption.IGNORE_CASE,
)

internal fun explicitLanguageRequest(text: String): LanguageRequest? {
    val phrase = text.trim()
    val match = languageRequests.firstNotNullOfOrNull { it.find(phrase) } ?: languageOnly.matchEntire(phrase) ?: return null
    val named = match.groupValues[1].lowercase(Locale.ROOT)
    val language = if (named == "urdu" || named == "اردو") VoiceLanguage.URDU else VoiceLanguage.ENGLISH
    return LanguageRequest(language, phrase.substring(match.range.last + 1).trim())
}

internal fun responseLanguage(
    text: String,
    recent: VoiceLanguage,
    mode: VoiceLanguageMode,
    detected: VoiceLanguage? = null,
): VoiceLanguage {
    mode.fixed?.let { return it }
    explicitLanguageRequest(text)?.let { return it.language }
    val words = tokens.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
    if (words.isEmpty() || words.all { it in neutral }) return recent
    val script = words.count { word -> word.any { it.isLetter() && it in '\u0600'..'\u06ff' } }
    if (script > 0) return VoiceLanguage.URDU
    val roman = words.count { it in commonRomanUrdu || romanUrduVerbs.matches(it) }
    val weak = words.count { it in weakRomanUrdu }
    val english = words.count { it in englishCues }
    return when {
        roman > 0 && (english == 0 || roman * 2 + weak >= english) ||
            weak >= 2 && english == 0 -> VoiceLanguage.URDU
        english > 0 -> VoiceLanguage.ENGLISH
        else -> detected ?: recent
    }
}

internal val VoiceLanguage.other get() = if (this == VoiceLanguage.ENGLISH) VoiceLanguage.URDU else VoiceLanguage.ENGLISH
