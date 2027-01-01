package net.matasar.keyboard.ime

import net.matasar.keyboard.settings.Settings
import kotlin.test.*

class SpeechWindowsTest {
    @Test fun streamingStillSegmentsAtPausesWithPreviewDisabled() {
        assertTrue(Settings().liveDictation)
        assertFalse(Settings(liveDictation = false).liveDictation)
        val blocks = StreamingBlocks()
        var samples = 0
        var finals = 0
        repeat(320) { index ->
            val frame = FloatArray(FRAME) { if (index < 300) 0.1f else 0f }
            blocks.add(frame, FRAME)?.let {
                samples += it.audio.size
                if (it.final) finals++
            }
        }
        assertEquals(1, finals)
        samples += blocks.finish()!!.audio.size
        assertEquals(320 * FRAME, samples)
        assertNull(blocks.finish())
    }

    @Test fun provisionalWordsAreReplacedAndPunctuationCrossesBoundaries() {
        val t = SpeechTranscript()
        assertEquals("Используй кло", t.update("Используй кло", false))
        assertEquals("Используй Claude Code.", t.update("Используй Claude Code.", true))
        assertEquals("Используй Claude Code, затем", t.update("Запятая затем", false))
        t.update("Запятая затем GitHub Actions точка.", true)
        assertEquals("Используй Claude Code, затем GitHub Actions.", t.result())
    }
}
