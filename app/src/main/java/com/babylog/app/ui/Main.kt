@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.babylog.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babylog.app.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max

val Grn = Color(0xFF1F8A64)
val Acc = Color(0xFFFF6F61)
fun tc(type: String) = Color(TYPE_COLORS[type] ?: 0xFF7C8580)
fun typeIcon(t: String): ImageVector = when (t) {
    "breast" -> Icons.Filled.Favorite; "bottle" -> Icons.Filled.LocalDrink
    "diaper" -> Icons.Filled.BabyChangingStation; "sleep" -> Icons.Filled.Bedtime
    "pump" -> Icons.Filled.WaterDrop; "solid" -> Icons.Filled.Restaurant
    "temp" -> Icons.Filled.Thermostat; "med" -> Icons.Filled.Medication
    "bath" -> Icons.Filled.Bathtub; "growth" -> Icons.Filled.Straighten
    "moment" -> Icons.Filled.Star; else -> Icons.Filled.EditNote
}

val LocalDark = staticCompositionLocalOf { false }
object ThemeMode { val mode = kotlinx.coroutines.flow.MutableStateFlow(Prefs.theme)
    fun set(m: String) { Prefs.theme = m; mode.value = m } }

@Composable
fun BabyTheme(content: @Composable () -> Unit) {
    val mode by ThemeMode.mode.collectAsState()
    val dark = when (mode) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val ink = if (dark) Color(0xFFEEF0F6) else Color(0xFF1D2421)
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(
            colorScheme = if (dark) darkColorScheme(
                primary = Color(0xFF5FD3A5), onPrimary = Color(0xFF07130D), secondary = Color(0xFFFF8A7D),
                background = Color(0xFF10131F), onBackground = ink, surface = Color(0xFF1A2033), onSurface = ink,
                surfaceVariant = Color(0xFF232A42), onSurfaceVariant = Color(0xFFA9B1C4),
                surfaceContainerLow = Color(0xFF1A2033), surfaceContainer = Color(0xFF1A2033),
                surfaceContainerHigh = Color(0xFF232A42), secondaryContainer = Color(0xFF2B5A48), onSecondaryContainer = ink,
            ) else lightColorScheme(
                primary = Grn, secondary = Acc, background = Color(0xFFF6F4EF), onBackground = ink,
                surface = Color.White, onSurface = ink, surfaceVariant = Color(0xFFF1EEE7), onSurfaceVariant = Color(0xFF5F6B65),
                surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF1EEE7),
                secondaryContainer = Color(0xFFCDEEDD), onSecondaryContainer = ink,
            ),
        ) {
            Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { content() }
        }
    }
}
@Composable fun band() = if (LocalDark.current) Color(0xFF1B2440) else Color(0xFFCDEEDD)
@Composable fun mute() = MaterialTheme.colorScheme.onSurfaceVariant

sealed class Sheet {
    data class Rec(val type: String, val ev: Ev?, val isNew: Boolean = ev == null) : Sheet()
    data class GrowthS(val id: String?, val m: Map<String, Any?>?) : Sheet()
    data class MomentS(val id: String?, val m: Map<String, Any?>?) : Sheet()
    object Formula : Sheet()
    data class MedS(val med: Med?) : Sheet()
    object BabyS : Sheet()
    object Voice : Sheet()
}

fun share(c: Context, text: String) {
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

@Composable
fun Root() {
    val ctx = LocalContext.current
    val lang by I18n.state.collectAsState()
    var ready by remember { mutableStateOf(Prefs.ready && Fb.init(ctx) && Fb.uid.isNotBlank()) }
    LaunchedEffect(Unit) { Updater.check(ctx) }
    key(lang) { if (ready) MainScreen() else SetupScreen { ready = true } }
}

@Composable
fun MainScreen() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Repo.start(ctx) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Notifs.timers(ctx, Repo.timers.value) }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS) }

    val evs by Repo.events.collectAsState()
    val fam by Repo.family.collectAsState()
    val timers by Repo.timers.collectAsState()
    val synced by Repo.synced.collectAsState()
    val nowMs by produceState(now()) { while (true) { delay(1000); value = now() } }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val baby = Baby(fam)
    val open: (Sheet) -> Unit = { sheet = it }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                listOf(Icons.Filled.Home to "首頁", Icons.Filled.ViewList to "時間軸", Icons.Filled.BarChart to "統計",
                    Icons.Filled.ShowChart to "成長", Icons.Filled.MoreHoriz to "更多").forEachIndexed { i, (ic, l) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, null) }, label = { Text(l) })
                }
            }
        },
        floatingActionButton = {
            if (tab <= 1) FloatingActionButton(onClick = { open(Sheet.Voice) }, containerColor = Acc, contentColor = Color.White, shape = CircleShape) {
                Icon(Icons.Filled.Mic, "語音或文字快速記錄")
            }
        },
    ) { pad ->
        Column(Modifier.padding(bottom = pad.calculateBottomPadding()).fillMaxSize().verticalScroll(rememberScrollState())) {
            Header(baby, synced)
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 90.dp)) {
                when (tab) {
                    0 -> Home(evs, baby, timers, nowMs, open)
                    1 -> LogTab(evs, open)
                    2 -> StatsTab(evs)
                    3 -> GrowthTab(baby, open)
                    else -> MoreTab(baby, open)
                }
            }
        }
    }
    sheet?.let { s ->
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
                SheetContent(s, evs, baby, open) { sheet = null }
            }
        }
    }
}

@Composable
fun Header(baby: Baby, synced: Boolean) {
    Row(Modifier.fillMaxWidth().background(band()).statusBarsPadding().padding(16.dp, 14.dp, 16.dp, 20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BabyFace(Modifier.size(60.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(baby.name, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(baby.ageText(), fontSize = 13.sp, color = mute())
        }
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (synced) Grn else Color.Gray))
        Spacer(Modifier.width(6.dp))
        Text(if (synced) "已同步" else "連線中", fontSize = 12.sp, color = mute())
    }
}

@Composable
fun BabyFace(m: Modifier) {
    Canvas(m) {
        val u = size.minDimension / 100f
        fun o(x: Float, y: Float) = Offset(x * u, y * u)
        drawCircle(Color(0xFFFFF4E8), 50 * u, o(50f, 50f))
        drawCircle(Color(0xFFFFD2B5), 8 * u, o(19f, 55f)); drawCircle(Color(0xFFFFD2B5), 8 * u, o(81f, 55f))
        drawCircle(Color(0xFFFFE0C8), 33 * u, o(50f, 54f))
        val hair = androidx.compose.ui.graphics.Path().apply {
            moveTo(46 * u, 22 * u); cubicTo(42 * u, 10 * u, 58 * u, 6 * u, 60 * u, 15 * u); cubicTo(61 * u, 21 * u, 53 * u, 23 * u, 51 * u, 18 * u)
        }
        drawPath(hair, Color(0xFF8A5A3C), style = androidx.compose.ui.graphics.drawscope.Stroke(4.5f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawCircle(Color(0xFF3B2A22), 5f * u, o(38f, 53f)); drawCircle(Color(0xFF3B2A22), 5f * u, o(62f, 53f))
        drawCircle(Color.White, 1.8f * u, o(39.8f, 51.2f)); drawCircle(Color.White, 1.8f * u, o(63.8f, 51.2f))
        drawCircle(Color(0x8CFF8F86), 6.5f * u, o(28f, 64f)); drawCircle(Color(0x8CFF8F86), 6.5f * u, o(72f, 64f))
        val mouth = androidx.compose.ui.graphics.Path().apply { moveTo(44 * u, 66 * u); quadraticTo(50 * u, 73 * u, 56 * u, 66 * u); close() }
        drawPath(mouth, Color(0xFFE5685E))
    }
}

@Composable
fun Panel(m: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    Column(m.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(color).padding(16.dp), content = content)
}

@Composable
fun H2(t: String, icon: ImageVector? = null, color: Color = Color.Unspecified, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = if (color == Color.Unspecified) LocalContentColor.current else color); Spacer(Modifier.width(8.dp)) }
        Text(t, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun TypeBadge(type: String, size: Int = 36) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 3).dp)).background(tc(type)), contentAlignment = Alignment.Center) {
        Icon(typeIcon(type), null, tint = Color.White, modifier = Modifier.size((size * .58).dp))
    }
}

fun prevSame(list: List<Ev>, i: Int): Ev? {
    val e = list[i]
    for (j in i + 1 until list.size) if (list[j].type == e.type || (isFeed(e) && isFeed(list[j]))) return list[j]
    return null
}

@Composable
fun EvRow(e: Ev, prev: Ev?, open: (Sheet) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { open(Sheet.Rec(e.type, e)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(hm(e.t), fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
        TypeBadge(e.type)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(TYPE_NAMES[e.type] ?: "", fontWeight = FontWeight.Bold)
            Text(listOfNotNull(desc(e).ifBlank { null }, e.note).joinToString(" · "), fontSize = 13.sp, color = mute())
        }
        Column(horizontalAlignment = Alignment.End) {
            if (prev != null) Text("間隔 ${dur(e.t - prev.t)}", fontSize = 12.sp, color = mute())
            Text(Repo.who(e.by), fontSize = 12.sp, color = mute())
        }
    }
}

/* ---------------- Home ---------------- */
@Composable
fun Home(evs: List<Ev>, baby: Baby, timers: Timers, n: Long, open: (Sheet) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val s = DayStats(evs.filter { it.day == today })
    Reminder.next(evs, baby.interval)?.let { (at, _) ->
        val late = n > at
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (late) Color(0x33FF6F61) else MaterialTheme.colorScheme.surface).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocalDrink, null, tint = tc("bottle")); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { Text("預計下次餵奶", fontSize = 13.sp, color = mute()); Text(hm(at), fontSize = 24.sp, fontWeight = FontWeight.Bold) }
            Text(if (late) "已超過 ${dur(n - at)}" else "還有 ${dur(at - n)}", color = if (late) Acc else mute(), fontWeight = if (late) FontWeight.Bold else FontWeight.Normal)
        }
    }
    timers.breast?.let { b ->
        Panel(color = tc("breast")) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Row { Text("親餵計時中", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text("${hm(b.start)} 開始 · ${Repo.who(b.by)}", fontSize = 13.sp) }
                Text(clock(b.total(n)), fontSize = 46.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
                Text("左側 ${clock(b.el("L", n))} · 右側 ${clock(b.el("R", n))}" + if (b.seg == null) " · 已暫停" else "", fontSize = 14.sp)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fun go(a: String) { scope.launch { Repo.breastAction(a) } }
                    TimerChip("左側", b.side == "L") { go("L") }
                    TimerChip("右側", b.side == "R") { go("R") }
                    TimerChip(if (b.seg != null) "暫停" else "繼續", false) { go(if (b.seg != null) "pause" else "resume") }
                    TimerChip("放棄", false) { go("cancel") }
                    TimerChip("完成", true) { go("done") }
                }
            }
        }
    }
    timers.sleep?.let { sl ->
        Panel(color = tc("sleep")) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Row { Text("睡眠中", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text("${hm(sl.start)} 入睡", fontSize = 13.sp) }
                Text(clock(n - sl.start), fontSize = 46.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimerChip("放棄", false) { scope.launch { Repo.sleepAction("cancel") } }
                    TimerChip(if (Noise.playing.collectAsState().value != null) "停止白噪音" else "播放白噪音", false) {
                        if (Noise.playing.value != null) Noise.stop() else Noise.play("pink", 30)
                    }
                    TimerChip("醒了", true) { scope.launch { Repo.sleepAction("done") } }
                }
            }
        }
    }
    val upd by Updater.latest.collectAsState()
    upd?.let { r ->
        Panel(Modifier.padding(top = 10.dp), color = Grn) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Text(t("有新版本（第 ${r.build} 版）", "Update available (build ${r.build})"), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (r.notes.isNotBlank()) Text(r.notes, fontSize = 13.sp)
                val dl by Updater.downloading.collectAsState()
                Button(onClick = { Updater.download(ctx, r) }, enabled = !dl, modifier = Modifier.padding(top = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Grn)) { Text(if (dl) "下載中，完成後會自動開啟安裝" else "下載並安裝") }
            }
        }
    }
    TodayMeds(n, open)
    val cards by HomeCards.list.collectAsState()
    cards.chunked(2).forEach { row ->
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { type -> val c = cardData(type, evs, s, timers); Stat(Modifier.weight(1f), type, TYPE_NAMES[type] ?: type, c.v1, c.u1, c.v2, c.u2, c.sub, open) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Panel(Modifier.padding(top = 6.dp)) {
        H2("快速記錄")
        TYPE_NAMES.keys.chunked(4).forEach { row ->
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { open(Sheet.Rec(t, null)) }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TypeBadge(t, 40); Spacer(Modifier.height(6.dp)); Text(TYPE_NAMES[t]!!, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    val formula by Repo.formula.collectAsState()
    formulaInfo(formula, evs)?.let { fx ->
        Panel(Modifier.clickable { open(Sheet.Formula) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocalDrink, null); Spacer(Modifier.width(8.dp))
                Text("奶粉還夠喝 ", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(fx.days?.let { t("約 $it", "~$it") } ?: "—", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(" 天", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text("${fx.name} · 目前這罐剩 ${fx.rem.toInt()} g" + if (fx.spare > 0) " · 另有 ${fx.spare} 罐未開" else "", fontSize = 13.sp, color = mute())
        }
    }
    Panel {
        H2("最近記錄") {
            AssistChip(onClick = { share(ctx, handoff(evs, baby, timers)) }, label = { Text("分享交接摘要") }, leadingIcon = { Icon(Icons.Filled.Share, null, Modifier.size(18.dp)) })
        }
        val rec = evs.take(6)
        if (rec.isEmpty()) Text(t("還沒有任何記錄。點上方按鈕，或右下角麥克風說「剛喝了120」。", "No entries yet. Tap a button above, or the mic and say “bottle 120”."), color = mute())
        rec.forEachIndexed { i, e -> EvRow(e, prevSame(rec, i), open); if (i < rec.lastIndex) HorizontalDivider() }
    }
}

object HomeCards {
    val OPTIONS = listOf("breast", "bottle", "pump", "diaper", "sleep", "solid", "temp", "med", "bath")
    val list = kotlinx.coroutines.flow.MutableStateFlow(Prefs.cards.split(",").filter { it in OPTIONS }.ifEmpty { listOf("breast", "bottle", "diaper", "sleep") })
    fun set(l: List<String>) { list.value = l; Prefs.cards = l.joinToString(",") }
}

class CardD(val v1: String, val u1: String, val v2: String = "", val u2: String = "", val sub: String? = null)

fun cardData(type: String, evs: List<Ev>, s: DayStats, timers: Timers): CardD {
    val today = evs.filter { it.day == LocalDate.now() && it.type == type }
    val last = evs.firstOrNull { it.type == type }
    return when (type) {
        "breast" -> CardD(num(s.br), "分", "${s.brc}", "次", last?.let { "上次 " + ago(it.end ?: it.t) })
        "bottle" -> CardD(num(s.bm), "ml", "${s.bc}", "次", last?.let { "上次 ${num(it.ml)}ml · ${ago(it.t)}" })
        "pump" -> CardD(num(s.pump), "ml", "${today.size}", "次", last?.let { "上次 ${num((it.l ?: 0.0) + (it.r ?: 0.0))}ml · ${ago(it.t)}" })
        "diaper" -> CardD("${s.pee}", "小", "${s.poo}", "大", last?.let { "上次 ${it.kind} · ${ago(it.t)}" })
        "sleep" -> CardD(num(r1(s.sl / 3.6e6)), "小時", "${s.sc}", "次", if (timers.sleep != null) "睡眠中" else last?.end?.let { "已醒 " + ago(it) })
        "temp" -> CardD(last?.v?.let(::num) ?: "—", "°C", "${today.size}", "次", last?.let { "上次 " + ago(it.t) + if ((it.v ?: 0.0) >= 38) " · 發燒" else "" })
        else -> CardD("${today.size}", "次", sub = last?.let { listOfNotNull("上次", it.name, ago(it.t)).joinToString(" ") })
    }
}

@Composable
fun TimerChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) Color.White else Color(0x38FFFFFF))
        .clickable(onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) Color(0xFF222222) else Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Stat(m: Modifier, type: String, title: String, v1: String, u1: String, v2: String, u2: String, sub: String?, open: (Sheet) -> Unit) {
    Column(m.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface).clickable { open(Sheet.Rec(type, null)) }.padding(12.dp, 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(typeIcon(type), null, tint = tc(type), modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
            Text(title, color = tc(type), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(v1, fontSize = 28.sp, fontWeight = FontWeight.Bold); Text(" $u1  ", fontSize = 13.sp, color = mute(), modifier = Modifier.padding(bottom = 5.dp))
            if (v2.isNotEmpty()) { Text(v2, fontSize = 28.sp, fontWeight = FontWeight.Bold); Text(" $u2", fontSize = 13.sp, color = mute(), modifier = Modifier.padding(bottom = 5.dp)) }
        }
        Text(sub ?: "今天尚無記錄", fontSize = 12.sp, color = mute(), maxLines = 1)
    }
}

fun handoff(evs: List<Ev>, baby: Baby, t: Timers): String {
    val s = DayStats(evs.filter { it.day == LocalDate.now() })
    val lf = evs.firstOrNull(::isFeed); val ld = evs.firstOrNull { it.type == "diaper" }; val ls = evs.firstOrNull { it.type == "sleep" }
    val nx = Reminder.next(evs, baby.interval)
    if (I18n.en) return "[${baby.name} handoff ${hm(now())}]\nToday: bottle ${num(s.bm)}ml (${s.bc}×), breast ${num(s.br)}min (${s.brc}×), diapers pee ${s.pee}/poop ${s.poo}, sleep ${num(r1(s.sl / 3.6e6))}h\n" +
        "Last feed: ${lf?.let { hm(it.t) + " " + tr(desc(it)) } ?: "—"}\nLast diaper: ${ld?.let { hm(it.t) + " " + tr(it.kind) } ?: "—"}\n" +
        (t.sleep?.let { "Sleeping now (asleep at ${hm(it.start)})" } ?: "Last woke: ${ls?.end?.let { hm(it) } ?: "—"}") +
        "\nNext feed: ${nx?.let { hm(it.first) } ?: "—"}"
    return "【${baby.name} 交接 ${hm(now())}】\n今天：瓶餵 ${num(s.bm)}ml（${s.bc}次）、親餵 ${num(s.br)}分（${s.brc}次）、尿布 小${s.pee}/大${s.poo}、睡 ${num(r1(s.sl / 3.6e6))}小時\n" +
        "上次餵奶：${lf?.let { hm(it.t) + " " + desc(it) } ?: "—"}\n上次換尿布：${ld?.let { hm(it.t) + " " + it.kind } ?: "—"}\n" +
        (t.sleep?.let { "目前睡眠中（${hm(it.start)} 入睡）" } ?: "上次醒來：${ls?.end?.let { hm(it) } ?: "—"}") +
        "\n預計下次餵奶：${nx?.let { hm(it.first) } ?: "—"}"
}

/* ---------------- Log ---------------- */
@Composable
fun LogTab(evs: List<Ev>, open: (Sheet) -> Unit) {
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val d = LocalDate.parse(day)
    val extra by Repo.extra.collectAsState()
    val old = d.isBefore(LocalDate.now().minusDays(119))
    LaunchedEffect(day) { if (old) Repo.loadDay(d) }
    val list = if (old) extra[d] ?: emptyList() else evs.filter { it.day == d }
    val s = DayStats(list)
    Panel(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { day = d.minusDays(1).toString() }) { Icon(Icons.Filled.ChevronLeft, "前一天") }
            Text(t("${d.monthValue}月${d.dayOfMonth}日 ", d.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d ", java.util.Locale.ENGLISH))) + when (d) { LocalDate.now() -> "今天"; LocalDate.now().minusDays(1) -> "昨天"; else -> "" },
                Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            IconButton(onClick = { day = d.plusDays(1).toString() }, enabled = d.isBefore(LocalDate.now())) { Icon(Icons.Filled.ChevronRight, "後一天") }
        }
        Text("瓶餵 ${num(s.bm)} ml · 親餵 ${num(s.br)} 分 · 尿布 ${s.dc} 片 · 睡 ${num(r1(s.sl / 3.6e6))} 小時",
            Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 13.sp, color = mute())
    }
    Panel {
        if (list.isEmpty()) Text("這天沒有記錄。", color = mute())
        list.forEachIndexed { i, e -> EvRow(e, prevSame(list, i), open); if (i < list.lastIndex) HorizontalDivider() }
    }
}

/* ---------------- Stats ---------------- */
@Composable
fun StatsTab(evs: List<Ev>) {
    var range by rememberSaveable { mutableIntStateOf(7) }
    val days = (range - 1 downTo 0).map { LocalDate.now().minusDays(it.toLong()) }
    val st = days.associateWith { d -> DayStats(evs.filter { it.day == d }) }
    val act = max(1, days.count { d -> evs.any { it.day == d } })
    fun tot(f: (DayStats) -> Double) = days.sumOf { f(st[it]!!) }
    Panel(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("趨勢", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            listOf(7, 14, 30).forEach { r -> FilterChip(selected = r == range, onClick = { range = r }, label = { Text("$r 天") }, modifier = Modifier.padding(start = 6.dp)) }
        }
    }
    Panel {
        H2("瓶餵奶量", typeIcon("bottle"), tc("bottle"))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(num(tot { it.bm }), fontSize = 34.sp, fontWeight = FontWeight.Bold); Text(" ml  $range 天總量", color = mute(), modifier = Modifier.weight(1f).padding(bottom = 6.dp))
            Text(num(r1(tot { it.bm } / act)), fontSize = 22.sp, fontWeight = FontWeight.Bold); Text(" ml 日均", color = mute(), modifier = Modifier.padding(bottom = 4.dp))
        }
        val mx = max(1.0, days.maxOf { st[it]!!.bm })
        BarFrame(days) { d ->
            val s = st[d]!!
            if (s.bm > 0) Text(num(s.bm), fontSize = 10.sp)
            Column(Modifier.fillMaxWidth(.82f).height((s.bm / mx * 140).dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val bmax = s.bl.maxOrNull() ?: 1.0
                s.bl.reversed().forEach { v ->
                    Box(Modifier.fillMaxWidth().weight(max(v, 1.0).toFloat()).clip(RoundedCornerShape(4.dp)).background(tc("bottle").copy(alpha = (.55 + .45 * v / bmax).toFloat())))
                }
            }
        }
        Text("每一段是一次瓶餵。", fontSize = 12.sp, color = mute())
    }
    Panel {
        H2("睡眠", typeIcon("sleep"), tc("sleep"))
        Row(verticalAlignment = Alignment.Bottom) { Text(num(r1(tot { it.sl / 3.6e6 } / act)), fontSize = 34.sp, fontWeight = FontWeight.Bold); Text(" 小時 日均", color = mute(), modifier = Modifier.padding(bottom = 6.dp)) }
        Bars(days, days.map { st[it]!!.sl / 3.6e6 }, tc("sleep")) { num(r1(it)) }
    }
    val feeds = evs.filter { isFeed(it) && it.t >= dayStart(days.first()) }.sortedBy { it.t }
    Panel {
        H2("母乳親餵", typeIcon("breast"), tc("breast"))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(num(tot { it.brc.toDouble() }), fontSize = 34.sp, fontWeight = FontWeight.Bold); Text(" 次 · 共 ${num(tot { it.br })} 分鐘", color = mute(), modifier = Modifier.weight(1f).padding(bottom = 6.dp))
        }
        Text("平均餵奶間隔（含瓶餵）：" + if (feeds.size > 1) dur((feeds.last().t - feeds.first().t) / (feeds.size - 1)) else "—", fontSize = 13.sp, color = mute())
        Bars(days, days.map { st[it]!!.br }, tc("breast")) { num(it) }
    }
    Panel {
        H2("尿布", typeIcon("diaper"), tc("diaper"))
        Text("日均小便 ${num(r1(tot { it.pee.toDouble() } / act))} 次 · 大便 ${num(r1(tot { it.poo.toDouble() } / act))} 次", fontSize = 14.sp, color = mute())
        Bars(days, days.map { st[it]!!.dc.toDouble() }, tc("diaper")) { num(it) }
    }
    if (tot { it.pump } > 0) Panel {
        H2("擠奶量", typeIcon("pump"), tc("pump"))
        Bars(days, days.map { st[it]!!.pump }, tc("pump")) { num(it) }
    }
}

@Composable
fun BarFrame(days: List<LocalDate>, bar: @Composable ColumnScope.(LocalDate) -> Unit) {
    val every = if (days.size > 14) 5 else if (days.size > 7) 2 else 1
    Row(Modifier.fillMaxWidth().height(190.dp).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        days.forEachIndexed { i, d ->
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                bar(d)
                Text(if ((days.size - 1 - i) % every == 0) "${d.monthValue}/${d.dayOfMonth}" else "", fontSize = 10.sp, color = mute(), maxLines = 1)
            }
        }
    }
}

@Composable
fun Bars(days: List<LocalDate>, vals: List<Double>, color: Color, fmt: (Double) -> String) {
    val mx = max(1e-9, vals.maxOrNull() ?: 0.0)
    BarFrame(days) { d ->
        val v = vals[days.indexOf(d)]
        if (v > 0 && days.size <= 14) Text(fmt(v), fontSize = 10.sp, maxLines = 1)
        Box(Modifier.fillMaxWidth(.82f).height((if (v > 0) v / mx * 140 else 0.0).dp).clip(RoundedCornerShape(6.dp, 6.dp, 2.dp, 2.dp)).background(color))
    }
}
