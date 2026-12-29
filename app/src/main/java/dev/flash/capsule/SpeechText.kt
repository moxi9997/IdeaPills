package dev.flash.capsule

/** Conservative display normalization for automatic transcripts only. */
internal object SpeechText {
    private val time = Regex(
        "(早上|上午|中午|下午|傍晚|晚上|凌晨)([零一二三四五六七八九十两]{1,3}|[0-9]{1,2})点" +
            "(半(?!径|价|球)|[一三]刻(?!钟)|([零一二三四五六七八九十]{1,3}|[0-9]{1,2})分(?!贝|米|钱|钟|之))"
    )
    private val whitespace = Regex("[ \t]+")
    private val betweenHan = Regex("(?<=[一-龥]) (?=[一-龥])")
    private val numberedItem = Regex("(?<=[一-龥0-9A-Za-z])(?=第[二三四五六七八九十]件事)")
    private fun number(value: String): Int? {
        value.toIntOrNull()?.let { return it }
        fun digit(c: Char) = if (c == '两') 2 else "零一二三四五六七八九".indexOf(c).takeIf { it >= 0 }
        if (value.length == 1) return if (value == "十") 10 else digit(value.first())
        val i = value.indexOf('十')
        if (i < 0) return if (value.length == 2 && value[0] == '零') digit(value[1]) else null
        if (i > 1 || value.length > i + 2) return null
        val tens = if (i == 0) 1 else digit(value[0]) ?: return null
        if (tens == 0) return null
        val units = if (i == value.lastIndex) 0 else digit(value.last()) ?: return null
        return tens * 10 + units
    }

    fun format(raw: String): String {
        val text = raw.trim().replace(whitespace, " ").replace(betweenHan, "")
        val normalized = time.replace(text) { match ->
            val h = number(match.groupValues[2])
            val m = number(match.groupValues[4])
            val prefix = match.groupValues[1]
            when {
                h == null || h !in 0..23 -> match.value
                match.groupValues[3] == "半" -> "$prefix${h}点半"
                match.groupValues[3] == "一刻" -> "$prefix${h}点15分"
                match.groupValues[3] == "三刻" -> "$prefix${h}点45分"
                m != null && m in 0..59 -> "$prefix${h}点${m.toString().padStart(2, '0')}分"
                else -> match.value
            }
        }
        // Only split explicit dictated lists. Avoid rewriting ordinary numbers and identifiers.
        val result = if (normalized.startsWith("第一件事") && normalized.contains("第二件事"))
            normalized.replace(numberedItem, "。") else normalized
        return when {
            result.length < 5 || result.last() !in '一'..'龥' -> result
            result.endsWith("吗") || result.endsWith("么呢") ||
                result.endsWith("好不好") || result.endsWith("行不行") ||
                result.endsWith("可不可以") -> result + "？"
            result.length >= 18 && result.none { it in "！？.!?/" } -> result + "。"
            else -> result
        }
    }
}
