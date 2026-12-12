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

    var language: VoiceLanguage
        get() = if (storage.getString("language", null) == VoiceLanguage.URDU.tag) VoiceLanguage.URDU else VoiceLanguage.ENGLISH
        set(value) { storage.edit().putString("language", value.tag).apply() }
    var enabled: Boolean
        get() = storage.getBoolean("enabled", false)
        set(value) { storage.edit().putBoolean("enabled", value).apply() }
    var automatic: Boolean
        get() = storage.getBoolean("automatic", true)
        set(value) { storage.edit().putBoolean("automatic", value).apply() }

    var onlineUrdu: Boolean
        get() = storage.getBoolean("online_urdu", false)
        set(value) { storage.edit().putBoolean("online_urdu", value).apply() }
    var speed: Float
        get() = storage.getFloat("speed", 0.9f)
        set(value) { storage.edit().putFloat("speed", value.coerceIn(0.7f, 1.2f)).apply() }

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        storage.registerOnSharedPreferenceChangeListener(listener)

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        storage.unregisterOnSharedPreferenceChangeListener(listener)
}
