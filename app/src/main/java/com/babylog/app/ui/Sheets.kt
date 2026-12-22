@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.babylog.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babylog.app.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

fun toast(c: Context, m: String) = Toast.makeText(c, tr(m), Toast.LENGTH_SHORT).show()

class Fld(val k: String, val f: String, val l: String, val u: String = "", val step: Double = 1.0,
          val chips: List<String> = emptyList(), val empty: Boolean = false)

private val TM = Fld("t", "time", "時間")
private val NT = Fld("note", "text", "備註（選填）")
val FORMS: Map<String, List<Fld>> = mapOf(
    "breast" to listOf(Fld("t", "time", "開始時間"), Fld("L", "num", "左側", "分鐘", 1.0, listOf("5", "10", "15", "20")), Fld("R", "num", "右側", "分鐘", 1.0, listOf("5", "10", "15", "20")), NT),
    "bottle" to listOf(TM, Fld("sub", "seg", "類型", chips = listOf("配方奶", "母乳", "混合")), Fld("ml", "num", "奶量", "ml", 10.0, listOf("60", "90", "120", "150", "180", "210")), NT),
    "pump" to listOf(TM, Fld("L", "num", "左側", "ml", 10.0, listOf("30", "60", "90", "120")), Fld("R", "num", "右側", "ml", 10.0, listOf("30", "60", "90", "120")), NT),
    "diaper" to listOf(TM, Fld("kind", "seg", "類型", chips = listOf("小便", "大便", "都有", "乾淨")), Fld("color", "seg", "便便顏色（選填；黑、紅、白色請諮詢醫師）", chips = listOf("黃", "綠", "棕", "黑", "紅", "白")), NT),
    "sleep" to listOf(Fld("t", "time", "入睡時間"), Fld("end", "time", "醒來時間", empty = true), NT),
    "solid" to listOf(TM, Fld("name", "text", "食物", chips = listOf("米粉", "南瓜泥", "紅蘿蔔泥", "蘋果泥", "香蕉", "蛋黃")), Fld("amt", "text", "份量", chips = listOf("幾口", "半碗", "一碗")),
        Fld("first", "toggle", "第一次吃（建議觀察 3 天有無過敏）|First time (watch 3 days for allergies)"), Fld("react", "seg", "反應", chips = listOf("喜歡", "普通", "不吃", "起疹子")), NT),
    "temp" to listOf(TM, Fld("val", "num", "體溫", "°C", 0.1, listOf("36.5", "37", "37.5", "38")), Fld("where", "seg", "量測部位", chips = listOf("耳溫", "額溫", "肛溫", "腋溫")), NT),
    "med" to listOf(TM, Fld("name", "text", "名稱", chips = listOf("維生素D3", "益生菌", "鐵劑", "退燒藥")), Fld("dose", "text", "劑量"), NT),
    "bath" to listOf(TM, NT),
    "note" to listOf(TM, Fld("note", "area", "內容")),
)

private fun evField(e: Ev, k: String): String? = when (k) {
    "ml" -> e.ml?.let(::num); "L" -> e.l?.let(::num); "R" -> e.r?.let(::num); "val" -> e.v?.let(::num)
    "sub" -> e.sub; "kind" -> e.kind; "color" -> e.color; "name" -> e.name; "amt" -> e.amt
    "first" -> if (e.first) "1" else null; "react" -> e.react; "where" -> e.where; "dose" -> e.dose; "note" -> e.note
    else -> null
}

fun pickDateTime(c: Context, init: Long, done: (Long) -> Unit) {
    val z = Instant.ofEpochMilli(init).atZone(zone)
    DatePickerDialog(c, { _, y, m, d ->
        TimePickerDialog(c, { _, h, mi -> done(LocalDateTime.of(y, m + 1, d, h, mi).atZone(zone).toInstant().toEpochMilli()) }, z.hour, z.minute, true).show()
    }, z.year, z.monthValue - 1, z.dayOfMonth).show()
}
fun pickDate(c: Context, init: LocalDate?, done: (LocalDate) -> Unit) {
    val d = init ?: LocalDate.now()
    DatePickerDialog(c, { _, y, m, dd -> done(LocalDate.of(y, m + 1, dd)) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
}
fun fmtDT(ms: Long): String { val z = Instant.ofEpochMilli(ms).atZone(zone); return "${z.monthValue}/${z.dayOfMonth} " + hm(ms) }

@Composable
fun Label(t: String) = Text(t, fontSize = 14.sp, color = mute(), modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))

@Composable
fun ChipRow(items: List<String>, selected: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { FilterChip(selected = it == selected, onClick = { onPick(it) }, label = { Text(it) }) }
    }
}

@Composable
fun NumField(value: String, unit: String, step: Double, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { onChange(num(maxOf(0.0, r1((value.toDoubleOrNull() ?: 0.0) - step)))) }) { Icon(Icons.Filled.Remove, "減少") }
        OutlinedTextField(value, onChange, Modifier.width(120.dp).padding(horizontal = 8.dp), singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        FilledTonalIconButton(onClick = { onChange(num(r1((value.toDoubleOrNull() ?: 0.0) + step))) }) { Icon(Icons.Filled.Add, "增加") }
        Spacer(Modifier.width(8.dp)); Text(unit)
    }
}

@Composable
fun SheetContent(s: Sheet, evs: List<Ev>, baby: Baby, open: (Sheet) -> Unit, close: () -> Unit) {
    when (s) {
        is Sheet.Rec -> if (s.type == "growth") GrowthForm(null, null, close) else if (s.type == "moment") MomentForm(null, null, close) else RecordForm(s.type, s.ev, s.isNew, evs, close)
        is Sheet.GrowthS -> GrowthForm(s.id, s.m, close)
        is Sheet.MomentS -> MomentForm(s.id, s.m, close)
        Sheet.Formula -> FormulaForm(evs, close)
        is Sheet.MedS -> MedForm(s.med, close)
        Sheet.BabyS -> BabyForm(baby, close)
        Sheet.Voice -> VoiceSheet(open, close)
    }
}

@Composable
fun RecordForm(type: String, ev: Ev?, isNew: Boolean, evs: List<Ev>, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val fs = FORMS[type] ?: return
    val timers by Repo.timers.collectAsState()
    val vals = remember {
        mutableStateMapOf<String, String>().apply {
            if (ev != null) fs.forEach { f -> evField(ev, f.k)?.let { put(f.k, it) } }
            else {
                val last = evs.firstOrNull { it.type == type }
                when (type) {
                    "bottle" -> { put("sub", last?.sub ?: "配方奶"); put("ml", num(last?.ml ?: 120.0)) }
                    "diaper" -> put("kind", "小便")
                    "temp" -> { put("val", "36.8"); put("where", last?.where ?: "耳溫") }
                }
            }
        }
    }
    val times = remember { mutableStateMapOf<String, Long?>("t" to (ev?.t ?: now()), "end" to ev?.end) }
    var sure by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TypeBadge(type); Spacer(Modifier.width(10.dp))
        Text((if (isNew) "記錄" else "編輯") + TYPE_NAMES[type], fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
    if (isNew && ev == null && type == "breast") {
        if (timers.breast != null) Text("親餵計時進行中，可在首頁或通知列操作。", color = mute(), modifier = Modifier.padding(top = 8.dp))
        else {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("L" to "開始計時・左側", "R" to "開始計時・右側").forEach { (k, l) ->
                    Button(onClick = { scope.launch { Repo.breastAction("start$k") }; close() }, Modifier.weight(1f).height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = tc("breast"))) { Text(l) }
                }
            }
            Text("或手動輸入已完成的親餵：", fontSize = 13.sp, color = mute(), modifier = Modifier.padding(top = 10.dp))
        }
    }
    if (isNew && ev == null && type == "sleep") {
        if (timers.sleep != null) Text("睡眠計時進行中。", color = mute(), modifier = Modifier.padding(top = 8.dp))
        else {
            Button(onClick = { Repo.startSleep(now()); close() }, Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = tc("sleep"))) { Text("睡著了，開始計時") }
            Text("或手動輸入一段已結束的睡眠（醒來時間留空＝從入睡時間開始計時）：", fontSize = 13.sp, color = mute(), modifier = Modifier.padding(top = 10.dp))
        }
    }
    fs.forEach { f ->
        when (f.f) {
            "time" -> {
                Label(f.l)
                val v = times[f.k]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(v?.let(::fmtDT) ?: "未填", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { pickDateTime(ctx, v ?: now()) { times[f.k] = it } }) { Text("選擇") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (f.empty) listOf(0) else listOf(0, 5, 10, 15, 30, 60)).forEach { m ->
                        AssistChip(onClick = { times[f.k] = now() - m * 60_000L }, label = { Text(if (m == 0) "現在" else "$m 分前") })
                    }
                    if (f.empty && v != null) AssistChip(onClick = { times[f.k] = null }, label = { Text("清除") })
                }
            }
            "num" -> { Label(f.l); NumField(vals[f.k] ?: "", f.u, f.step) { vals[f.k] = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { f.chips.forEach { c -> AssistChip(onClick = { vals[f.k] = tr(c) }, label = { Text(c) }) } } }
            "seg" -> { Label(f.l); ChipRow(f.chips, vals[f.k]) { vals[f.k] = if (vals[f.k] == it) "" else it } }
            "toggle" -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(vals[f.k] == "1", { vals[f.k] = if (it) "1" else "" }); Text(f.l.split("|").let { if (I18n.en && it.size > 1) it[1] else it[0] })
            }
            "area" -> { Label(f.l); OutlinedTextField(vals[f.k] ?: "", { vals[f.k] = it }, Modifier.fillMaxWidth(), minLines = 4) }
            else -> {
                Label(f.l); OutlinedTextField(vals[f.k] ?: "", { vals[f.k] = it }, Modifier.fillMaxWidth(), singleLine = true)
                if (f.chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { f.chips.forEach { c -> AssistChip(onClick = { vals[f.k] = tr(c) }, label = { Text(c) }) } }
            }
        }
    }
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isNew && ev != null) OutlinedButton(onClick = { if (sure) { Repo.delete(ev); close(); toast(ctx, "已刪除") } else sure = true }, Modifier.weight(1f).height(52.dp)) {
            Text(if (sure) "再按一次刪除" else "刪除", color = Acc)
        } else OutlinedButton(onClick = close, Modifier.weight(1f).height(52.dp)) { Text("取消") }
        Button(onClick = {
            fun d(k: String) = vals[k]?.toDoubleOrNull()
            fun s(k: String) = vals[k]?.trim()?.ifBlank { null }
            val t = times["t"] ?: now()
            var end = times["end"]
            val err = when (type) {
                "bottle" -> if ((d("ml") ?: 0.0) <= 0) "請輸入奶量" else null
                "breast", "pump" -> if ((d("L") ?: 0.0) + (d("R") ?: 0.0) <= 0) "請輸入左側或右側" else null
                "diaper" -> if (s("kind") == null) "請選擇類型" else null
                "temp" -> if ((d("val") ?: 0.0) !in 30.0..45.0) "請輸入正確體溫" else null
                "sleep" -> if (end != null && end <= t) "醒來時間要晚於入睡時間" else if (end == null && !isNew) "請填寫醒來時間" else null
                "note" -> if (s("note") == null) "請輸入內容" else null
                else -> null
            }
            if (err != null) { toast(ctx, err); return@Button }
            if (type == "sleep" && end == null) { Repo.startSleep(t); close(); toast(ctx, "開始睡眠計時"); return@Button }
            if (type == "breast" && end == null) end = t + (((d("L") ?: 0.0) + (d("R") ?: 0.0)) * 60_000).toLong()
            Repo.save(Ev(ev?.id ?: Fb.newId(), type, t, end, d("ml"), s("sub"), d("L"), d("R"), s("kind"), s("color"), s("name"), s("amt"),
                vals["first"] == "1", s("react"), d("val"), s("where"), s("dose"), s("note"), ev?.by, ev?.createdAt ?: 0))
            close(); toast(ctx, "已儲存" + TYPE_NAMES[type])
        }, Modifier.weight(1f).height(52.dp)) { Text("儲存") }
    }
    if (!isNew && ev?.by != null) Text("由 ${Repo.who(ev.by)} 記錄", fontSize = 13.sp, color = mute(), modifier = Modifier.padding(top = 8.dp))
}

/* ---------------- Voice / text ---------------- */
@Composable
fun VoiceSheet(open: (Sheet) -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { text = it }
    }
    val idRef = remember { Fb.newId() }
    val parsed = parseInput(text) { idRef }
    Text("說一句或打一句", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(t("例如：「剛喝了120」「10分鐘前換尿布有大便」「左邊15分鐘」「睡著了」「醒了」「體溫37.8」", "e.g. “bottle 120”, “10 min ago diaper poop”, “left 15 right 10”, “asleep”, “awake”, “temp 37.8”. Anything else is saved as a note."), fontSize = 13.sp, color = mute(), modifier = Modifier.padding(vertical = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("輸入或按麥克風") }, singleLine = true)
        Spacer(Modifier.width(8.dp))
        FilledIconButton(onClick = {
            try {
                launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (I18n.en) "en-US" else "zh-TW").putExtra(RecognizerIntent.EXTRA_PROMPT, "說說剛剛的記錄"))
            } catch (e: ActivityNotFoundException) { toast(ctx, "這支手機沒有語音輸入，請改用打字") }
        }, Modifier.size(56.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Acc)) { Icon(Icons.Filled.Mic, "語音輸入", tint = Color.White) }
    }
    Spacer(Modifier.height(12.dp))
    when (parsed) {
        is Parsed.Record -> Panel(color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypeBadge(parsed.ev.type); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${TYPE_NAMES[parsed.ev.type]} · ${hm(parsed.ev.t)}", fontWeight = FontWeight.Bold)
                    Text(desc(parsed.ev).ifBlank { parsed.ev.note ?: "" }, color = mute(), fontSize = 13.sp)
                }
                TextButton(onClick = { open(Sheet.Rec(parsed.ev.type, parsed.ev, isNew = true)) }) { Text("修改") }
            }
        }
        is Parsed.SleepStart -> Panel(color = MaterialTheme.colorScheme.surfaceVariant) { Text("開始睡眠計時，${hm(parsed.t)} 入睡", fontWeight = FontWeight.Bold) }
        Parsed.Wake -> Panel(color = MaterialTheme.colorScheme.surfaceVariant) { Text("結束睡眠計時（醒了）", fontWeight = FontWeight.Bold) }
        null -> {}
    }
    val scope = rememberCoroutineScope()
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = close, Modifier.weight(1f).height(52.dp)) { Text("取消") }
        Button(onClick = {
            when (parsed) {
                null -> toast(ctx, "請先輸入內容")
                is Parsed.Record -> { Repo.save(parsed.ev); close(); toast(ctx, "已儲存" + TYPE_NAMES[parsed.ev.type]) }
                is Parsed.SleepStart -> { if (Repo.timers.value.sleep != null) toast(ctx, "已經在睡眠計時中") else { Repo.startSleep(parsed.t); close() } }
                Parsed.Wake -> { if (Repo.timers.value.sleep == null) toast(ctx, "目前沒有睡眠計時") else { scope.launch { Repo.sleepAction("done") }; close() } }
            }
        }, Modifier.weight(1f).height(52.dp)) { Text("儲存記錄") }
    }
}

/* ---------------- Growth ---------------- */
private val WM = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 15, 18, 21, 24).map { it.toDouble() }
private val WHO = mapOf(
    "b" to mapOf("kg" to listOf(3.3, 4.5, 5.6, 6.4, 7.0, 7.5, 7.9, 8.3, 8.6, 8.9, 9.2, 9.4, 9.6, 10.3, 10.9, 11.5, 12.2),
        "cm" to listOf(49.9, 54.7, 58.4, 61.4, 63.9, 65.9, 67.6, 69.2, 70.6, 72.0, 73.3, 74.5, 75.7, 79.1, 82.3, 85.1, 87.8),
        "head" to listOf(34.5, 37.3, 39.1, 40.5, 41.6, 42.6, 43.3, 44.0, 44.5, 45.0, 45.4, 45.8, 46.1, 46.8, 47.4, 47.8, 48.3)),
    "g" to mapOf("kg" to listOf(3.2, 4.2, 5.1, 5.8, 6.4, 6.9, 7.3, 7.6, 7.9, 8.2, 8.5, 8.7, 8.9, 9.6, 10.2, 10.8, 11.5),
        "cm" to listOf(49.1, 53.7, 57.1, 59.8, 62.1, 64.0, 65.7, 67.3, 68.7, 70.1, 71.5, 72.8, 74.0, 77.5, 80.7, 83.7, 86.4),
        "head" to listOf(33.9, 36.5, 38.3, 39.5, 40.6, 41.5, 42.2, 42.8, 43.4, 43.8, 44.2, 44.6, 44.9, 45.6, 46.2, 46.7, 47.2)))
private val SPREAD = mapOf("kg" to (.78 to 1.23), "cm" to (.93 to 1.07), "head" to (.94 to 1.06))
private val GM = linkedMapOf("kg" to ("體重" to "kg"), "cm" to ("身長" to "cm"), "head" to ("頭圍" to "cm"))
private fun dbl(m: Map<String, Any?>, k: String) = (m[k] as? Number)?.toDouble()

@Composable
fun GrowthTab(baby: Baby, open: (Sheet) -> Unit) {
    val growth by Repo.growth.collectAsState()
    val moments by Repo.moments.collectAsState()
    var metric by remember { mutableStateOf("kg") }
    val gl = growth.filter { it.second["t"] != null }.sortedByDescending { (it.second["t"] as Number).toLong() }
    Panel(Modifier.padding(top = 12.dp)) {
        H2("成長曲線", Icons.Filled.ShowChart) { Button(onClick = { open(Sheet.Rec("growth", null)) }) { Text("新增量測") } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GM.forEach { (k, p) ->
                val latest = gl.firstNotNullOfOrNull { dbl(it.second, k) }
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    FilterChip(selected = metric == k, onClick = { metric = k }, label = {
                        Column(Modifier.padding(vertical = 6.dp)) { Text(p.first, fontSize = 12.sp); Text((latest?.let(::num) ?: "—") + " " + p.second, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (baby.birth == null) Text("請先在「更多 → 寶寶資料」設定生日，才能畫出成長曲線。", color = mute(), modifier = Modifier.padding(top = 8.dp))
        else {
            GrowthChart(baby, metric, growth.map { it.second })
            Text(t("綠色帶為 WHO 兒童生長標準約第 3–97 百分位（近似值，僅供參考，請以兒科醫師評估為準）。", "The green band is roughly the WHO 3rd–97th percentile (approximate, for reference only — ask your pediatrician)."), fontSize = 12.sp, color = mute())
        }
        gl.forEach { (id, g) ->
            Row(Modifier.fillMaxWidth().clickableRow { open(Sheet.GrowthS(id, g)) }.padding(vertical = 10.dp)) {
                Text(dayOf((g["t"] as Number).toLong()).toString(), fontWeight = FontWeight.Bold, modifier = Modifier.width(110.dp))
                Text(GM.keys.mapNotNull { k -> dbl(g, k)?.let { "${GM[k]!!.first} ${num(it)}${GM[k]!!.second}" } }.joinToString(" · "))
            }
        }
    }
    Panel {
        H2("成長日記", Icons.Filled.Star) { OutlinedButton(onClick = { open(Sheet.Rec("moment", null)) }) { Text("新增") } }
        val ms = moments.filter { it.second["t"] != null }.sortedByDescending { (it.second["t"] as Number).toLong() }
        if (ms.isEmpty()) Text("記下第一次笑、翻身、長牙、打疫苗、看診⋯⋯", color = mute())
        ms.forEach { (id, m) ->
            Row(Modifier.fillMaxWidth().clickableRow { open(Sheet.MomentS(id, m)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TypeBadge("moment"); Spacer(Modifier.width(10.dp))
                Column {
                    Text("${m["title"] ?: ""}  ·  ${m["kind"] ?: ""}", fontWeight = FontWeight.Bold)
                    Text(dayOf((m["t"] as Number).toLong()).toString() + ((m["note"] as? String)?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), fontSize = 13.sp, color = mute())
                }
            }
        }
    }
}

fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)

@Composable
fun GrowthChart(baby: Baby, k: String, rows: List<Map<String, Any?>>) {
    val bd = dayStart(baby.birth!!)
    val pts = rows.mapNotNull { g -> val v = dbl(g, k) ?: return@mapNotNull null; val t = (g["t"] as? Number)?.toLong() ?: return@mapNotNull null
        ((t - bd) / (30.4375 * 86_400_000)) to v }.sortedBy { it.first }
    val maxM = minOf(24.0, maxOf(3.0, Math.ceil((pts.maxOfOrNull { it.first } ?: 0.0) + 1)))
    val med = WHO[if (baby.sex == "女") "g" else "b"]!![k]!!
    val (lo, hi) = SPREAD[k]!!
    fun at(m: Double): Double { for (i in 1 until WM.size) if (m <= WM[i]) { val f = (m - WM[i - 1]) / (WM[i] - WM[i - 1]); return med[i - 1] + f * (med[i] - med[i - 1]) }; return med.last() }
    val ms = (0..40).map { it * maxM / 40 }
    val all = ms.map { at(it) * lo } + ms.map { at(it) * hi } + pts.map { it.second }
    val y0 = Math.floor(all.min()); val y1 = Math.ceil(all.max())
    val ink = mute(); val acc = Acc; val grn = MaterialTheme.colorScheme.primary
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(240.dp).padding(top = 10.dp)) {
        val L = 70f; val B = 50f; val W = size.width; val H = size.height
        fun X(m: Double) = (L + m / maxM * (W - L - 20)).toFloat()
        fun Y(v: Double) = (10 + (1 - (v - y0) / (y1 - y0)) * (H - B - 10)).toFloat()
        val paint = android.graphics.Paint().apply { color = ink.toArgbInt(); textSize = 30f; isAntiAlias = true }
        val step = maxOf(1, ((y1 - y0) / 5).toInt())
        var v = y0
        while (v <= y1) {
            drawLine(ink.copy(alpha = .2f), androidx.compose.ui.geometry.Offset(L, Y(v)), androidx.compose.ui.geometry.Offset(W - 20, Y(v)))
            drawContext.canvas.nativeCanvas.drawText(num(v), 6f, Y(v) + 10, paint); v += step
        }
        val sx = if (maxM <= 6) 1 else if (maxM <= 12) 2 else 3
        var m = 0
        while (m <= maxM) { drawContext.canvas.nativeCanvas.drawText(if (m == 0) "出生" else "${m}月", X(m.toDouble()) - 22, H - 8, paint); m += sx }
        val band = androidx.compose.ui.graphics.Path().apply {
            moveTo(X(ms[0]), Y(at(ms[0]) * hi)); ms.forEach { lineTo(X(it), Y(at(it) * hi)) }
            ms.reversed().forEach { lineTo(X(it), Y(at(it) * lo)) }; close()
        }
        drawPath(band, grn.copy(alpha = .16f))
        for (i in 1 until ms.size) if (i % 2 == 0) drawLine(grn, androidx.compose.ui.geometry.Offset(X(ms[i - 1]), Y(at(ms[i - 1]))), androidx.compose.ui.geometry.Offset(X(ms[i]), Y(at(ms[i]))), 3f)
        for (i in 1 until pts.size) drawLine(acc, androidx.compose.ui.geometry.Offset(X(pts[i - 1].first), Y(pts[i - 1].second)), androidx.compose.ui.geometry.Offset(X(pts[i].first), Y(pts[i].second)), 6f)
        pts.forEach { drawCircle(acc, 11f, androidx.compose.ui.geometry.Offset(X(it.first), Y(it.second))) }
    }
}
private fun Color.toArgbInt(): Int = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

@Composable
fun GrowthForm(id: String?, m: Map<String, Any?>?, close: () -> Unit) {
    val ctx = LocalContext.current
    var date by remember { mutableStateOf((m?.get("t") as? Number)?.toLong()?.let(::dayOf) ?: LocalDate.now()) }
    val vals = remember { mutableStateMapOf<String, String>().apply { GM.keys.forEach { k -> m?.let { dbl(it, k) }?.let { put(k, num(it)) } } } }
    var sure by remember { mutableStateOf(false) }
    Text(if (id == null) "新增量測" else "編輯量測", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Label("日期"); OutlinedButton(onClick = { pickDate(ctx, date) { date = it } }) { Text(date.toString()) }
    GM.forEach { (k, p) -> Label("${p.first}（${p.second}）")
        OutlinedTextField(vals[k] ?: "", { vals[k] = it }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (id != null) OutlinedButton(onClick = { if (sure) { Repo.delDoc("growth", id); close() } else sure = true }, Modifier.weight(1f).height(52.dp)) { Text(if (sure) "再按一次刪除" else "刪除", color = Acc) }
        Button(onClick = {
            val data = mutableMapOf<String, Any?>("t" to dayStart(date) + 12 * 3_600_000L, "by" to (m?.get("by") ?: Repo.uid))
            GM.keys.forEach { data[it] = vals[it]?.toDoubleOrNull() }
            if (GM.keys.all { data[it] == null }) { toast(ctx, "請至少輸入一項"); return@Button }
            Repo.setDoc("growth", id, data); close(); toast(ctx, "已儲存")
        }, Modifier.weight(1f).height(52.dp)) { Text("儲存") }
    }
}

@Composable
fun MomentForm(id: String?, m: Map<String, Any?>?, close: () -> Unit) {
    val ctx = LocalContext.current
    var date by remember { mutableStateOf((m?.get("t") as? Number)?.toLong()?.let(::dayOf) ?: LocalDate.now()) }
    var kind by remember { mutableStateOf(m?.get("kind") as? String ?: "里程碑") }
    var title by remember { mutableStateOf(m?.get("title") as? String ?: "") }
    var note by remember { mutableStateOf(m?.get("note") as? String ?: "") }
    var sure by remember { mutableStateOf(false) }
    Text(if (id == null) "新增成長日記" else "編輯成長日記", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Label("日期"); OutlinedButton(onClick = { pickDate(ctx, date) { date = it } }) { Text(date.toString()) }
    Label("類型"); ChipRow(listOf("里程碑", "第一次", "疫苗", "看診", "日記"), kind) { kind = it }
    Label("標題"); OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("第一次笑", "抬頭", "翻身", "坐穩", "爬行", "長第一顆牙", "站立", "走路", "叫爸爸媽媽").forEach { AssistChip(onClick = { title = tr(it) }, label = { Text(it) }) }
    }
    Label("內容（選填）"); OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), minLines = 3)
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (id != null) OutlinedButton(onClick = { if (sure) { Repo.delDoc("moments", id); close() } else sure = true }, Modifier.weight(1f).height(52.dp)) { Text(if (sure) "再按一次刪除" else "刪除", color = Acc) }
        Button(onClick = {
            if (title.isBlank()) { toast(ctx, "請輸入標題"); return@Button }
            Repo.setDoc("moments", id, mapOf("t" to dayStart(date) + 12 * 3_600_000L, "kind" to kind, "title" to title.trim(), "note" to note.trim(), "by" to (m?.get("by") ?: Repo.uid)))
            close(); toast(ctx, "已儲存")
        }, Modifier.weight(1f).height(52.dp)) { Text("儲存") }
    }
}

/* ---------------- Formula ---------------- */
class FInfo(val name: String, val rem: Double, val spare: Int, val daily: Double, val days: Int?)
fun formulaInfo(f: Map<String, Any?>?, evs: List<Ev>): FInfo? {
    val name = f?.get("name") as? String ?: return null
    fun d(k: String, def: Double) = (f[k] as? Number)?.toDouble() ?: def
    val gpm = d("scoopG", 4.5) / d("mlPerScoop", 30.0)
    val opened = (f["openedAt"] as? Number)?.toLong() ?: 0
    val used = evs.filter { it.type == "bottle" && it.t >= opened }.sumOf { if (it.sub == "配方奶") it.ml ?: 0.0 else if (it.sub == "混合") (it.ml ?: 0.0) / 2 else 0.0 } * gpm
    val rem = maxOf(0.0, d("startG", 0.0) - used)
    var tot = 0.0; var n = 0
    for (i in 1..7) { val day = LocalDate.now().minusDays(i.toLong()); val s = DayStats(evs.filter { it.day == day }); if (s.bc > 0) { tot += s.fm; n++ } }
    val daily = if (n > 0) tot / n * gpm else 0.0
    val spare = d("spare", 0.0).toInt()
    return FInfo(name, rem, spare, daily, if (daily > 0) ((rem + spare * d("canG", 800.0)) / daily).toInt() else null)
}

@Composable
fun FormulaForm(evs: List<Ev>, close: () -> Unit) {
    val ctx = LocalContext.current
    val f by Repo.formula.collectAsState()
    val fx = formulaInfo(f, evs)
    val vals = remember { mutableStateMapOf(
        "name" to (f?.get("name") as? String ?: ""), "canG" to num((f?.get("canG") as? Number)?.toDouble() ?: 800.0),
        "rem" to num(fx?.rem?.let { Math.round(it).toDouble() } ?: (f?.get("canG") as? Number)?.toDouble() ?: 800.0),
        "scoopG" to num((f?.get("scoopG") as? Number)?.toDouble() ?: 4.5), "mlPerScoop" to num((f?.get("mlPerScoop") as? Number)?.toDouble() ?: 30.0),
        "spare" to num((f?.get("spare") as? Number)?.toDouble() ?: 0.0)) }
    Text("奶粉庫存", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    if (fx != null && f != null) {
        Text(t("目前這罐剩 ${fx.rem.toInt()} g，日均用量約 ${fx.daily.toInt()} g，" + (fx.days?.let { "約可喝 $it 天。" } ?: "需要幾天的瓶餵記錄才能估算。"),
            "Current can: ${fx.rem.toInt()} g left, about ${fx.daily.toInt()} g a day. " + (fx.days?.let { "Lasts about $it days." } ?: "Needs a few days of bottle logs to estimate.")), modifier = Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Repo.setFormula(f!! + mapOf("startG" to f!!["canG"], "openedAt" to now(), "spare" to maxOf(0, fx.spare - 1))); close(); toast(ctx, "已開新一罐") }, Modifier.weight(1f)) { Text("開新一罐") }
            OutlinedButton(onClick = { Repo.setFormula(f!! + mapOf("spare" to fx.spare + 1)); close(); toast(ctx, "備用罐 +1") }, Modifier.weight(1f)) { Text("買了一罐") }
        }
    } else Text("設定後，每次記錄「配方奶」瓶餵會自動扣除用量，並估算還能喝幾天。", color = mute(), modifier = Modifier.padding(vertical = 8.dp))
    listOf("name" to "奶粉名稱", "canG" to "每罐克數 (g)", "rem" to "目前這罐剩餘克數 (g)", "scoopG" to "每匙克數 (g)", "mlPerScoop" to "每匙沖泡水量 (ml)", "spare" to "未開封備用罐數").forEach { (k, l) ->
        Label(l); OutlinedTextField(vals[k] ?: "", { vals[k] = it }, Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (k == "name") KeyboardType.Text else KeyboardType.Decimal))
    }
    Button(onClick = {
        val name = vals["name"]!!.trim(); if (name.isBlank()) { toast(ctx, "請輸入奶粉名稱"); return@Button }
        fun d(k: String, def: Double) = vals[k]?.toDoubleOrNull() ?: def
        Repo.setFormula(mapOf("name" to name, "canG" to d("canG", 800.0), "startG" to d("rem", 0.0), "openedAt" to now(),
            "scoopG" to d("scoopG", 4.5), "mlPerScoop" to d("mlPerScoop", 30.0), "spare" to d("spare", 0.0).toInt()))
        close(); toast(ctx, "已更新奶粉庫存")
    }, Modifier.fillMaxWidth().padding(top = 20.dp).height(52.dp)) { Text("儲存 / 校正剩餘量") }
}

/* ---------------- Baby ---------------- */
@Composable
fun BabyForm(baby: Baby, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(baby.name) }
    var birth by remember { mutableStateOf(baby.birth) }
    var sex by remember { mutableStateOf(baby.sex) }
    var interval by remember { mutableStateOf(num(baby.interval)) }
    Text("寶寶資料", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Label("名字或小名"); OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true)
    Label("生日"); OutlinedButton(onClick = { pickDate(ctx, birth) { birth = it } }) { Text(birth?.toString() ?: "選擇生日") }
    Label("性別（用於成長曲線）"); ChipRow(listOf("男", "女"), sex) { sex = it }
    Label("預計餵奶間隔"); NumField(interval, "小時", 0.5) { interval = it }
    Button(onClick = {
        if (name.isBlank()) { toast(ctx, "請輸入名字"); return@Button }
        Repo.setFamily(mapOf("baby" to mapOf("name" to name.trim(), "birth" to birth?.toString(), "sex" to sex, "interval" to (interval.toDoubleOrNull() ?: 3.0))))
        close(); toast(ctx, "已儲存")
    }, Modifier.fillMaxWidth().padding(top = 20.dp).height(52.dp)) { Text("儲存") }
}
