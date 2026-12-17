package com.example.util

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

enum class TtsVoiceTone(
    val label: String,
    val basePitch: Float,
    val rateMultiplier: Float,
    val useNaturalPauses: Boolean
) {
    NATURAL(
        label = "Natural",
        basePitch = 0.97f,
        rateMultiplier = 0.96f,
        useNaturalPauses = true
    ),
    LOW(
        label = "Rendah",
        basePitch = 0.84f,
        rateMultiplier = 0.96f,
        useNaturalPauses = false
    ),
    NORMAL(
        label = "Normal",
        basePitch = 1.0f,
        rateMultiplier = 1.0f,
        useNaturalPauses = false
    ),
    HIGH(
        label = "Tinggi",
        basePitch = 1.15f,
        rateMultiplier = 1.02f,
        useNaturalPauses = false
    );

    companion object {
        fun fromPitch(pitch: Float): TtsVoiceTone {
            return entries.minByOrNull { kotlin.math.abs(it.basePitch - pitch) } ?: NATURAL
        }
    }
}

enum class TtsVoiceStyle(
    val label: String,
    val description: String,
    val pitchOffset: Float,
    val rateMultiplier: Float,
    val preferredVoiceRank: Int
) {
    LUGAS(
        label = "Lugas",
        description = "Jelas, tegas & langsung",
        pitchOffset = -0.02f,
        rateMultiplier = 1.05f,
        preferredVoiceRank = 0
    ),
    TEGAS(
        label = "Tegas",
        description = "Mantap & berwibawa",
        pitchOffset = -0.08f,
        rateMultiplier = 1.02f,
        preferredVoiceRank = 1
    ),
    JERNIH(
        label = "Jernih",
        description = "Bersih & artikulatif",
        pitchOffset = 0.04f,
        rateMultiplier = 1.0f,
        preferredVoiceRank = 2
    ),
    HANGAT(
        label = "Hangat",
        description = "Santai & alami",
        pitchOffset = -0.03f,
        rateMultiplier = 0.95f,
        preferredVoiceRank = 3
    )
}

data class ResolvedVoiceTuning(
    val pitch: Float,
    val speechRate: Float,
    val useNaturalPauses: Boolean
)

fun resolveTtsLocale(languageCode: String): Locale {
    return when (languageCode.trim().lowercase(Locale.ROOT)) {
        "indonesian", "id", "bahasa indonesia" -> Locale("id", "ID")
        "english", "en" -> Locale.US
        "japanese", "ja" -> Locale.JAPAN
        "korean", "ko" -> Locale.KOREA
        "mandarin chinese", "chinese", "zh" -> Locale.SIMPLIFIED_CHINESE
        "spanish", "es" -> Locale("es", "ES")
        "german", "de" -> Locale.GERMANY
        "french", "fr" -> Locale.FRANCE
        "arabic", "ar" -> Locale("ar", "SA")
        else -> Locale.getDefault()
    }
}

fun computeVoiceTuning(
    tone: TtsVoiceTone,
    style: TtsVoiceStyle,
    baseSpeechRate: Float
): ResolvedVoiceTuning {
    val pitch = (tone.basePitch + style.pitchOffset).coerceIn(0.68f, 1.45f)
    val rate = (baseSpeechRate * tone.rateMultiplier * style.rateMultiplier).coerceIn(0.60f, 1.75f)
    return ResolvedVoiceTuning(
        pitch = pitch,
        speechRate = rate,
        useNaturalPauses = tone.useNaturalPauses
    )
}

/**
 * Ranks installed Android TTS voices for the requested locale so crisp,
 * high-quality, low-latency voices ("lugas") are selected ahead of legacy
 * or robotic fallback voices.
 */
fun rankLugasVoices(voices: Collection<Voice>, targetLocale: Locale): List<Voice> {
    if (voices.isEmpty()) return emptyList()
    val matching = voices.filter { voice ->
        val localeMatch = voice.locale?.language.equals(targetLocale.language, ignoreCase = true)
        val features = runCatching { voice.features.orEmpty() }.getOrDefault(emptySet())
        val isInstalled = features.none { it.equals("notInstalled", ignoreCase = true) }
        localeMatch && isInstalled
    }
    if (matching.isEmpty()) return emptyList()

    return matching.sortedWith(
        compareByDescending<Voice> { scoreVoiceClarity(it, targetLocale) }
            .thenBy { it.name }
    )
}

private fun scoreVoiceClarity(voice: Voice, targetLocale: Locale): Int {
    var score = 0
    // Prefer exact region match (e.g., id-ID, en-US)
    if (voice.locale?.country.equals(targetLocale.country, ignoreCase = true) &&
        targetLocale.country.isNotBlank()
    ) {
        score += 45
    }
    // High / Very High quality voices sound far crisper and more natural
    score += when {
        voice.quality >= Voice.QUALITY_VERY_HIGH -> 120
        voice.quality >= Voice.QUALITY_HIGH -> 90
        voice.quality >= Voice.QUALITY_NORMAL -> 45
        else -> 0
    }
    // Lower latency improves responsiveness and crisp delivery
    score += when {
        voice.latency <= Voice.LATENCY_VERY_LOW -> 35
        voice.latency <= Voice.LATENCY_LOW -> 25
        voice.latency <= Voice.LATENCY_NORMAL -> 10
        else -> 0
    }
    // Prefer reliable local/on-device high-clarity voices to avoid stuttering
    if (!voice.isNetworkConnectionRequired) {
        score += 30
    }
    val lowerName = voice.name.lowercase(Locale.ROOT)
    // Prefer modern neural/local crisp voices over legacy robotic synthesizers
    if (lowerName.contains("-local") || lowerName.contains("-language") || lowerName.contains("-x-")) {
        score += 20
    }
    if (lowerName.contains("espeak") || lowerName.contains("pico")) {
        score -= 60
    }
    return score
}

/**
 * Configures a TextToSpeech engine with the requested language, ranked crisp
 * ("lugas") device voice, and natural/stylized prosody tuning.
 */
fun configureCrispTtsEngine(
    engine: TextToSpeech,
    languageCode: String,
    tone: TtsVoiceTone = TtsVoiceTone.NATURAL,
    style: TtsVoiceStyle = TtsVoiceStyle.LUGAS,
    baseSpeechRate: Float = 1.0f
): ResolvedVoiceTuning {
    val locale = resolveTtsLocale(languageCode)
    val langRes = engine.setLanguage(locale)
    val effectiveLocale = if (
        langRes == TextToSpeech.LANG_MISSING_DATA ||
        langRes == TextToSpeech.LANG_NOT_SUPPORTED
    ) {
        Locale.getDefault().also { engine.setLanguage(it) }
    } else {
        locale
    }

    val rankedVoices = runCatching { rankLugasVoices(engine.voices.orEmpty(), effectiveLocale) }
        .getOrDefault(emptyList())
    if (rankedVoices.isNotEmpty()) {
        val chosen = rankedVoices[style.preferredVoiceRank % rankedVoices.size]
        runCatching { engine.voice = chosen }
    }

    val tuning = computeVoiceTuning(tone, style, baseSpeechRate)
    engine.setSpeechRate(tuning.speechRate)
    engine.setPitch(tuning.pitch)
    return tuning
}

/**
 * Splits text into natural spoken segments so Natural tone can insert subtle,
 * human-like breathing pauses between sentences without breaking short utterances.
 */
fun splitForNaturalSpeech(text: String): List<String> {
    val normalized = text
        .replace(Regex("\\s+"), " ")
        .trim()
    if (normalized.isBlank()) return emptyList()

    val rawSegments = normalized
        .split(Regex("(?<=[.!?。！？;])\\s+"))
        .map { it.trim() }
        .filter { it.isNotBlank() }

    if (rawSegments.size <= 1) return listOf(normalized)

    val merged = mutableListOf<String>()
    for (segment in rawSegments) {
        if (merged.isNotEmpty() && merged.last().length < 24 && (merged.last().length + segment.length) < 120) {
            merged[merged.lastIndex] = "${merged.last()} $segment"
        } else {
            merged.add(segment)
        }
    }
    return merged
}

/**
 * Speaks text using the configured crisp voice and natural sentence cadence.
 * Guarantees [utteranceId] is attached to the final utterance so completion
 * callbacks fire accurately after all segments finish.
 */
fun speakWithNaturalProsody(
    engine: TextToSpeech,
    text: String,
    utteranceId: String,
    languageCode: String,
    tone: TtsVoiceTone = TtsVoiceTone.NATURAL,
    style: TtsVoiceStyle = TtsVoiceStyle.LUGAS,
    baseSpeechRate: Float = 1.0f
) {
    val cleaned = text.trim().take(3500)
    if (cleaned.isBlank()) return

    val tuning = configureCrispTtsEngine(
        engine = engine,
        languageCode = languageCode,
        tone = tone,
        style = style,
        baseSpeechRate = baseSpeechRate
    )

    val segments = if (tuning.useNaturalPauses) splitForNaturalSpeech(cleaned) else listOf(cleaned)
    if (segments.size <= 1) {
        engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
        return
    }

    segments.forEachIndexed { index, segment ->
        val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val isLast = index == segments.lastIndex
        val segId = if (isLast) utteranceId else "${utteranceId}_seg_$index"
        engine.speak(segment, queueMode, Bundle(), segId)
        if (!isLast) {
            val pauseMs = when {
                segment.endsWith("?") || segment.endsWith("!") -> 210L
                segment.endsWith(";") -> 140L
                else -> 165L
            }
            engine.playSilentUtterance(pauseMs, TextToSpeech.QUEUE_ADD, "${utteranceId}_pause_$index")
        }
    }
}
