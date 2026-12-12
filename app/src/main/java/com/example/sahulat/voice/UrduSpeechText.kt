package com.example.sahulat.voice

private val smallNumbers = """
    صفر ایک دو تین چار پانچ چھ سات آٹھ نو
    دس گیارہ بارہ تیرہ چودہ پندرہ سولہ سترہ اٹھارہ انیس
    بیس اکیس بائیس تئیس چوبیس پچیس چھبیس ستائیس اٹھائیس انتیس
    تیس اکتیس بتیس تینتیس چونتیس پینتیس چھتیس سینتیس اڑتیس انتالیس
    چالیس اکتالیس بیالیس تینتالیس چوالیس پینتالیس چھیالیس سینتالیس اڑتالیس انچاس
    پچاس اکیاون باون ترپن چوّن پچپن چھپن ستاون اٹھاون انسٹھ
    ساٹھ اکسٹھ باسٹھ تریسٹھ چونسٹھ پینسٹھ چھیاسٹھ سڑسٹھ اڑسٹھ انہتر
    ستر اکہتر بہتر تہتر چوہتر پچھتر چھہتر ستتر اٹھہتر اناسی
    اسی اکیاسی بیاسی تراسی چوراسی پچاسی چھیاسی ستاسی اٹھاسی نواسی
    نوے اکانوے بانوے ترانوے چورانوے پچانوے چھیانوے ستانوے اٹھانوے ننانوے
""".trim().split(Regex("\\s+"))

private val units = listOf(10_000_000L to "کروڑ", 100_000L to "لاکھ", 1_000L to "ہزار", 100L to "سو")
private const val amount = """\p{Nd}+(?:,\p{Nd}{3})*(?:[.٫]\p{Nd}+)?"""
private val rupeeLabel = """(?:PKR|Rs\.?|₨|روپے|روپیہ)"""
private val spokenNumbers = Regex(
    """(?<![\p{L}\p{N}])(?:($rupeeLabel)\s*($amount)|($amount)\s*($rupeeLabel)|($amount))(?![\p{L}\p{N}]|[.,٫]\p{Nd})""",
    RegexOption.IGNORE_CASE,
)
private val spokenAbbreviations = mapOf(
    Regex("""(?i)\bA\s*[/.\-]?\s*C\b""") to "اے سی",
    Regex("""(?i)\bauto[ -]?accept\b""") to "آٹو ایکسپٹ",
    Regex("""(?i)\bmini\b""") to "منی",
)

internal fun prepareUrduSpeech(displayed: String): String {
    val numbers = spokenNumbers.replace(displayed) { match ->
        val (_, prefixed, suffixed, _, standalone) = match.destructured
        val text = listOf(prefixed, suffixed, standalone).first { it.isNotEmpty() }
        val parts = text.replace(",", "").split('.', '٫')
        val integer = parts.first()
        val value = integer.toLongOrNull()
        val main = if (value == null || integer.length > 1 && integer.first().digitToIntOrNull() == 0)
            spellDigits(integer) else numberWords(value)
        val fraction = parts.getOrNull(1)?.let { " اعشاریہ " + spellDigits(it) }.orEmpty()
        val currency = if (prefixed.isNotEmpty() || suffixed.isNotEmpty()) {
            if (value == 1L && fraction.isEmpty()) " روپیہ" else " روپے"
        } else ""
        main + fraction + currency
    }
    return spokenAbbreviations.entries.fold(numbers) { text, (pattern, replacement) ->
        pattern.replace(text, replacement)
    }
}

private fun spellDigits(digits: String) = digits.mapNotNull { it.digitToIntOrNull() }
    .joinToString(" ") { smallNumbers[it] }

private fun numberWords(number: Long): String {
    if (number < 100) return smallNumbers[number.toInt()]
    val (size, unit) = units.first { number >= it.first }
    val prefix = "${numberWords(number / size)} $unit"
    val remainder = number % size
    return if (remainder == 0L) prefix else "$prefix ${numberWords(remainder)}"
}
