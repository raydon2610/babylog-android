package com.babylog.app

/** Turns a spoken or typed sentence into a record. */
sealed class Parsed {
    data class Record(val ev: Ev) : Parsed()
    data class SleepStart(val t: Long) : Parsed()
    object Wake : Parsed()
}

private val CN = mapOf('零' to 0, '一' to 1, '二' to 2, '兩' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)

fun cnNum(s: String): String = Regex("[零一二兩两三四五六七八九十百]+").replace(s) { m ->
    var t = 0; var c = 0
    for (ch in m.value) when {
        ch in CN -> c = CN[ch]!!
        ch == '十' -> { t += (if (c == 0) 1 else c) * 10; c = 0 }
        ch == '百' -> { t += (if (c == 0) 1 else c) * 100; c = 0 }
    }
    (t + c).toString()
}

fun parseInput(raw: String, newId: () -> String): Parsed? {
    if (raw.isBlank()) return null
    var s = cnNum(raw.replace(Regex("\\s+"), "").replace(Regex("[，。,!！?？]"), ""))
    var t = now()
    Regex("(\\d+)(分鐘|分钟|分|minutes|minute|mins|min)(前|ago)", RegexOption.IGNORE_CASE).find(s)?.let { t -= it.groupValues[1].toLong() * 60_000; s = s.replace(it.value, "") }
    Regex("(\\d+(?:\\.\\d+)?)[個个]?(小時|小时|鐘頭|钟头|hours|hour|hrs|hr|h)(前|ago)", RegexOption.IGNORE_CASE).find(s)?.let { t -= (it.groupValues[1].toDouble() * 3_600_000).toLong(); s = s.replace(it.value, "") }
    val n = Regex("\\d+(?:\\.\\d+)?").find(s)?.value?.toDouble()
    fun has(r: String) = Regex(r, RegexOption.IGNORE_CASE).containsMatchIn(s)
    fun rec(e: Ev) = Parsed.Record(e)
    return when {
        has("醒|awake|woke") -> Parsed.Wake
        has("睡著|睡着|睡了|入睡|開始睡|开始睡|asleep|sleeping|nap") -> Parsed.SleepStart(t)
        has("體溫|体温|發燒|发烧|度|temp|fever") && n != null -> rec(Ev(newId(), "temp", t, v = n))
        has("擠|挤|吸奶|pump") && n != null -> rec(Ev(newId(), "pump", t, l = n))
        has("尿布|尿|便|屎|拉|diaper|pee|poo|wet|dirty") -> {
            val p = has("大便|便便|屎|拉|poo|dirty"); val u = has("小便|尿尿|尿(?!布)|pee|wet")
            rec(Ev(newId(), "diaper", t, kind = if (p && u) "都有" else if (p) "大便" else "小便"))
        }
        has("洗澡|bath") -> rec(Ev(newId(), "bath", t))
        has("維|维|D3|藥|药|益生菌|鐵劑|铁剂|vitamin|medicine|probiotic|iron") -> {
            val nm = Regex("維生素D3?|维生素D3?|D3|益生菌|鐵劑|铁剂|退燒藥|退烧药", RegexOption.IGNORE_CASE).find(s)?.value ?: "藥物"
            rec(Ev(newId(), "med", t, name = nm))
        }
        else -> {
            val lm = Regex("(?:左(?:邊|边|側|侧)?|left)(\\d+)", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.toDouble()
            val rm = Regex("(?:右(?:邊|边|側|侧)?|right)(\\d+)", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.toDouble()
            when {
                lm != null || rm != null || ((has("親餵|亲喂|親喂|母乳|奶") && has("分") || has("breastfe|nurs")) && !has("ml|毫升|cc")) ->
                    rec(Ev(newId(), "breast", t, l = lm ?: if (rm == null) n else null, r = rm))
                n != null && has("奶|喝|餵|喂|ml|毫升|cc|瓶|bottle|formula|milk|drank") ->
                    rec(Ev(newId(), "bottle", t, ml = n, sub = if (has("母乳|母奶|人奶|breastmilk")) "母乳" else "配方奶"))
                n != null && n in 20.0..400.0 && s.replace(Regex("[\\d.]"), "").isEmpty() ->
                    rec(Ev(newId(), "bottle", t, ml = n, sub = "配方奶"))
                else -> rec(Ev(newId(), "note", t, note = raw.trim()))
            }
        }
    }
}
