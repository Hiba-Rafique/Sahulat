package com.example.sahulat.voice

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

internal enum class VoiceLanguage(val tag: String) {
    ENGLISH("en-US"), URDU("ur-PK");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    fun context(base: Context): Context = base.createConfigurationContext(
        Configuration(base.resources.configuration).apply { setLocales(LocaleList(this@VoiceLanguage.locale)) },
    )
}

internal class VoicePreferences(context: Context) {
    private val storage = context.getSharedPreferences("voice_preferences", Context.MODE_PRIVATE)

    var languageMode: VoiceLanguageMode
        get() = VoiceLanguageMode.entries.firstOrNull { it.name == storage.getString("language_mode", null) }
            ?: VoiceLanguageMode.AUTOMATIC
        set(value) {
            val editor = storage.edit().putString("language_mode", value.name)
            value.fixed?.let { editor.putString("language", it.tag) }
            editor.apply()
        }
    val language: VoiceLanguage
        get() = if (storage.getString("language", null) == VoiceLanguage.URDU.tag) VoiceLanguage.URDU else VoiceLanguage.ENGLISH
    var enabled: Boolean
        get() = storage.getBoolean("enabled", true)
        set(value) { storage.edit().putBoolean("enabled", value).apply() }
    var automatic: Boolean
        get() = storage.getBoolean("automatic", true)
        set(value) { storage.edit().putBoolean("automatic", value).apply() }

    var speed: Float
        get() = storage.getFloat("speed", 0.9f)
        set(value) { storage.edit().putFloat("speed", value.coerceIn(0.7f, 1.2f)).apply() }

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        storage.registerOnSharedPreferenceChangeListener(listener)

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        storage.unregisterOnSharedPreferenceChangeListener(listener)
}
