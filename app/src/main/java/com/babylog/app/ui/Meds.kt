@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.babylog.app.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babylog.app.*
import java.time.LocalDate

/** Home: today's doses with "taken / skip" buttons. */
@Composable
fun TodayMeds(n: Long, open: (Sheet) -> Unit) {
    val ctx = LocalContext.current
    val meds by Repo.meds.collectAsState()
    val doses by Repo.doses.collectAsState()
    LaunchedEffect(LocalDate.now()) { Repo.watchDoses() }
    val today = LocalDate.now()
    val list = meds.filter { it.active }.flatMap { m -> m.times.map { Dose(m, today, it) } }.sortedBy { it.time }
    if (list.isEmpty()) return
    Panel(Modifier.padding(top = 10.dp)) {
        H2(t("今日用藥", "Today's medicine"), typeIcon("med"), tc("med"))
        list.forEach { d ->
            val st = doses[d.key]
            val status = st?.get("status") as? String
            val due = d.at <= n
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.time, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(d.med.name, fontWeight = FontWeight.Bold)
                    val sub = when (status) {
                        "taken" -> t("已吃", "Taken") + " " + hm((st["at"] as? Number)?.toLong() ?: 0) + " · " + tr(Repo.who(st["by"] as? String))
                        "skipped" -> t("已略過", "Skipped") + " · " + tr(Repo.who(st["by"] as? String))
                        else -> listOfNotNull(d.med.dose.ifBlank { null }, if (due) t("時間到了", "Due now") else t("待服", "Upcoming")).joinToString(" · ")
                    }
                    androidx.compose.material3.Text(sub, fontSize = 13.sp, color = if (status == null && due) Acc else mute())
                }
                when (status) {
                    "taken" -> Icon(Icons.Filled.CheckCircle, null, tint = Grn)
                    "skipped" -> Icon(Icons.Filled.RemoveCircleOutline, null, tint = mute())
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (due) TextButton(onClick = { MedAlarm.mark(ctx, d, false) }) { Text(t("略過", "Skip")) }
                        Button(onClick = { MedAlarm.mark(ctx, d, true) }, colors = ButtonDefaults.buttonColors(containerColor = if (due) tc("med") else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (due) Color.White else MaterialTheme.colorScheme.onSurface)) { Text(t("吃了", "Taken")) }
                    }
                }
            }
        }
    }
}

/** More: list and manage schedules. */
@Composable
fun MedsPanel(open: (Sheet) -> Unit) {
    val meds by Repo.meds.collectAsState()
    Panel {
        H2(t("用藥提醒", "Medicine reminders"), typeIcon("med")) { Button(onClick = { open(Sheet.MedS(null)) }) { Text(t("新增", "Add")) } }
        Text(t("時間到兩支手機都會提醒，每 15 分鐘再提醒一次，直到有人按「吃了」才記錄。", "Both phones remind at each time and again every 15 minutes until someone taps “Taken” — only then is it logged."), fontSize = 13.sp, color = mute())
        if (meds.isEmpty()) Text(t("還沒有設定。例如：維生素D3 每天 09:00。", "Nothing set yet. e.g. Vitamin D3 daily at 09:00."), color = mute(), modifier = Modifier.padding(top = 8.dp))
        meds.forEach { m ->
            Row(Modifier.fillMaxWidth().clickable { open(Sheet.MedS(m)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TypeBadge("med"); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(m.name + (m.dose.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), fontWeight = FontWeight.Bold)
                    Text(t("每天 ", "Daily ") + m.times.joinToString("、"), fontSize = 13.sp, color = mute())
                }
                Switch(m.active, { MedAlarm.medsRef().document(m.id).update("active", it) })
            }
        }
    }
}

@Composable
fun MedForm(med: Med?, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(med?.name ?: "") }
    var dose by remember { mutableStateOf(med?.dose ?: "") }
    var note by remember { mutableStateOf(med?.note ?: "") }
    val times = remember { mutableStateListOf<String>().apply { addAll(med?.times ?: listOf("09:00")) } }
    var sure by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TypeBadge("med"); Spacer(Modifier.width(10.dp))
        Text(if (med == null) t("新增用藥提醒", "New medicine reminder") else t("編輯用藥提醒", "Edit medicine reminder"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
    Label(t("名稱", "Name")); OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("維生素D3", "益生菌", "鐵劑", "魚肝油", "DHA", "鈣").forEach { c -> AssistChip(onClick = { name = tr(c) }, label = { Text(c) }) }
    }
    Label(t("劑量（選填）", "Dose (optional)")); OutlinedTextField(dose, { dose = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(t("例如：1 滴、0.5 ml", "e.g. 1 drop, 0.5 ml")) })
    Label(t("每天提醒時間", "Daily reminder times"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        times.sorted().forEach { tm -> InputChip(selected = true, onClick = { times.remove(tm) }, label = { Text(tm) },
            trailingIcon = { Icon(Icons.Filled.Close, t("刪除", "Remove"), Modifier.size(16.dp)) }) }
        AssistChip(onClick = {
            TimePickerDialog(ctx, { _, h, m -> val v = "%02d:%02d".format(h, m); if (v !in times) times.add(v) }, 9, 0, true).show()
        }, label = { Text(t("＋ 新增時間", "+ Add time")) })
    }
    Label(t("備註（選填）", "Note (optional)")); OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth())
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (med != null) OutlinedButton(onClick = { if (sure) { MedAlarm.medsRef().document(med.id).delete(); close() } else sure = true }, Modifier.weight(1f).height(52.dp)) {
            Text(if (sure) t("再按一次刪除", "Tap again to delete") else t("刪除", "Delete"), color = Acc)
        } else OutlinedButton(onClick = close, Modifier.weight(1f).height(52.dp)) { Text(t("取消", "Cancel")) }
        Button(onClick = {
            if (name.isBlank()) { toast(ctx, t("請輸入名稱", "Please enter a name")); return@Button }
            if (times.isEmpty()) { toast(ctx, t("請至少新增一個時間", "Add at least one time")); return@Button }
            val m = Med(med?.id ?: MedAlarm.medsRef().document().id, name.trim(), dose.trim(), times.sorted(), med?.active ?: true, note.trim())
            MedAlarm.medsRef().document(m.id).set(m.toMap())
            close(); toast(ctx, t("已儲存，兩支手機都會提醒", "Saved — both phones will remind"))
        }, Modifier.weight(1f).height(52.dp)) { Text(t("儲存", "Save")) }
    }
}
