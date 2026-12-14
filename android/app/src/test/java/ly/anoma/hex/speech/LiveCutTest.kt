package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork: live translation's phrases ([LiveCut]) and Hindi/Urdu translation's languages. */
class LiveCutTest {
    private val rate = 16_000
    private val block = rate / 25

    /** Feeds [cut] [ms] of voiced or quiet blocks from [at]; returns the new position and every step that wasn't None. */
    private fun feed(cut: LiveCut, at: Int, ms: Int, voiced: Boolean, guessing: Boolean = false): Pair<Int, List<LiveCut.Step>> {
        var count = at
        val steps = ArrayList<LiveCut.Step>()
        repeat(ms / 40) {
            val step = cut.block(count, block, voiced, guessing)
            if (step != LiveCut.Step.None) steps += step
            count += block
        }
        return count to steps
    }
    private fun ms(samples: Int) = samples * 1000 / rate

    @Test fun quietAloneIsNoPhrase() {
        val cut = LiveCut(rate)
        val (count, steps) = feed(cut, 0, 3_000, voiced = false)
        assertTrue(steps.isEmpty())
        assertNull(cut.rest(count))
    }

    @Test fun aPauseEndsAPhraseWithItsMargins() {
        val cut = LiveCut(rate)
        var (count, steps) = feed(cut, 0, 1_000, voiced = false)
        assertTrue(steps.isEmpty())
        feed(cut, count, 2_000, voiced = true, guessing = true).let { count = it.first; steps = it.second }
        assertTrue(steps.isEmpty())
        feed(cut, count, 1_000, voiced = false).let { count = it.first; steps = it.second }
        val phrase = steps.filterIsInstance<LiveCut.Step.Phrase>().single()
        // From 0.3 s before the speech (1.0 s) to 0.5 s after it (3.0 s).
        assertEquals(700, ms(phrase.range.first))
        assertEquals(3_500, ms(phrase.range.last + 1))
        assertEquals(1, cut.phrases)
        assertNull(cut.rest(count))
    }

    @Test fun twoPhrasesFollowEachOther() {
        val cut = LiveCut(rate)
        var count = feed(cut, 0, 1_500, voiced = true, guessing = true).first
        val first = feed(cut, count, 800, voiced = false, guessing = true).also { count = it.first }.second.single() as LiveCut.Step.Phrase
        count = feed(cut, count, 1_500, voiced = true, guessing = true).first
        val second = feed(cut, count, 800, voiced = false, guessing = true).also { count = it.first }.second.single() as LiveCut.Step.Phrase
        assertTrue(second.range.first > first.range.last)
        assertEquals(2, cut.phrases)
    }

    @Test fun shortGapsBetweenWordsDontEndAPhrase() {
        val cut = LiveCut(rate)
        var count = 0
        val steps = ArrayList<LiveCut.Step>()
        repeat(5) {
            feed(cut, count, 600, voiced = true, guessing = true).let { count = it.first; steps += it.second }
            feed(cut, count, 280, voiced = false, guessing = true).let { count = it.first; steps += it.second }
        }
        assertTrue(steps.isEmpty())
        val rest = cut.rest(count)!!
        assertEquals(0, rest.first)
    }

    @Test fun aLongPhraseIsCutAtItsLastQuietBlock() {
        val cut = LiveCut(rate)
        var count = 0
        val steps = ArrayList<LiveCut.Step>()
        // 4.8 s of speech, a 0.2 s breath, then speech on past the 10 s limit.
        feed(cut, count, 4_800, voiced = true, guessing = true).let { count = it.first; steps += it.second }
        feed(cut, count, 200, voiced = false, guessing = true).let { count = it.first; steps += it.second }
        feed(cut, count, 6_000, voiced = true, guessing = true).let { count = it.first; steps += it.second }
        val phrase = steps.single() as LiveCut.Step.Phrase
        assertEquals(0, phrase.range.first)
        assertEquals(5_000, ms(phrase.range.last + 1))
        // The speech after the breath starts the next phrase, from where the first was cut.
        assertEquals(5_000, ms(cut.rest(count)!!.first))
    }

    @Test fun aLongPhraseWithoutABreathIsCutWhereItIs() {
        val cut = LiveCut(rate)
        val (count, steps) = feed(cut, 0, 12_000, voiced = true, guessing = true)
        val phrase = steps.single() as LiveCut.Step.Phrase
        assertEquals(10_000, ms(phrase.range.last + 1))
        assertEquals(10_000, ms(cut.rest(count)!!.first))
    }

    @Test fun thePhraseBeingSpokenIsGuessedNowAndThen() {
        val cut = LiveCut(rate)
        val (_, steps) = feed(cut, 0, 4_000, voiced = true)
        val guesses = steps.filterIsInstance<LiveCut.Step.Guess>()
        assertTrue(guesses.size in 2..4)
        assertTrue(guesses.all { it.range.first == 0 })
        // A pause asks for no new guess: nothing new was said.
        val paused = LiveCut(rate)
        val (at, _) = feed(paused, 0, 1_400, voiced = true)
        assertTrue(feed(paused, at, 500, voiced = false).second.isEmpty())
        // While a guess waits or runs, none is asked for.
        val busy = LiveCut(rate)
        assertTrue(feed(busy, 0, 4_000, voiced = true, guessing = true).second.isEmpty())
    }

    @Test fun phrasesArePaddedToWhatWhisperIsGiven() {
        val pcm = ShortArray(rate * 2) { 7 }
        val audio = livePhrase(pcm, 100 until 600, rate)
        assertEquals(rate + rate / 10, audio.size)
        assertEquals(7.toShort(), audio[499])
        assertEquals(0.toShort(), audio[500])
        assertEquals(rate * 2 - 100, livePhrase(pcm, 100 until rate * 2, rate).size)
    }

    @Test fun liveTextJoinsPhrasesAndTheGuess() {
        assertEquals("Hello there. How are you", liveText(listOf(" Hello there. ", ""), "How are you"))
        assertEquals("", liveText(emptyList(), " "))
    }

    @Test fun hindiAndUrduAreTranslatable() {
        assertEquals(DictationLanguage.Hindi, DictationLanguage.matching("hi"))
        assertEquals(DictationLanguage.Urdu, DictationLanguage.matching("ur"))
        assertTrue(DictationLanguage.Hindi.translatable && DictationLanguage.Urdu.translatable && DictationLanguage.Spanish.translatable)
        assertFalse(DictationLanguage.English.translatable)
        assertEquals(null, DictationLanguage.Hindi.layout)
    }

    @Test fun translatedHindiListensForUrduAndEnglish() {
        assertEquals(listOf(DictationLanguage.Hindi, DictationLanguage.Urdu, DictationLanguage.English),
            DictationLanguage.hindustani(DictationLanguage.Hindi))
        assertEquals(listOf(DictationLanguage.Urdu, DictationLanguage.Hindi, DictationLanguage.English),
            DictationLanguage.hindustani(DictationLanguage.Urdu))
    }

    @Test fun urduHeardIsTranslatedAndEnglishHeardIsNot() {
        val options = SpeechOptions(Style.Polished, DictationLanguage.Hindi, clean = false, translate = true,
            candidates = DictationLanguage.hindustani(DictationLanguage.Hindi))
        assertTrue(options.writtenIn(DictationLanguage.Urdu).translate)
        assertTrue(options.writtenIn(DictationLanguage.Hindi).translate)
        assertFalse(options.writtenIn(DictationLanguage.English).translate)
        // A translated dictation is formatted as English.
        assertEquals("How are you?", SpokenText.format("how are you?", options))
    }
}
