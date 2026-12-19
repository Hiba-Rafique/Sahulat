package com.example.sahulat.assist

import java.util.Locale

internal enum class SpokenControl { REPEAT, STOP_SPEAKING, PAUSE, END, OPEN_TEXT, RESUME }

private val commands = mapOf(
    SpokenControl.REPEAT to
        """repeat(?: that| it| the (?:last )?(?:answer|instruction))?|(?:say|tell me) (?:that|it)(?: to me)? again|(?:do|du|dou)bara (?:batao|batayein|bolo|bolain)|phir se (?:bolo|batao|batayein)|(?:دوبارہ|پھر سے) (?:بتائیں|بتاؤ|بولیں|کہیں)""",
    SpokenControl.STOP_SPEAKING to
        """stop (?:talking|speaking|reading)|be quiet|bas karo|بس کرو|بس کریں|(?:bas )?(?:chup(?: ho jao)?|bolna band (?:karo|karen|karein))|(?:بولنا بند (?:کریں|کرو)|چپ (?:ہو جاؤ|رہیں)|خاموش رہیں)""",
    SpokenControl.PAUSE to
        """pause(?: (?:the )?guidance| for a moment)?|guidance roko|zara ruko|ذرا رکیں|(?:رہنمائی|مدد) روکیں""",
    SpokenControl.END to
        """(?:end|stop|quit|cancel) (?:the )?(?:guidance|guiding me|helping me)|let me do it myself|i (?:do not|don['’]?t) need (?:your )?help (?:anymore|any more)|(?:bas )?(?:ab )?reh(?:ne|nay) (?:do|dein|den)|(?:ab )?guide mat (?:karo|karein)|guidance khatam karo|(?:بس )?(?:اب )?رہنے (?:دیں|دو)|(?:رہنمائی|مدد) (?:ختم|بند) (?:کریں|کرو)|(?:اب )?مدد (?:نہیں چاہیے|مت کریں)""",
    SpokenControl.OPEN_TEXT to
        """(?:i (?:want|would like) to|let me|can i) (?:type|write)(?: (?:my|the|a) question)?|(?:open|show)(?: me)? (?:the )?(?:keyboard|text (?:box|input))|(?:mujhe|mujhay) (?:likh(?: kar)? (?:poochna|puchna)|type karna) hai|(?:keyboard|text input) (?:kholo|kholein)|(?:کی بورڈ|کیبورد) (?:کھولیں|کھولو)|مجھے (?:لکھ کر پوچھنا|سوال لکھنا) ہے""",
    SpokenControl.RESUME to
        """(?:resume|continue|restart) (?:the )?(?:guidance|guiding me|helping me)|carry on|keep (?:guiding|helping) me|(?:(?:acha|achha|accha) )?ab (?:batao|batayein|guide (?:karo|karein))|(?:اب (?:بتائیں|رہنمائی کریں)|رہنمائی جاری رکھیں|مدد جاری رکھیں)""",
).mapValues { Regex("""(?:please |پلیز )?(?:${it.value})(?: please| پلیز)?""") }

internal fun spokenControl(query: String): SpokenControl? {
    val phrase = query.lowercase(Locale.ROOT).trim().replace(Regex("""[,.!?؟۔،;؛\s]+"""), " ").trim()
    return commands.entries.firstOrNull { it.value.matches(phrase) }?.key
}
