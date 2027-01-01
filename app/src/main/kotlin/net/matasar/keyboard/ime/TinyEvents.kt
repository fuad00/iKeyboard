package net.matasar.keyboard.ime

import kotlinx.serialization.json.*

/** One native session. Committed words survive updates, open and tail always replace the draft. */
internal class TinyEvents {
    private val committed = StringBuilder()
    private var draft = ""
    private var unfinished = false

    fun accept(bytes: ByteArray) {
        for (item in Json.parseToJsonElement(bytes.decodeToString()).jsonArray) {
            val event = item.jsonObject
            when (event.getValue("type").jsonPrimitive.content) {
                "partial" -> draft = buildString {
                    words(event, "open")
                    words(event, "tail")
                }
                "commit", "replace" -> {
                    if (event["type"]?.jsonPrimitive?.content == "replace") committed.clear()
                    committed.words(event, "words")
                    draft = ""
                }
                "eou" -> unfinished = event.getValue("p").jsonPrimitive.float <= 0.5f
            }
        }
    }

    fun text(final: Boolean): String {
        if (!final) return (committed.toString() + draft).trimStart()
        // A forced stop mid-turn can add a synthetic ellipsis. Never commit an unconfirmed tail.
        val text = committed.toString().trimStart()
        return if (unfinished) text.removeSuffix("...") else text
    }

    private fun StringBuilder.words(event: JsonObject, key: String) {
        for (element in event.getValue(key).jsonArray) {
            val word = element.jsonObject
            if (word["join"]?.jsonPrimitive?.boolean != true) append(' ')
            append(word.getValue("text").jsonPrimitive.content)
        }
    }
}
