package com.cyberdeck.bridge

/** Приводит ответ Gemini к виду, удобному для OLED 128x64: без Markdown-мусора, но с формулами, таблицами и \\plot. */
object AnswerCleaner {
    private const val MAX_BYTES = 15500   // прошивка принимает до 16000 байт (раньше было 5800 — длинные решения обрезались)

    fun clean(src: String): String {
        var t = src.replace("\r", "").replace("\u00A0", " ")
        t = t.replace(Regex("```[A-Za-z0-9_+-]*\\n?"), "")
        t = t.replace("**", "").replace("__", "")
        val out = ArrayList<String>()
        for (raw in t.split('\n')) {
            var l = raw.trimEnd()
            l = l.replace(Regex("^\\s*#{1,6}\\s+"), "")
            l = l.replace(Regex("^(\\s*)[*•]\\s+"), "$1- ")
            l = l.replace("`", "")
            if (Regex("^\\s*([-*_]\\s*){3,}$").matches(l) && !l.contains('|') && !l.contains(':')) continue   // горизонтальная линия ---
            out.add(l)
        }
        t = out.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        return cutLines(t, MAX_BYTES)
    }

    /** Режет по границе строки и ставит явную пометку (а не молча «...»). */
    private fun cutLines(s: String, max: Int): String {
        if (s.toByteArray(Charsets.UTF_8).size <= max) return s
        val lines = s.split('\n')
        val sb = StringBuilder()
        var bytes = 0
        for (l in lines) {
            val b = l.toByteArray(Charsets.UTF_8).size + 1
            if (bytes + b > max - 40) break
            sb.append(l).append('\n'); bytes += b
        }
        return sb.toString().trimEnd() + "\n[... ANSWER CUT]"
    }
}
