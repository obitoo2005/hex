package ly.anoma.hex.speech

/** Fork: live translation. While a translated dictation records, its audio is cut into phrases at the speaker's
 * pauses, and each phrase is translated as soon as it ends, so the English shows while the person still speaks. Between
 * phrases, the phrase still being spoken is guessed now and then ([Step.Guess]) so the newest words show too. On ✓ only
 * the last phrase is left to translate ([rest]), and the phrases' English, joined, is what goes in. */

/** A pause this long after speech ends a phrase. */
internal const val LIVE_PAUSE_MS = 600
/** A phrase spoken without such a pause is cut once it is this long: Whisper's window stays short, so each phrase
 * translates quickly on a phone. */
internal const val LIVE_MAX_MS = 10_000
/** A long phrase is cut at its last quiet block when that leaves at least this much in it, else where it is. */
internal const val LIVE_MIN_CUT_MS = 3_000
/** The phrase still being spoken is guessed at most this often, once it holds this much audio, only while the person
 * is speaking and only when there is speech the last guess didn't hear: in a pause the phrase is about to end anyway. */
internal const val LIVE_GUESS_EVERY_MS = 1_200
internal const val LIVE_MIN_GUESS_MS = 800

/** Cuts a recording into phrases, fed its 40 ms blocks in order, as [SpeechEdges] finds speech: voiced blocks less
 * than [SPEECH_GAP_MS] apart form a stretch, which is speech once it holds [SPEECH_MIN_MS] of voice. Positions are
 * samples from the recording's start. Pure arithmetic, so it is tested on the host. */
internal class LiveCut(private val rate: Int = 16_000) {
    sealed interface Step {
        /** A phrase ended: translate these samples, and keep the English. */
        data class Phrase(val range: IntRange) : Step
        /** The phrase still being spoken so far: show its English until the phrase ends. */
        data class Guess(val range: IntRange) : Step
        data object None : Step
    }

    /** The first sample not yet in a phrase. */
    var from = 0
        private set
    /** Phrases cut so far. */
    var phrases = 0
        private set
    // The current stretch of voiced blocks.
    private var stretchStart = -1
    private var stretchEnd = 0
    private var stretchVoice = 0
    // Speech in the phrase being spoken: where it starts (-1: none yet) and ends.
    private var first = -1
    private var last = 0
    /** Where the last quiet block after the phrase's speech ended (-1: none): a place to cut between words. */
    private var quietAt = -1
    private var guessedAt = 0

    private fun samples(ms: Int) = (rate.toLong() * ms / 1000).toInt()
    private val lead get() = samples(SPEECH_LEAD_MS)
    private val tail get() = samples(SPEECH_TAIL_MS)

    /** One block of [n] samples at [at], [voiced] or not. [guessing]: a guess is already waiting or running, so no
     * other is asked for. */
    fun block(at: Int, n: Int, voiced: Boolean, guessing: Boolean = false): Step {
        val count = at + n
        if (voiced) {
            if (stretchStart < 0 || at - stretchEnd > samples(SPEECH_GAP_MS)) { stretchStart = at; stretchVoice = 0 }
            stretchVoice += n; stretchEnd = count
            if (stretchVoice >= samples(SPEECH_MIN_MS)) {
                if (first < 0) first = maxOf(stretchStart, from)
                last = count
            }
        } else if (first >= 0) quietAt = count
        if (first < 0) return Step.None
        val start = maxOf(from, first - lead)
        if (count - last >= samples(LIVE_PAUSE_MS)) return cut(start, minOf(count, last + tail))
        if (count - start >= samples(LIVE_MAX_MS)) {
            return cut(start, if (quietAt - start >= samples(LIVE_MIN_CUT_MS)) quietAt else count)
        }
        if (!guessing && last > guessedAt && count - last <= samples(SPEECH_GAP_MS) &&
            count - start >= samples(LIVE_MIN_GUESS_MS) && count - guessedAt >= samples(LIVE_GUESS_EVERY_MS)) {
            guessedAt = count
            return Step.Guess(start until count)
        }
        return Step.None
    }

    /** Ends the phrase at [end]. Speech that goes on past it (a long phrase cut while the person speaks) starts the next. */
    private fun cut(start: Int, end: Int): Step {
        from = end
        phrases++
        guessedAt = end
        quietAt = -1
        if (stretchEnd > end && stretchVoice >= samples(SPEECH_MIN_MS)) { first = end; last = stretchEnd } else first = -1
        return Step.Phrase(start until end)
    }

    /** Recording stopped at [count]: the last phrase, or null when nothing after the last cut was speech. */
    fun rest(count: Int): IntRange? {
        if (first < 0) return null
        val start = maxOf(from, first - lead)
        val end = minOf(count, last + tail)
        return if (end > start) start until end else null
    }
}

/** [range] of [pcm], at least 1.1 s long (zeros after it), as a whole dictation is given to Whisper. */
internal fun livePhrase(pcm: ShortArray, range: IntRange, rate: Int = 16_000): ShortArray {
    val length = range.last + 1 - range.first
    val audio = ShortArray(maxOf(length, rate + rate / 10))
    pcm.copyInto(audio, 0, range.first, range.last + 1)
    return audio
}

/** The English shown and inserted: each phrase's text, trimmed and joined by spaces. */
internal fun liveText(phrases: List<String>, guess: String? = null): String =
    (phrases + listOfNotNull(guess)).map(String::trim).filter(String::isNotEmpty).joinToString(" ")
