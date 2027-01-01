package net.matasar.keyboard.ime

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import net.matasar.keyboard.settings.Settings
import kotlin.test.*

class BilingualSpeechTest {
    @Test fun legacySettingsAndLayoutSnapshot() {
        val old = Json.decodeFromString<Settings>("""{"heightScale":0.9,"liveDictation":false}""")
        assertFalse(old.liveDictation)
        assertTrue(old.developerTerms && old.vocabularyHelp)
        assertEquals(VoiceLanguage.AUTOMATIC, old.voiceLanguage)
        val recording = VoiceRequest(old.voiceLanguage.resolve("ru"), false, true, true)
        assertEquals(VoiceLocale.EN, old.voiceLanguage.resolve("en_US"))
        assertEquals(VoiceLocale.EN, old.voiceLanguage.resolve("en-GB"))
        assertEquals(VoiceLocale.RU, recording.locale)
        assertEquals(VoiceLocale.EN, VoiceLanguage.ENGLISH.resolve("ru"))
        assertEquals(VoiceLocale.RU, VoiceLanguage.RUSSIAN.resolve("en_US"))
    }

    @Test fun automaticLayoutAndManualModesForTheSharedModel() {
        assertEquals("uk", VoiceLanguage.AUTOMATIC.resolve("uk-UA").code)
        assertEquals("ru", VoiceLanguage.AUTOMATIC.resolve("fr").code)
        assertEquals("uk", VoiceLanguage.UKRAINIAN.resolve("ru").code)
        assertEquals("en", VoiceLanguage.ENGLISH.resolve("uk").code)
        assertTrue(Settings().voiceInput)
        assertNull(Settings().voiceKeyboard)
    }

    @Test fun cleanupOnlyOffersKnownLegacyWeights() {
        val root = Files.createTempDirectory("upgrade").toFile()
        try {
            val old = root.resolve("GigaAM-Dev-Q8_0.gguf")
            old.createNewFile()
            root.resolve("personal-vocabulary.json").createNewFile()
            root.resolve("other.gguf").createNewFile()
            assertEquals(listOf(old), legacyVoiceFiles(root))
            assertTrue(old.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun longNativeRecordingUsesUniqueBlocksAndFlushesEvenOnExactBoundary() {
        val blocks = StreamingBlocks()
        val frame = FloatArray(FRAME)
        var seen = 0
        var boundaries = 0
        fun consume(packet: SpeechWindow) {
            for (sample in packet.audio) {
                if (sample != (++seen).toFloat()) fail("Discontinuity at $seen")
            }
            if (packet.final) boundaries++
        }
        repeat(25 * 124) { index ->
            for (i in frame.indices) frame[i] = (index * FRAME + i + 1).toFloat()
            blocks.add(frame, FRAME)?.let(::consume)
        }
        val end = blocks.finish()!!
        assertEquals(0, end.audio.size)
        consume(end)
        assertNull(blocks.finish())
        assertEquals(AUDIO_RATE * 124, seen)
        assertEquals(3, boundaries)
    }

    @Test fun englishBoundaryPrefersQuietAndKeepsTail() {
        val blocks = StreamingBlocks()
        repeat(300) { blocks.add(FloatArray(FRAME) { 0.3f }, FRAME) }
        repeat(12) { blocks.add(FloatArray(FRAME), FRAME) }
        assertTrue(blocks.add(FloatArray(FRAME), FRAME)!!.final)
        blocks.add(FloatArray(FRAME), 33)
        assertEquals(33, blocks.finish()!!.audio.size)
    }

    @Test fun developerVocabularySupportsMixedSpeech() {
        val terms = Vocabulary(emptyList(), true)
        assertEquals("Запусти GitHub Actions и Claude Code, проверь vLLM.",
            terms.correct("Запусти гитхаб экшнс и клод код, проверь ви эл эл эм."))
        assertEquals("FastAPI, PostgreSQL, CI/CD and TypeScript.",
            terms.correct("fast api, postgre sql, ci cd and type script."))
        assertEquals("GitHub Actions", terms.correct("git hub actions"))
    }

    @Test fun noRewritingInsideAddressesIdentifiersOrOrdinaryWords() {
        val sentence = "github.com me@github.io /github/path github_cli notgithub полкотлина rust docker курорт"
        assertEquals(sentence, Vocabulary(emptyList(), true).correct(sentence))
        assertEquals("github", Vocabulary(emptyList(), false).correct("github"))
    }

    @Test fun customVocabularyOverridesBuiltinsAndCanBeDeleted() {
        val records = listOf(VoiceTerm("myProduct", listOf("my product", "гитхаб")))
        val terms = Vocabulary(records, true)
        assertEquals("myProduct myProduct", terms.correct("My Product гитхаб"))
        val root = Files.createTempDirectory("terms").toFile()
        try {
            VoiceTerms.save(root, records)
            assertEquals(records, VoiceTerms.load(root))
            VoiceTerms.save(root, listOf(VoiceTerm("Other")))
            assertEquals("Other", VoiceTerms.load(root).single().term)
            VoiceTerms.save(root, emptyList())
            assertTrue(VoiceTerms.load(root).isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun jsonRoundTripAndAbuseLimits() {
        val entries = listOf(VoiceTerm("C++", listOf("си плюс плюс", "c plus plus")))
        assertEquals(entries, VoiceTerms.read(VoiceTerms.encode(entries).inputStream()))
        assertEquals("C++", Vocabulary(entries, false).correct("Си плюс плюс"))
        assertFails { VoiceTerms.read("broken".byteInputStream()) }
        assertFails { VoiceTerms.read(ByteArray(530000).inputStream()) }
        assertFails { VoiceTerms.validate(listOf(VoiceTerm("abc", listOf("ABC")))) }
        assertFails { VoiceTerms.validate(listOf(VoiceTerm("x".repeat(81)))) }
        assertFails { VoiceTerms.validate(listOf(VoiceTerm("a\u0000b"))) }
    }
}
