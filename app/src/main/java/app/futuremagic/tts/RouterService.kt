package app.futuremagic.tts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import java.util.Locale

// Stable voice names for clients that ask for a voice before submitting text.
// Each voice supplies a language hint. Mixed text still uses the user's routes.
abstract class RouterService : TextToSpeechService() {
    private fun locales(): List<Locale> {
        val tags = setOf("ar", "en", "zh", Locale.getDefault().toLanguageTag()) +
            getSharedPreferences("routes", MODE_PRIVATE).all.keys
        return tags.map(Locale::forLanguageTag).filter { it.language.isNotEmpty() }.distinct()
    }

    override fun onGetVoices(): List<Voice> = if (Engines.list(this).isEmpty()) emptyList()
        else locales().map { Voice(it.toLanguageTag(), it, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()) }

    override fun onGetDefaultVoiceNameFor(lang: String, country: String?, variant: String?): String? {
        val locale = Engines.locale(lang, country, variant)
        val available = locales()
        return (available.find { it == locale } ?: available.find { it.language == locale.language }
            ?: available.firstOrNull())?.toLanguageTag()
    }

    override fun onIsValidVoiceName(name: String?): Int =
        if (locales().any { it.toLanguageTag() == name }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(name: String?): Int {
        if (onIsValidVoiceName(name) != TextToSpeech.SUCCESS) return TextToSpeech.ERROR
        val locale = Locale.forLanguageTag(name!!)
        return if (onLoadLanguage(locale.getISO3Language(), locale.country, locale.variant) >= 0)
            TextToSpeech.SUCCESS else TextToSpeech.ERROR
    }
}

class CheckVoiceData : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val tags = setOf("ar", "en", "zh", Locale.getDefault().toLanguageTag()) +
            getSharedPreferences("routes", MODE_PRIVATE).all.keys
        val available = if (Engines.list(this).isEmpty()) arrayListOf() else
            ArrayList(tags.map(Locale::forLanguageTag).mapNotNull {
                runCatching { listOf(it.getISO3Language(), it.getISO3Country(), it.variant)
                    .filter(String::isNotEmpty).joinToString("-") }.getOrNull()
            }.filter(String::isNotEmpty).distinct())
        val data = Intent().putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, available)
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, arrayListOf())
        setResult(if (available.isEmpty()) TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL
            else TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, data)
        finish()
    }
}
