package net.matasar.keyboard.ime

import kotlin.test.*

class TinyEventsTest {
    @Test fun previewReplacesTailAndCommitsSurviveEmptyEvents() {
        val e = TinyEvents()
        e.accept("""[{"type":"partial","open":[{"text":"Открой"}],"tail":[{"text":"кит"}]}]""".encodeToByteArray())
        assertEquals("Открой кит", e.text(false))
        e.accept("""[{"type":"commit","words":[{"text":"Открой"}]},
            {"type":"partial","open":[],"tail":[{"text":"GitHub"},{"text":",","join":true}]}]""".encodeToByteArray())
        assertEquals("Открой GitHub,", e.text(false))
        e.accept("[]".encodeToByteArray())
        assertEquals("Открой GitHub,", e.text(false))
        e.accept("""[{"type":"commit","words":[{"text":"GitHub!"}]},{"type":"partial","open":[],"tail":[]}]""".encodeToByteArray())
        assertEquals("Открой GitHub!", e.text(true))
    }

    @Test fun finalDropsPendingWordsAndOnlySyntheticEllipsis() {
        val e = TinyEvents()
        e.accept("""[{"type":"partial","open":[],"tail":[{"text":"draft"}]}]""".encodeToByteArray())
        assertEquals("", e.text(true))
        e.accept("""[{"type":"eou","p":0.42},{"type":"commit","words":[{"text":"Код..."}]}]""".encodeToByteArray())
        assertEquals("Код", e.text(true))
        e.accept("""[{"type":"eou","p":0.9},{"type":"replace","words":[{"text":"Почекай..."}]}]""".encodeToByteArray())
        assertEquals("Почекай...", e.text(true))
    }

    @Test fun joiningAWordAcrossCommitAndPreviewKeepsUnicode() {
        val e = TinyEvents()
        e.accept("""[{"type":"commit","words":[{"text":"iKeyboard"}]},
           {"type":"partial","open":[{"text":"!","join":true}],"tail":[{"text":"Привіт"}]}]""".encodeToByteArray())
        assertEquals("iKeyboard! Привіт", e.text(false))
        assertEquals("iKeyboard", e.text(true))
    }
}
