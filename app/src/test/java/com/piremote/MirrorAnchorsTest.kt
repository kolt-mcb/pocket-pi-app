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

    @Test
    fun `checklist widget lines cap the block scan`() {
        val frame = listOf(
            "q> ship it",
            "",
            "π Shipped. The fix is in and the build is green.",
            "Tests all pass on the device too.",
            "",
            "▓▓▓▓░░░░░░░░░░ 4/4  Inline read-aloud",
            "✓ #1 Study mirror rendering + frame structure",
            "✓ #2 Implement assistant-block detection + inline overlay",
            "✓ #3 Build + test in emulator",
            "✓ #4 Update APK link + commit",
            "",
            "──────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "Shipped. The fix is in and the build is green.\nTests all pass on the device too.")))
        // Anchor on the reply's last line (3), NOT on the checklist.
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `checklist tool result lines cap the block scan`() {
        val frame = listOf(
            "q> mark it done",
            "",
            "π Marked. Everything on the list is finished now.",
            "checklist_update #2 done",
            "✓ Task #2 → done.",
            "",
            "──────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "Marked. Everything on the list is finished now.")))
        // Stops before the "✓ Task #2 → done." result line; anchors on the
        // tool-call label line directly below the reply.
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `mid-line checkmarks do not cap the scan`() {
        val frame = listOf(
            "q> verify",
            "",
            "π Verified each step along the way ✓ and the logs look clean ✓",
            "all good.",
            "",
            "──────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "Verified each step along the way ✓ and the logs look clean ✓\nall good.")))
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `mid-line box corners do not cap the scan`() {
        val frame = listOf(
            "q> how do the boxes work",
            "",
            "π The borders are ┌└ corners drawn at the margin, and prose",
            "mentioning them mid-line never ends a block early.",
            "",
            "──────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "The borders are ┌└ corners drawn at the margin, and prose\nmentioning them mid-line never ends a block early.")))
        assertEquals(setOf(3), anchors.keys)
    }

    @Test
    fun `command echo line ends an interleaved preamble block`() {
        // A one-line preamble followed by tool output: the "  $ cmd" echo is
        // the boundary, so the icon lands on the preamble line itself.
        val frame = listOf(
            "Reading the current plumbing first:",
            "  \$ BT=~/Android/Sdk/build-tools/35.0.0; ADB=adb",
            "package path: app/build/outputs",
            "signed ok",
            "",
            "──────────────────────────────────",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant("Reading the current plumbing first:")))
        assertEquals(setOf(0), anchors.keys)
    }

    @Test
    fun `no anchor when the scan hits the cap without a boundary`() {
        // Hundreds of unbounded lines after the match (tool output with no
        // command echoes, rules, widgets, or loaders): the block end is
        // unknowable — draw nothing rather than misplace the icon.
        val frame = mutableListOf("Preamble text that matches the message fragment")
        repeat(450) { frame.add("tool output line $it with no structural markers") }
        val anchors = MirrorAnchors.compute(frame, listOf(assistant("Preamble text that matches the message fragment")))
        assertTrue(anchors.isEmpty())
    }

    @Test
    fun `tail-of-buffer reply anchors without a boundary below`() {
        // The freshest reply sits at the buffer tail (spinner/widgets not yet
        // rendered): a short tail needs no boundary to be confident.
        val frame = listOf(
            "──────────────────────────────────",
            "Done. All twelve tests pass now, green across the board.",
        )
        val anchors = MirrorAnchors.compute(frame, listOf(assistant(
            "Done. All twelve tests pass now, green across the board.")))
        assertEquals(setOf(1), anchors.keys)
    }
}