package com.piremote

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * On-device voice for reading the conversation aloud (the per-message 🔊 in
 * the transcript view). Deliberately host-free: bubble text already lives in
 * memory, so playback is pure Android TextToSpeech — works offline, works on
 * history restored from Room, zero wire traffic, and the desktop terminal
 * never knows speech exists.
 *
 * One engine instance per app; [speak] flushes whatever was playing, so
 * tapping a second message while the first is still talking just switches.
 */
class TtsPlayer(ctx: Context) {
    private val appCtx = ctx.applicationContext

    /** id of the message currently being spoken; null when idle. */
    private val _speakingId = MutableStateFlow<String?>(null)
    val speakingId: StateFlow<String?> = _speakingId

    /** 0f..1f progress through the current utterance (best-effort). */
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress

    private var tts: TextToSpeech? = null
    private var ready = false
    private var totalChars = 0

    init {
        val engine = TextToSpeech(appCtx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                ready = true
            }
        }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = clearIf(utteranceId)
            override fun onError(utteranceId: String?) = clearIf(utteranceId)
            @Deprecated("Engine callback; required override for progress.")
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                // Only Google TTS calls this; others simply never report and
                // the bar stays indeterminate-ish at 0 until onDone.
                if (utteranceId == _speakingId.value && totalChars > 0) {
                    _progress.value = (end.toFloat() / totalChars).coerceIn(0f, 1f)
                }
            }
        })
    }

    /** Speak [rawText] (markdown ok — it's stripped first). Replaces any current speech. */
    fun speak(id: String, rawText: String) {
        val engine = tts ?: return
        if (!ready) return // engine still initialising — drop rather than queue stale text
        val text = stripForSpeech(rawText)
        if (text.isBlank()) return
        totalChars = text.length
        _progress.value = 0f
        _speakingId.value = id
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    /** Stop playback and reset to idle. */
    fun stop() {
        try { tts?.stop() } catch (_: Exception) {}
        _speakingId.value = null
        _progress.value = 0f
    }

    /** Release the engine — call when the UI that owns speech goes away for good. */
    fun release() {
        stop()
        try { tts?.shutdown() } catch (_: Exception) {}
        ready = false
    }

    private fun clearIf(utteranceId: String?) {
        if (utteranceId == _speakingId.value) {
            _speakingId.value = null
            _progress.value = 0f
        }
    }

    companion object {
        /**
         * Reduce markdown to something a TTS engine reads sanely: fenced code
         * blocks become a single spoken cue (reading raw source aloud is noise),
         * inline code keeps its text, links keep their label, emphasis markers
         * and heading/bullet glyphs are stripped, tables and rules are dropped.
         */
        internal fun stripForSpeech(raw: String): String {
            var t = raw
            // ANSI escape sequences (CSI + OSC) are visual noise for a voice.
            t = t.replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), " ")
            t = t.replace(Regex("\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)"), " ")
            // Fenced code blocks (terminated) → one cue.
            t = Regex("```.*?```", RegexOption.DOT_MATCHES_ALL).replace(t, " (code block) ")
            // Unterminated fence (streaming mid-block): drop the rest.
            t = t.replace(Regex("```[\\s\\S]*$"), " ")
            // Inline code → its text.
            t = t.replace(Regex("`([^`]*)`"), "$1")
            // Images → alt text. Links → label (url is rarely worth hearing).
            t = t.replace(Regex("!\\[([^]]*)]\\([^)]*\\)"), "$1")
            t = t.replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
            // Headings, bullets, blockquotes.
            t = t.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
            t = t.replace(Regex("(?m)^\\s{0,3}[+*-]\\s+"), "")
            t = t.replace(Regex("(?m)^\\s{0,3}>\\s?"), "")
            // Table rows and horizontal rules are visual structure — skip them.
            t = t.replace(Regex("(?m)^\\s*\\|.*\\|\\s*$"), " ")
            t = t.replace(Regex("(?m)^\\s*([-*_])(\\s*\\1){2,}\\s*$"), " ")
            // Emphasis / strikethrough markers.
            t = t.replace(Regex("(?<![\\w])\\*{1,3}|\\*{1,3}(?![\\w])|_{1,3}|~~"), "")
            // Everything else collapses.
            return t.replace(Regex("\\s+"), " ").trim()
        }
    }
}