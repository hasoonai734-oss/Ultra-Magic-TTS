package app.futuremagic.tts

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

internal object Voices {
    @JvmStatic fun forLanguage(client: TextToSpeech, locale: Locale): List<Voice> =
        client.voices.orEmpty().filter {
            (it.locale.language == locale.language || it.locale.language == runCatching { locale.getISO3Language() }.getOrNull()) &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.sortedWith(compareBy({ it.locale != locale }, { it.isNetworkConnectionRequired }, { it.name }))

    @JvmStatic fun key(lang: String, pkg: String) = "$lang/$pkg"

    @JvmStatic fun apply(client: TextToSpeech, locale: Locale, chosen: String): Boolean {
        if (chosen.isEmpty() && client.setLanguage(locale) >= 0) {
            // Some engines accept the language but expose no current voice.
            val reported = client.voice?.locale?.language
            if (reported.isNullOrEmpty() || reported == "und" || reported == locale.language ||
                reported == runCatching { locale.getISO3Language() }.getOrNull()) return true
        }
        // setVoice already reports whether the named, language-matched voice loaded.
        return forLanguage(client, locale).any {
            (chosen.isEmpty() || it.name == chosen) && client.setVoice(it) == TextToSpeech.SUCCESS
        }
    }
}
