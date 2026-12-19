package com.piremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** stripForSpeech must produce clean, speakable text from markdown. */
class TtsStripTest {

    @Test
    fun `fenced code block becomes a single cue`() {
        val out = TtsPlayer.stripForSpeech(
            "Here is the fix:\n```kotlin\nval x = foo()\nif (x > 3) bar()\n```\nDone."
        )
        assertFalse("code content must not be spoken", out.contains("foo"))
        assertFalse(out.contains("```"))
        assertEquals("Here is the fix: (code block) Done.", out)
    }

    @Test
    fun `unterminated fence drops the rest`() {
        assertEquals("Streaming now", TtsPlayer.stripForSpeech("Streaming now\n```kt\nleak("))
    }

    @Test
    fun `inline code keeps its text, loses backticks`() {
        assertEquals("Edit TtsPlayer.kt now.", TtsPlayer.stripForSpeech("Edit `TtsPlayer.kt` now."))
    }

    @Test
    fun `links and images keep labels only`() {
        assertEquals("See the docs for more", TtsPlayer.stripForSpeech("See [the docs](https://ex.com/a b) for more"))
        assertEquals("a screenshot", TtsPlayer.stripForSpeech("![a screenshot](img.png)"))
    }

    @Test
    fun `headings bullets and emphasis markers are stripped`() {
        val out = TtsPlayer.stripForSpeech("# Title\n## Sub\n- one\n* two\n**bold** and _under_")
        assertEquals("Title Sub one two bold and under", out)
    }

    @Test
    fun `tables and rules are dropped`() {
        val out = TtsPlayer.stripForSpeech("before\n| a | b |\n|---|---|\n| 1 | 2 |\n---\nafter")
        assertEquals("before after", out)
    }

    @Test
    fun `whitespace collapses`() {
        assertEquals("a b c", TtsPlayer.stripForSpeech("  a\n\n\t b   c  "))
    }
}