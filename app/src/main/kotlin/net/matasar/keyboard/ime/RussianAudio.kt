package net.matasar.keyboard.ime

/** Keep a short tail only for the existing spoken-period check, not a second recording. */
internal class RussianEnding {
    private val blocks = ArrayDeque<FloatArray>()
    private var size = 0

    fun add(samples: FloatArray) {
        blocks.addLast(samples)
        size += samples.size
        while (size - blocks.first().size >= 3 * AUDIO_RATE) size -= blocks.removeFirst().size
    }

    fun finish(text: String, decode: (FloatArray) -> String): Boolean {
        val audio = FloatArray(size)
        var offset = 0
        for (block in blocks) {
            block.copyInto(audio, offset)
            offset += block.size
        }
        blocks.clear()
        size = 0
        if (!text.endsWith('.')) return false
        return explicitlySpokenPeriod(text, russianSpeech(audio) ?: return false, decode)
    }
}

/** Estimate the background to trim trailing silence before checking a spoken period. */
internal fun russianSpeech(samples: FloatArray): FloatArray? {
    if (samples.size < AUDIO_RATE / 5) return null
    val frame = AUDIO_RATE / 50 // 20 ms
    val power = FloatArray(samples.size / frame)
    for (i in power.indices) {
        var sum = 0f
        var squares = 0f
        for (j in i * frame until (i + 1) * frame) {
            val value = samples[j]
            sum += value
            squares += value * value
        }
        val mean = sum / frame
        power[i] = squares / frame - mean * mean
    }

    // A fixed volume threshold alone would discard quiet voices and admit
    // a loud fan. Look for a sustained rise relative to the quiet frames.
    val sorted = power.sortedArray()
    val floor = sorted[sorted.size / 5]
    val threshold = maxOf(0.00000025f, floor * 2.25f)
    var first = -1
    var last = -1
    for (i in 1 until power.size) {
        if (power[i] > threshold && power[i - 1] > threshold) {
            if (first < 0) first = i - 1
            last = i
        }
    }
    if (first < 0) return null
    val margin = AUDIO_RATE / 4
    val start = (first * frame - margin).coerceAtLeast(0)
    val end = ((last + 1) * frame + margin).coerceAtMost(samples.size)
    return if (start == 0 && end == samples.size) samples else samples.copyOfRange(start, end)
}

private val spokenPeriod = Regex("""(?:^|\s)точка[.!?]*$""", RegexOption.IGNORE_CASE)

/** The recognizer sometimes normalizes a spoken "точка" directly into a dot.
 * Recheck only the end of a completed phrase, never each live preview. */
internal fun explicitlySpokenPeriod(text: String, audio: FloatArray, decode: (FloatArray) -> String): Boolean {
    val phrase = text.trimEnd()
    if (!phrase.endsWith('.') || phrase.endsWith("..") || spokenPeriod.containsMatchIn(phrase)) return false
    val tail = AUDIO_RATE * 4 / 5
    if (audio.size <= tail) return false
    val ending = decode(audio.copyOfRange(audio.size - tail, audio.size)).trim()
    return spokenPeriod.containsMatchIn(ending)
}

// Keep the existing Russian noise filter. Match whole tokens before vocabulary edits.
// Keep Cyrillic "окей", OK, quoted words, identifiers and URLs.
private val acknowledgement = Regex(
    """(?<!\S)(?:okay|mm[-‐‑]?hmm|mm[-‐‑]?jmm)[.,!?]*(?=\s|$)""",
    RegexOption.IGNORE_CASE,
)

internal fun cleanRussianWindow(raw: String): String {
    if (!acknowledgement.containsMatchIn(raw)) return raw
    return acknowledgement.replace(raw, "").trim().replace(Regex(" {2,}"), " ")
}
