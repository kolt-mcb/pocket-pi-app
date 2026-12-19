package com.piremote

/**
 * Locates assistant reply blocks inside a composed mirror frame so the phone
 * can draw a small inline 🔊 at the end of each block — "in line" with the
 * terminal, phone-only, no protocol or desktop changes.
 *
 * Best-effort by design: the mirror is a reflowed terminal grid, so blocks are
 * found by matching message text fragments against ANSI-stripped lines and
 * walking to the next structural boundary (another message, a horizontal rule,
 * or a box corner). A reply that can't be located confidently simply gets no
 * button — never a wrong one.
 */

/** One inline read-aloud affordance: drawn at the END of grid line [lineIdx]. */
data class SpeakerAnchor(val msgId: String, val text: String)

object MirrorAnchors {

    private val ANSI_CSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val ANSI_OSC = Regex("\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)")
    private val WS = Regex("\\s+")
    private val RULE = Regex("─{4,}") // U+2500 runs: pi's separators
    // pi's in-place loader ("⠹ Working", "✳ Thinking…", …) sits directly below
    // the newest message while a turn is running — it must cap the block scan,
    // or the 🔊 lands on the spinner instead of the reply.
    private val LOADER = Regex("[\u2800-\u28FF]\uFE0F?\\s*\\S")
    // pi-checklist widget: "▓▓▓░░░ 4/4  Title" header + "✓ #1 …"/"○ #2 …"/"◐ #3 …"
    // item lines (no box borders), pinned above the editor — without these the
    // block scan runs through the widget and anchors the 🔊 on its last line.
    // The icon-prefix rule also catches checklist tool results ("✓ Task #5 …").
    private val WIDGET_HEADER = Regex("^[\u2593\u2591]+\\s*\\d+/\\d+")
    private val WIDGET_ITEM = Regex("^[\u25CB\u25D0\u2713\u25E6\u25CF]\\s")
    // Tool-call command echo ("  $ cmd ..."): pi renders each tool call's
    // command line; it marks where tool output begins after a text block.
    private val CMD_ECHO = Regex("^\\s*\\$\\s\\S")

    /** ANSI-stripped, whitespace-collapsed line text for matching. */
    fun normalize(s: String): String =
        WS.replace(s.replace(ANSI_CSI, " ").replace(ANSI_OSC, " "), " ").trim()

    /**
     * A distinctive fragment of a message's first line: markdown glyphs removed,
     * normalized, first 24 chars. Null when the message is too short to match
     * confidently (a short fragment would match anywhere).
     */
    internal fun fragmentOf(msg: ChatMessage): String? {
        val line = msg.content.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
        val t = line
            .replace(Regex("[*_`~]"), "")
            .replace(Regex("^\\s{0,3}#{1,6}\\s*"), "")
            .replace(Regex("^\\s{0,3}([-+*]|\\d+\\.)\\s+"), "")
            .let(::normalize)
        return t.take(24).ifBlank { null }?.takeIf { it.length >= 8 }
    }

    /**
     * Map of grid line index → [SpeakerAnchor] for assistant replies in
     * [messages] that can be confidently located in [frameLines]. The anchor
     * sits on the LAST content line of the reply block (the icon is drawn in
     * that line's right margin; no rows are added, so the mirror's tap→SGR
     * coordinate mapping stays intact).
     */
    fun compute(frameLines: List<String>, messages: List<ChatMessage>): Map<Int, SpeakerAnchor> {
        if (frameLines.isEmpty() || messages.isEmpty()) return emptyMap()
        val norm = frameLines.map { normalize(it) }

        // Locate every recent message (assistant AND user — user messages are
        // boundaries that cap an assistant block above the next turn).
        val starts = mutableListOf<Pair<Int, ChatMessage>>() // (lineIdx, msg)
        // Window covers the backfilled history as well as live replies; the
        // durable store caps at 60, so this bounds the per-scan match cost.
        for (m in messages.takeLast(40)) {
            val frag = fragmentOf(m) ?: continue
            val idx = norm.indexOfLast { it.contains(frag) }
            if (idx >= 0) starts.add(idx to m)
        }
        if (starts.isEmpty()) return emptyMap()

        val result = mutableMapOf<Int, SpeakerAnchor>()
        for ((start, msg) in starts) {
            if (msg.type != MessageToolType.Assistant) continue
            // Walk to the next structural boundary; the anchor goes on the last
            // non-blank line before it. Capped so a missed boundary can't drag
            // the button hundreds of lines away from the reply.
            val limit = minOf(norm.size, start + 400)
            var end = -1
            var hitBoundary = false
            var i = start + 1
            while (i < limit) {
                val l = norm[i]
                val isOtherStart = starts.any { it.second.id != msg.id && it.first == i }
                // Box corners only count at line start (column 0) — prose that
                // quotes ┌└ mid-line must not end a block early. Tool-call
                // command echoes ("  $ cmd") end a block too: interleaved
                // preamble text stops exactly where the tool output begins.
                if (isOtherStart || RULE.containsMatchIn(l) || LOADER.containsMatchIn(l) ||
                    WIDGET_HEADER.containsMatchIn(l) || WIDGET_ITEM.containsMatchIn(l) ||
                    CMD_ECHO.containsMatchIn(l) ||
                    l.startsWith('┌') || l.startsWith('└') || l.startsWith('┐') || l.startsWith('┘')) {
                    hitBoundary = true; break
                }
                if (l.isNotBlank()) end = i
                i++
            }
            // No boundary within the cap means we can't tell where the block
            // truly ends (e.g. a one-line preamble followed by hundreds of
            // unbounded tool-output lines) — draw nothing rather than put the
            // icon on unrelated content hundreds of lines below. The exception:
            // a reply at the very tail of the buffer needs no boundary below.
            val tailOfBuffer = norm.size - start <= 30
            if (!hitBoundary && !tailOfBuffer) continue
            // Single-line replies (or a boundary right below the match) anchor
            // on the matched line itself.
            val anchorLine = if (end > start) end else start
            result[anchorLine] = SpeakerAnchor(msg.id, msg.content)
        }
        return result
    }
}