package net.matasar.keyboard.ime

import java.io.File
import kotlinx.serialization.Serializable

@Serializable
enum class VoiceLanguage { AUTOMATIC, RUSSIAN, ENGLISH, UKRAINIAN;
    fun resolve(layout: String): VoiceLocale = when (this) {
        RUSSIAN -> VoiceLocale.RU
        ENGLISH -> VoiceLocale.EN
        UKRAINIAN -> VoiceLocale.UK
        AUTOMATIC -> when (layout.substringBefore('_').substringBefore('-').lowercase()) {
            "en" -> VoiceLocale.EN
            "uk" -> VoiceLocale.UK
            else -> VoiceLocale.RU
        }
    }
}

enum class VoiceLocale(val code: String) {
    RU("ru"), EN("en"), UK("uk");
    val label get() = "$name · TinyASR-RU-IT"
}

// Upgrades can leave nearly 1 GB of private weights that Android's file picker cannot reach.
internal fun legacyVoiceFiles(root: File) = listOf(
    File(root, "tinyasr-ru-it.tzf"),
    File(root, "GigaAM-Dev-Q8_0.gguf"),
    File(root, "parakeet-unified-en-0.6b.gguf"),
).filter { it.isFile }
