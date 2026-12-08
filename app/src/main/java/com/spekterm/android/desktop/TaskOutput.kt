package com.spekterm.android.desktop

/**
 * A background shell's output as the phone holds it (`background-task-detail` D5): whole lines and the unfinished
 * last one, terminal escape sequences removed, carriage returns applied. Fed each delivery's text in order through
 * [feed] — not one delivery at a time on its own, because a test runner writes one progress update per `\r` and the
 * desktop's deliveries split them anywhere: an incomplete escape sequence and a trailing lone `\r` are [held] until
 * the next delivery, and a `\r` overwrites the held unfinished line, which usually began in an earlier one.
 *
 * Bounded by [MAX_CHARS] and [MAX_LINES]: past either the oldest lines go and [dropped] becomes true. Immutable, so
 * a reducer can hold it in a state flow.
 */
data class TaskOutput(
    val lines: List<String> = emptyList(),
    /** The last line, not ended yet; shown after [lines] when not empty. */
    val current: String = "",
    /** Raw text waiting for the next delivery: an incomplete escape sequence, or a lone `\r`. Never shown. */
    val held: String = "",
    /** The text held, counted as [MAX_CHARS] counts it. */
    val chars: Int = 0,
    /** Older lines were dropped past the bound. */
    val dropped: Boolean = false,
) {
    /** What the screen shows, oldest first. */
    val shown: List<String> get() = if (current.isEmpty()) lines else lines + current

    fun feed(text: String): TaskOutput {
        if (text.isEmpty()) return this
        val src = held + text
        val out = ArrayList<String>(lines.size + 16).apply { addAll(lines) }
        val cur = StringBuilder(current)
        var count = chars - current.length
        var newHeld = ""
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c == ESC -> {
                    val end = escapeEnd(src, i)
                    if (end < 0) {
                        // Waits for its end; one that never ends is given up past a bound, not held forever.
                        if (src.length - i <= MAX_HELD) newHeld = src.substring(i)
                        break
                    }
                    i = end
                    continue
                }
                c == '\r' -> {
                    var j = i + 1
                    while (j < src.length && src[j] == '\r') j++
                    when {
                        j == src.length -> {
                            newHeld = "\r"
                            i = j
                        }
                        src[j] == '\n' -> {
                            out += cur.toString()
                            count += cur.length + 1
                            cur.setLength(0)
                            i = j + 1
                        }
                        else -> {
                            // Overwrite from the line's start: a progress bar shows its last state.
                            cur.setLength(0)
                            i = j
                        }
                    }
                    continue
                }
                c == '\n' -> {
                    out += cur.toString()
                    count += cur.length + 1
                    cur.setLength(0)
                }
                c == '\t' -> cur.append(c)
                c < ' ' || c == '\u007f' -> Unit
                else -> cur.append(c)
            }
            i++
        }
        // The bound: drop whole lines from the start.
        var from = 0
        var lineCount = out.size + if (cur.isEmpty()) 0 else 1
        while (from < out.size && (count + cur.length > MAX_CHARS || lineCount > MAX_LINES)) {
            count -= out[from].length + 1
            from++
            lineCount--
        }
        val kept = if (from == 0) out else ArrayList(out.subList(from, out.size))
        return TaskOutput(kept, cur.toString(), newHeld, count + cur.length, dropped || from > 0)
    }

    companion object {
        /** About 256 KiB of text, counted in UTF-16 units with one for each line end. */
        const val MAX_CHARS = 256 * 1024
        const val MAX_LINES = 5_000
        /** An escape sequence held longer than this is dropped rather than waited for. */
        const val MAX_HELD = 4_096

        private const val ESC = '\u001b'
        private const val BEL = '\u0007'

        /**
         * The index just past the escape sequence starting at [start], or -1 when [src] ends before it does: CSI
         * (`ESC [` … a final byte from `@` to `~`), the string kinds (OSC `ESC ]`, DCS `ESC P`, SOS, PM, APC — up to
         * BEL or `ESC \`), and every other `ESC` and one character.
         */
        internal fun escapeEnd(src: String, start: Int): Int {
            if (start + 1 >= src.length) return -1
            return when (src[start + 1]) {
                '[' -> {
                    var k = start + 2
                    while (k < src.length) {
                        if (src[k] in '@'..'~') return k + 1
                        k++
                    }
                    -1
                }
                ']', 'P', 'X', '^', '_' -> {
                    var k = start + 2
                    while (k < src.length) {
                        if (src[k] == BEL) return k + 1
                        if (src[k] == ESC) return if (k + 1 < src.length) (if (src[k + 1] == '\\') k + 2 else k) else -1
                        k++
                    }
                    -1
                }
                else -> start + 2
            }
        }
    }
}
