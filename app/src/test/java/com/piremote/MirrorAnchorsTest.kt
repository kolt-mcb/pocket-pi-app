package com.piremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorAnchorsTest {

    private fun assistant(text: String) =
        ChatMessage(type = MessageToolType.Assistant, content = text)

    private fun user(text: String) =
        ChatMessage(type = MessageToolType.User, content = text)

    @Test
    fun `anchors on last content line before a rule`() {
        val frame = listOf(
            "user> fix the auth bug",
            "",
            "\u001B[32mπ\u001B[0m Fixed the auth bug — the root cause was a stale token cache",
            "second paragraph line of the same reply",
            "",
            "──────────────────────────────────",
            "",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(user("fix the auth bug"), assistant(
            "Fixed the auth bug — the root cause was a stale token cache\n\nsecond paragraph line of the same reply")))
        // Block end = last non-blank line before the rule (index 3).
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `matches through ANSI-styled grid lines`() {
        val frame = listOf(
            "\u001B[1muser\u001B[0m> hello there friend",
            "",
            "\u001B[38;2;100;100;100mπ\u001B[0m \u001B[39mDone. All twelve tests pass now, green across\u001B[0m",
            "\u001B[39mthe board with no regressions.\u001B[0m",
            "",
            "┌──────────┐",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "Done. All twelve tests pass now, green across the board with no regressions.")))
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `two replies get two anchors capped by the next turn`() {
        val frame = listOf(
            "you> first question here",
            "",
            "π The first answer is forty two, confirmed twice over.",
            "",
            "you> and the second one?",
            "",
            "π The second answer is ninety nine, no doubt about it.",
            "",
            "┌─────────────────┐",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(
            user("first question here"),
            assistant("The first answer is forty two, confirmed twice over."),
            user("and the second one?"),
            assistant("The second answer is ninety nine, no doubt about it."),
        ))
        assertEquals(setOf(2, 6), anchors.keys)
    }

    @Test
    fun `skips messages that are too short to match`() {
        val frame = listOf("ok", "", "π yes", "")
        val anchors = MirrorAnchors.compute(frame, listOf(assistant("yes")))
        assertTrue(anchors.isEmpty())
    }

    @Test
    fun `skips messages not found in the frame`() {
        val frame = listOf("something completely unrelated here", "", "─────")
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "A reply about something that scrolled out of the buffer long ago.")))
        assertTrue(anchors.isEmpty())
    }

    @Test
    fun `markdown glyphs in the first line still match`() {
        val frame = listOf(
            "q> run the thing",
            "",
            "## Summary of the changes made",
            "- one: did the first part of the work",
            "- two: did the second part of the work",
            "",
            "──────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "**Summary** of the changes made\n- one: did the first part of the work\n- two: did the second part of the work")))
        assertEquals(setOf(4), anchors.keys)
    }

    @Test
    fun `fragmentOf strips markdown and enforces minimum length`() {
        assertNull(MirrorAnchors.fragmentOf(assistant("hi")))
        assertNull(MirrorAnchors.fragmentOf(assistant("")))
        assertEquals("Summary of the change", MirrorAnchors.fragmentOf(assistant("**Summary** of the change")))
    }
}