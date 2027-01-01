package com.armageddon.yonetici.data

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

/** Only general playback choices are persisted, never paths, subtitle contents or secure session state. */
data class PlayerOptions(
    val seekSeconds: Int = 10,
    val seekGestures: Boolean = true,
    val brightnessGestures: Boolean = true,
    val volumeGestures: Boolean = true,
    val subtitleSize: Int = 100,
    val subtitleColor: Int = -1,
) {
    fun normalized() = copy(
        seekSeconds = if (seekSeconds in listOf(5, 10, 15, 30)) seekSeconds else 10,
        subtitleSize = if (subtitleSize in listOf(75, 100, 125, 150)) subtitleSize else 100,
        subtitleColor = subtitleColor.coerceIn(-1, 2),
    )
    companion object {
        fun load(context: Context): PlayerOptions {
            val p = context.getSharedPreferences("player_options", Context.MODE_PRIVATE)
            return PlayerOptions(p.getInt("seek", 10), p.getBoolean("seek_gestures", true), p.getBoolean("brightness", true),
                p.getBoolean("volume", true), p.getInt("subtitle_size", 100), p.getInt("subtitle_color", -1)).normalized()
        }
        fun save(context: Context, value: PlayerOptions) {
            val o = value.normalized()
            context.getSharedPreferences("player_options", Context.MODE_PRIVATE).edit().putInt("seek", o.seekSeconds)
                .putBoolean("seek_gestures", o.seekGestures).putBoolean("brightness", o.brightnessGestures)
                .putBoolean("volume", o.volumeGestures).putInt("subtitle_size", o.subtitleSize).putInt("subtitle_color", o.subtitleColor).apply()
        }
    }
}

const val MAX_PLAYER_SUBTITLE_BYTES = 8_000_000
const val MAX_PLAYER_SUBTITLE_OFFSET_MS = 15_000L

/** Read only the chosen document, even when its provider supplies no size. */
fun readPlayerSubtitle(input: InputStream): ByteArray {
    val output = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        if (n == 0) { val one = input.read(); if (one < 0) break; require(output.size() < MAX_PLAYER_SUBTITLE_BYTES); output.write(one); continue }
        require(output.size() <= MAX_PLAYER_SUBTITLE_BYTES - n) { "subtitle too large" }
        output.write(buf, 0, n)
    }
    require(output.size() > 0) { "empty subtitle" }
    return output.toByteArray()
}

/** Bound parser work independently of a provider's advertised byte length. */
fun validatePlayerSubtitleText(text: String) {
    require(text.isNotBlank()) { "empty subtitle" }
    var lines = 1
    var width = 0
    var previous = '\u0000'
    for (ch in text) {
        if (ch == '\r' || ch == '\n') {
            if (ch != '\n' || previous != '\r') {
                lines++
                require(lines <= 120_000) { "too many subtitle lines" }
            }
            width = 0
        } else {
            width++
            require(width <= 128_000) { "subtitle line too long" }
        }
        previous = ch
    }
}

private val cueLine = Regex("""^(\s*)(\d{1,6}:\d{2}:\d{2}[.,]\d{3}|\d{2}:\d{2}[.,]\d{3})(\s+-->\s+)(\d{1,6}:\d{2}:\d{2}[.,]\d{3}|\d{2}:\d{2}[.,]\d{3})(.*)$""")
private fun cueMillis(s: String): Long {
    val fields = s.replace(',', '.').split(':')
    val hours = if (fields.size == 3) fields.first().toLong() else 0L
    val minutes = fields[fields.size - 2].toLong()
    val sec = fields.last().split('.')
    val seconds = sec[0].toLong()
    val millis = sec[1].toLong()
    require(minutes < 60 && seconds < 60)
    return hours * 3_600_000 + minutes * 60_000 + seconds * 1000 + millis
}
private fun cueTime(ms: Long, vtt: Boolean): String = String.format(Locale.ROOT, "%02d:%02d:%02d%s%03d",
    ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, if (vtt) "." else ",", ms % 1000)

/** Offset only timing lines in manually chosen SRT/VTT. The original file is never modified.
 *  A negative offset truncates cues crossing zero; wholly elapsed cues are removed. */
fun shiftPlayerSubtitle(text: String, extension: String, offsetMs: Long): String {
    val ext = extension.lowercase(Locale.ROOT)
    require(ext == "srt" || ext == "vtt")
    val offset = offsetMs.coerceIn(-MAX_PLAYER_SUBTITLE_OFFSET_MS, MAX_PLAYER_SUBTITLE_OFFSET_MS)
    validatePlayerSubtitleText(text)
    val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    if (ext == "vtt") require(normalized.startsWith("WEBVTT")) { "invalid WebVTT" }
    val blocks = Regex("\\n[ \\t]*\\n").splitToSequence(normalized)
    var found = false
    val result = blocks.mapNotNull { block ->
        val lines = block.lines()
        // SRT has an optional cue number, WebVTT may have a cue identifier.
        val i = when {
            lines.isNotEmpty() && cueLine.matches(lines[0]) -> 0
            lines.size > 1 && cueLine.matches(lines[1]) && !lines[0].startsWith("WEBVTT") &&
                !lines[0].startsWith("NOTE") && !lines[0].startsWith("STYLE") && !lines[0].startsWith("REGION") -> 1
            else -> -1
        }
        if (i < 0) {
            if (ext == "srt" && block.isNotBlank()) throw IllegalArgumentException("invalid subtitle cue")
            if (ext == "vtt" && block.contains("-->") && !block.startsWith("NOTE") && !block.startsWith("STYLE") && !block.startsWith("REGION")) throw IllegalArgumentException("invalid subtitle cue")
            return@mapNotNull block
        }
        found = true
        val m = cueLine.matchEntire(lines[i])!!
        val start = cueMillis(m.groupValues[2]); val end = cueMillis(m.groupValues[4])
        require(end > start) { "invalid subtitle cue" }
        val shiftedEnd = end + offset
        if (shiftedEnd <= 0) return@mapNotNull null
        val shiftedStart = (start + offset).coerceAtLeast(0)
        val timing = m.groupValues[1] + cueTime(shiftedStart, ext == "vtt") + m.groupValues[3] +
            cueTime(shiftedEnd, ext == "vtt") + m.groupValues[5]
        lines.toMutableList().apply { set(i, timing) }.joinToString("\n")
    }
    val shifted = result.joinToString("\n\n").trimEnd() + "\n"
    require(found) { "no subtitle cues" }
    return shifted
}

/** Track position is bounded to the current known media duration; no pending seeks for unknown media. */
fun playerSeekTarget(from: Long, delta: Long, duration: Long): Long? =
    if (duration <= 0) null else from.coerceIn(0, duration).let { p -> p + delta.coerceIn(-p, duration - p) }
