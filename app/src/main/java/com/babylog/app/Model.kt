package com.babylog.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

data class Ev(
    val id: String,
    val type: String,
    val t: Long,
    val end: Long? = null,
    val ml: Double? = null,
    val sub: String? = null,
    val l: Double? = null,
    val r: Double? = null,
    val kind: String? = null,
    val color: String? = null,
    val name: String? = null,
    val amt: String? = null,
    val first: Boolean = false,
    val react: String? = null,
    val v: Double? = null,
    val where: String? = null,
    val dose: String? = null,
    val note: String? = null,
    val by: String? = null,
    val createdAt: Long = 0,
) {
    val day: LocalDate get() = dayOf(t)

    fun toMap(): Map<String, Any?> = mapOf(
        "type" to type, "t" to t, "end" to end, "ml" to ml, "sub" to sub, "L" to l, "R" to r,
        "kind" to kind, "color" to color, "name" to name, "amt" to amt, "first" to first,
        "react" to react, "val" to v, "where" to where, "dose" to dose, "note" to note,
        "by" to by, "createdAt" to createdAt,
    )

    companion object {
        fun from(id: String, m: Map<String, Any?>): Ev? {
            val type = m["type"] as? String ?: return null
            val t = (m["t"] as? Number)?.toLong() ?: return null
            fun d(k: String) = (m[k] as? Number)?.toDouble()
            fun s(k: String) = (m[k] as? String)?.takeIf { it.isNotBlank() }
            return Ev(
                id, type, t, (m["end"] as? Number)?.toLong(), d("ml"), s("sub"), d("L"), d("R"),
                s("kind"), s("color"), s("name"), s("amt"), m["first"] == true, s("react"), d("val"),
                s("where"), s("dose"), s("note"), s("by"), (m["createdAt"] as? Number)?.toLong() ?: 0,
            )
        }
    }
}

val TYPE_NAMES = linkedMapOf(
    "breast" to "母乳親餵", "bottle" to "瓶餵", "diaper" to "尿布", "sleep" to "睡眠",
    "pump" to "擠奶", "solid" to "副食品", "temp" to "體溫", "med" to "藥物/補充",
    "bath" to "洗澡", "growth" to "成長", "moment" to "里程碑", "note" to "備註",
)
val TYPE_COLORS = mapOf(
    "breast" to 0xFFE2607F, "bottle" to 0xFF1F9A6E, "diaper" to 0xFFD4921F, "sleep" to 0xFF5468D4,
    "pump" to 0xFF8A63D2, "solid" to 0xFFE07A32, "temp" to 0xFFD9473F, "med" to 0xFF2D8FD0,
    "bath" to 0xFF1AA8B5, "growth" to 0xFF1F8A64, "moment" to 0xFFC9902B, "note" to 0xFF7C8580,
)

val zone: ZoneId get() = ZoneId.systemDefault()
fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
fun dayStart(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
fun now() = System.currentTimeMillis()

fun hm(ms: Long): String {
    val z = Instant.ofEpochMilli(ms).atZone(zone)
    return "%02d:%02d".format(z.hour, z.minute)
}
fun dur(ms: Long): String {
    val m = (maxOf(0L, ms) / 60000.0).roundToLong()
    val h = m / 60
    if (I18n.en) return if (h > 0) "${h}h" + (if (m % 60 > 0) " ${m % 60}m" else "") else "$m min"
    return if (h > 0) "${h}小時" + (if (m % 60 > 0) "${m % 60}分" else "") else "${m}分"
}
fun ago(ms: Long): String { val d = now() - ms; return if (d < 60000) t("剛剛", "just now") else dur(d) + t("前", " ago") }
fun clock(ms: Long): String {
    val s = maxOf(0L, ms) / 1000
    val h = s / 3600
    return (if (h > 0) "$h:" else "") + "%02d:%02d".format((s / 60) % 60, s % 60)
}
fun num(d: Double?): String = when {
    d == null -> ""
    d == Math.floor(d) -> d.toLong().toString()
    else -> "%.1f".format(d)
}
fun r1(d: Double) = Math.round(d * 10) / 10.0

fun isPee(e: Ev) = e.kind == "小便" || e.kind == "都有"
fun isPoo(e: Ev) = e.kind == "大便" || e.kind == "都有"
fun isFeed(e: Ev) = e.type == "breast" || e.type == "bottle"

fun desc(e: Ev): String = when (e.type) {
    "breast" -> listOfNotNull(e.l?.let { "左 ${num(it)} 分" }, e.r?.let { "右 ${num(it)} 分" }).joinToString(" · ")
    "bottle" -> "${e.sub ?: ""} ${num(e.ml)} ml".trim()
    "pump" -> "共 ${num((e.l ?: 0.0) + (e.r ?: 0.0))} ml" + if (e.l != null && e.r != null) "（左${num(e.l)} 右${num(e.r)}）" else ""
    "diaper" -> (e.kind ?: "") + (e.color?.let { " · ${it}色" } ?: "")
    "sleep" -> if (e.end != null) "${hm(e.t)}–${hm(e.end)} · ${dur(e.end - e.t)}" else "睡眠中"
    "solid" -> listOfNotNull(e.name, e.amt, if (e.first) "第一次" else null, e.react).joinToString(" · ")
    "temp" -> "${num(e.v)} °C" + (e.where?.let { " · $it" } ?: "") + if ((e.v ?: 0.0) >= 38) " · 發燒" else ""
    "med" -> listOfNotNull(e.name, e.dose).joinToString(" · ")
    else -> ""
}

class DayStats(evs: List<Ev>) {
    var bm = 0.0; var bc = 0; val bl = mutableListOf<Double>()
    var br = 0.0; var brc = 0
    var pee = 0; var poo = 0; var dc = 0
    var sl = 0L; var sc = 0
    var pump = 0.0; var fm = 0.0
    init {
        for (e in evs) when (e.type) {
            "bottle" -> { val m = e.ml ?: 0.0; bm += m; bc++; bl += m
                if (e.sub == "配方奶") fm += m else if (e.sub == "混合") fm += m / 2 }
            "breast" -> { br += (e.l ?: 0.0) + (e.r ?: 0.0); brc++ }
            "diaper" -> { dc++; if (isPee(e)) pee++; if (isPoo(e)) poo++ }
            "sleep" -> if (e.end != null) { sl += e.end - e.t; sc++ }
            "pump" -> pump += (e.l ?: 0.0) + (e.r ?: 0.0)
        }
        bl.reverse()
    }
}

/* Timers shared by both phones */
data class Breast(val start: Long, val side: String, val accL: Long, val accR: Long, val seg: Long?, val by: String?) {
    fun el(s: String, n: Long) = (if (s == "L") accL else accR) + if (seg != null && side == s) n - seg else 0L
    fun total(n: Long) = el("L", n) + el("R", n)
    fun toMap() = mapOf("start" to start, "side" to side, "accL" to accL, "accR" to accR, "seg" to seg, "by" to by)
}
data class Sleep(val start: Long, val by: String?) { fun toMap() = mapOf("start" to start, "by" to by) }
data class Timers(val breast: Breast? = null, val sleep: Sleep? = null) {
    companion object {
        fun from(m: Map<String, Any?>?): Timers {
            if (m == null) return Timers()
            fun l(x: Map<*, *>, k: String) = (x[k] as? Number)?.toLong()
            val b = (m["breast"] as? Map<*, *>)?.let {
                val st = l(it, "start") ?: return@let null
                Breast(st, it["side"] as? String ?: "L", l(it, "accL") ?: 0, l(it, "accR") ?: 0, l(it, "seg"), it["by"] as? String)
            }
            val s = (m["sleep"] as? Map<*, *>)?.let { x -> l(x, "start")?.let { Sleep(it, x["by"] as? String) } }
            return Timers(b, s)
        }
    }
}

class Baby(m: Map<String, Any?>?) {
    private val b = (m?.get("baby") as? Map<*, *>) ?: emptyMap<String, Any?>()
    val name = (b["name"] as? String) ?: "寶寶"
    val birth = (b["birth"] as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val sex = b["sex"] as? String
    val interval = (b["interval"] as? Number)?.toDouble() ?: 3.0
    @Suppress("UNCHECKED_CAST")
    val roles = (m?.get("roles") as? Map<String, String>) ?: emptyMap()
    fun ageText(): String {
        val bd = birth ?: return "到「更多」設定生日"
        val today = LocalDate.now()
        val p = java.time.Period.between(bd, today)
        val months = p.toTotalMonths()
        val days = java.time.temporal.ChronoUnit.DAYS.between(bd, today) + 1
        if (I18n.en) return (if (months > 0) "$months mo " else "") + "${p.days} d · Day $days"
        return (if (months > 0) "${months}個月" else "") + "${p.days}天 · 出生第 $days 天"
    }
}
