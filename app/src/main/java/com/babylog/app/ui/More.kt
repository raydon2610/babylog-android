@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.babylog.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babylog.app.*
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.time.LocalDate

const val RULES = """rules_version = '2';
service cloud.firestore {
  match /databases/{db}/documents {
    function isMember(fid) {
      return request.auth != null &&
        request.auth.uid in get(/databases/${'$'}(db)/documents/families/${'$'}(fid)).data.members;
    }
    match /families/{fid} {
      allow get: if isMember(fid);
      allow create: if request.auth != null
        && request.resource.data.members == [request.auth.uid];
      allow update: if isMember(fid) || (request.auth != null
        && request.resource.data.diff(resource.data).affectedKeys().hasOnly(['members'])
        && request.resource.data.members.size() == resource.data.members.size() + 1
        && request.resource.data.members.size() <= 8
        && request.auth.uid in request.resource.data.members);
      match /{rest=**} {
        allow read, write: if isMember(fid);
      }
    }
  }
}"""

fun copy(c: Context, t: String, msg: String) {
    c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("babylog", t)); toast(c, msg)
}

@Composable
fun MoreTab(baby: Baby, open: (Sheet) -> Unit) {
    val ctx = LocalContext.current
    val evs by Repo.events.collectAsState()
    val formula by Repo.formula.collectAsState()
    val playing by Noise.playing.collectAsState()
    val until by Noise.until.collectAsState()
    var nMin by remember { mutableIntStateOf(30) }
    var remind by remember { mutableStateOf(Prefs.remind) }
    var pn by remember { mutableStateOf(Prefs.partnerNotif) }
    val nowMs by produceState(now()) { while (true) { kotlinx.coroutines.delay(1000); value = now() } }

    Panel(Modifier.padding(top = 12.dp)) {
        H2("寶寶資料") { OutlinedButton(onClick = { open(Sheet.BabyS) }) { Text("編輯") } }
        Text("${baby.name} · ${baby.sex ?: "性別未設定"} · 生日 ${baby.birth ?: "未設定"}")
        Text("餵奶間隔提醒 ${num(baby.interval)} 小時", fontSize = 13.sp, color = mute())
    }
    Panel {
        H2(t("語言 Language", "Language"), Icons.Filled.Language)
        val lang by I18n.state.collectAsState()
        val opts = listOf("zh" to "中文", "en" to "English")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            opts.forEach { (k, l) -> FilterChip(selected = lang == k, onClick = { I18n.set(k); Notifs.channels(ctx) }, label = { androidx.compose.material3.Text(l) }) }
        }
    }
    Panel {
        H2("首頁卡片", Icons.Filled.Dashboard)
        Text("選擇首頁要顯示的記錄（最多 4 個，依點選順序排列）。", fontSize = 13.sp, color = mute())
        val cards by HomeCards.list.collectAsState()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HomeCards.OPTIONS.forEach { k ->
                val i = cards.indexOf(k)
                FilterChip(selected = i >= 0, onClick = {
                    when {
                        i >= 0 && cards.size == 1 -> toast(ctx, "至少選 1 個")
                        i >= 0 -> HomeCards.set(cards - k)
                        cards.size >= 4 -> toast(ctx, "最多選 4 個")
                        else -> HomeCards.set(cards + k)
                    }
                }, label = { Text((if (i >= 0) "${i + 1}. " else "") + (TYPE_NAMES[k] ?: k)) })
            }
        }
    }
    Panel {
        H2("外觀", Icons.Filled.Palette)
        val mode by ThemeMode.mode.collectAsState()
        val opts = listOf("system" to "跟隨系統", "light" to "淺色", "dark" to "深色")
        ChipRow(opts.map { it.second }, opts.first { it.first == mode }.second) { l -> ThemeMode.set(opts.first { it.second == l }.first) }
    }
    Panel {
        H2("版本與更新", Icons.Filled.SystemUpdate)
        val upd by Updater.latest.collectAsState()
        val scope = rememberCoroutineScope()
        var checking by remember { mutableStateOf(false) }
        Text(t("目前版本：", "Current version: ") + Updater.currentName(ctx) + " (#${Updater.current(ctx)})", fontSize = 14.sp)
        upd?.let { r -> Text(t("有新版本：第 ${r.build} 版", "New: build ${r.build}"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    val (ok, r) = Updater.check(ctx); checking = false
                    toast(ctx, if (!ok) "無法檢查更新" else if (r == null) "已是最新版本" else "有新版本")
                }
            }) { Text(if (checking) "檢查中…" else "檢查更新") }
            upd?.let { r -> Button(onClick = { Updater.download(ctx, r) }) { Text("下載並安裝") } }
        }
        Text(t("App 每 6 小時會自動檢查一次，有新版本會通知你。", "The app checks every 6 hours and notifies you about new versions."), fontSize = 12.sp, color = mute(), modifier = Modifier.padding(top = 6.dp))
    }
    Panel {
        H2("我的顯示名稱")
        Text("讓對方知道每筆是誰記錄的。", fontSize = 13.sp, color = mute())
        ChipRow(listOf("媽媽", "爸爸", "阿嬤", "阿公", "保母"), baby.roles[Repo.uid]) { Repo.setFamily(mapOf("roles" to mapOf(Repo.uid to it))) }
    }
    Panel {
        H2("通知", Icons.Filled.Notifications)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("到點餵奶提醒"); Text(t("上次餵奶 + ${num(baby.interval)} 小時跳出通知", "Alerts ${num(baby.interval)} h after the last feed"), fontSize = 12.sp, color = mute()) }
            Switch(remind, { remind = it; Prefs.remind = it; Reminder.schedule(ctx, evs, baby.interval) })
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("家人新增記錄時通知我"); Text(t("App 在背景時立即通知；完全關閉時約 15 分鐘內通知", "Instant while the app runs in the background; within ~15 min when it's closed"), fontSize = 12.sp, color = mute()) }
            Switch(pn, { pn = it; Prefs.partnerNotif = it })
        }
    }
    MedsPanel(open)
    Panel(Modifier.clickable { open(Sheet.Formula) }) {
        H2("奶粉庫存", Icons.Filled.LocalDrink)
        val fx = formulaInfo(formula, evs)
        Text(fx?.let { "${it.name} · 約可喝 ${it.days ?: "—"} 天" } ?: "尚未設定，點此設定", color = mute())
    }
    Panel(color = tc("sleep")) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            H2("助眠聲音", Icons.Filled.VolumeUp, Color.White)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Noise.SOUNDS.forEach { (k, n) -> TimerChip(n, playing == k) { if (playing == k) Noise.stop() else Noise.play(k, nMin) } }
            }
            Text("自動停止", fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 60, 0).forEach { m -> TimerChip(if (m > 0) "$m 分" else "不停止", nMin == m) { nMin = m; Noise.setTimer(m) } }
            }
            if (playing != null) Text(if (until > 0) "剩 ${clock(until - nowMs)}" else "播放中", modifier = Modifier.padding(top = 10.dp))
        }
    }
    Panel {
        H2("邀請另一半", Icons.Filled.GroupAdd)
        Text(t("把邀請碼傳給另一半。對方安裝這個 App 後選「加入家庭」，貼上邀請碼即可共用同一份記錄。", "Send the invite code to your partner. They install this app, choose “Join family” and paste the code to share the same log."), fontSize = 14.sp)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { share(ctx, t("一起記錄寶寶！安裝「寶寶成長記錄」App（下載：$APK_URL）後選「加入家庭」，貼上這段邀請碼：\n", "Let's log our baby together! Install Baby Log ($APK_URL), choose “Join family” and paste this code:\n") + Prefs.inviteCode()) }, Modifier.weight(1f)) { Text("分享邀請碼") }
            OutlinedButton(onClick = { copy(ctx, Prefs.inviteCode(), "已複製邀請碼") }, Modifier.weight(1f)) { Text("複製") }
        }
        Text("邀請碼等同鑰匙，只傳給家人。", fontSize = 12.sp, color = mute(), modifier = Modifier.padding(top = 6.dp))
    }
    Panel {
        H2("匯出資料", Icons.Filled.Share)
        Text(t("分享最近的所有記錄（CSV 格式），可貼到試算表或給醫師看。", "Share recent records as CSV for a spreadsheet or your doctor."), fontSize = 14.sp, color = mute())
        OutlinedButton(onClick = { share(ctx, csv(evs)) }, Modifier.padding(top = 8.dp)) { Text("分享 CSV") }
    }
    Panel {
        H2(t("Firestore 安全規則", "Firestore security rules"))
        Text(t("在 Firebase 主控台 → Firestore Database → 規則，整段貼上並發布。", "In the Firebase console → Firestore Database → Rules, paste it all and publish."), fontSize = 13.sp, color = mute())
        OutlinedButton(onClick = { copy(ctx, RULES, "已複製安全規則") }, Modifier.padding(top = 8.dp)) { Text("複製規則") }
    }
}

fun csv(evs: List<Ev>): String {
    val rows = listOf(listOf("日期", "時間", "類型", "內容", "備註", "記錄者").map(::tr)) +
        evs.reversed().map { listOf(it.day.toString(), hm(it.t), tr(TYPE_NAMES[it.type] ?: it.type), tr(desc(it)), it.note ?: "", tr(Repo.who(it.by))) }
    return rows.joinToString("\n") { r -> r.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" } }
}

/* ---------------- First-time setup ---------------- */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) }
    var pid by remember { mutableStateOf(Prefs.projectId) }
    var key by remember { mutableStateOf(Prefs.apiKey) }
    var appId by remember { mutableStateOf(Prefs.appId) }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var birth by remember { mutableStateOf<LocalDate?>(null) }
    var sex by remember { mutableStateOf<String?>(null) }
    var role by remember { mutableStateOf("媽媽") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    fun go(block: suspend () -> Unit) {
        busy = true; err = null
        scope.launch {
            try { withTimeout(30_000) { block() }; SyncWorker.enqueue(ctx); onDone() }
            catch (e: Exception) {
                Prefs.fid = ""; Fb.reset(ctx)
                err = when {
                    e.message?.contains("PERMISSION_DENIED") == true -> t("權限被拒：請確認已貼上並發布 Firestore 安全規則（見下方）。", "Permission denied: make sure the Firestore security rules (below) are pasted and published.")
                    e.message?.contains("API key", true) == true || e.message?.contains("API_KEY", true) == true -> t("API 金鑰不正確，請再檢查一次。", "The API key is wrong, please check it.")
                    e.message?.contains("ADMIN_ONLY_OPERATION") == true || e.message?.contains("OPERATION_NOT_ALLOWED") == true -> t("請在 Firebase 的 Authentication 啟用「匿名」登入。", "Turn on Anonymous sign-in under Authentication in Firebase.")
                    e is kotlinx.coroutines.TimeoutCancellationException -> t("連線逾時，請確認網路，以及專案 ID 與 Firestore 已建立。", "Timed out. Check the network, the project ID, and that Firestore is created.")
                    else -> tr("無法連線：") + " " + e.message
                }
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().background(band()).statusBarsPadding().padding(20.dp, 24.dp)) {
            BabyFace(Modifier.size(72.dp))
            Text("寶寶成長記錄", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Text("兩支手機即時同步，一起記錄寶寶的每一天。", color = mute())
            TextButton(onClick = { I18n.set(if (I18n.en) "zh" else "en"); Notifs.channels(ctx) }, contentPadding = PaddingValues(0.dp)) {
                androidx.compose.material3.Text(if (I18n.en) "切換到中文" else "Switch to English")
            }
        }
        Column(Modifier.padding(16.dp)) {
            if (mode == 0) {
                Panel(Modifier.clickable { mode = 1 }) {
                    H2("建立新家庭", Icons.Filled.Add); Text(t("第一次使用、由你設定 Firebase。", "First time — you set up Firebase."), color = mute())
                }
                Panel(Modifier.clickable { mode = 2 }) {
                    H2("加入家庭", Icons.Filled.GroupAdd); Text("另一半已經設定好，傳了邀請碼給你。", color = mute())
                }
                return@Column
            }
            TextButton(onClick = { mode = 0; err = null }) { Icon(Icons.Filled.ChevronLeft, null); Text("返回") }
            if (mode == 1) {
                Panel {
                    H2(t("1. Firebase 設定", "1. Firebase settings"))
                    Text(t("在 Firebase 主控台 → 專案設定 → 一般，找到下面三個值。", "In the Firebase console → Project settings → General, find these three values."), fontSize = 13.sp, color = mute())
                    Label(t("專案 ID（Project ID）", "Project ID")); OutlinedTextField(pid, { pid = it.trim() }, Modifier.fillMaxWidth(), singleLine = true)
                    Label(t("網路 API 金鑰（Web API Key）", "Web API Key")); OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), singleLine = true)
                    Label(t("應用程式 ID（App ID，1: 開頭）", "App ID (starts with 1:)")); OutlinedTextField(appId, { appId = it.trim() }, Modifier.fillMaxWidth(), singleLine = true)
                }
                Panel {
                    H2("2. 寶寶資料")
                    Label("名字或小名"); OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true)
                    Label("生日"); OutlinedButton(onClick = { pickDate(ctx, birth) { birth = it } }) { Text(birth?.toString() ?: "選擇生日") }
                    Label("性別（用於成長曲線）"); ChipRow(listOf("男", "女"), sex) { sex = it }
                }
            } else {
                Panel {
                    H2("貼上邀請碼")
                    OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), placeholder = { Text("BABYLOG-…") }, minLines = 2)
                }
            }
            Panel {
                H2("我是")
                ChipRow(listOf("媽媽", "爸爸", "阿嬤", "阿公", "保母"), role) { role = it }
            }
            err?.let { Text(it, color = Acc, modifier = Modifier.padding(8.dp)) }
            Button(enabled = !busy, onClick = {
                if (mode == 1) {
                    if (pid.isBlank() || key.isBlank() || appId.isBlank()) { err = t("請填寫三個 Firebase 設定值", "Fill in all three Firebase values"); return@Button }
                    if (name.isBlank()) { err = tr("請輸入寶寶名字"); return@Button }
                    Prefs.projectId = pid; Prefs.apiKey = key; Prefs.appId = appId
                    go {
                        Fb.reset(ctx); Fb.init(ctx)
                        val uid = Fb.signIn()
                        val ref = Fb.db.collection("families").document()
                        ref.set(mapOf("members" to listOf(uid), "createdAt" to now())).await()
                        ref.update(mapOf("roles" to mapOf(uid to role), "baby" to mapOf("name" to name.trim(), "birth" to birth?.toString(), "sex" to sex, "interval" to 3.0))).await()
                        Prefs.fid = ref.id
                    }
                } else {
                    val p = Prefs.parseInvite(code) ?: run { err = t("邀請碼格式不對，請整段複製貼上", "That invite code isn't valid — copy and paste the whole thing"); return@Button }
                    Prefs.projectId = p[0]; Prefs.apiKey = p[1]; Prefs.appId = p[2]
                    go {
                        Fb.reset(ctx); Fb.init(ctx)
                        val uid = Fb.signIn()
                        val ref = Fb.db.collection("families").document(p[3])
                        ref.update("members", FieldValue.arrayUnion(uid)).await()
                        ref.update("roles.$uid", role).await()
                        Prefs.fid = p[3]
                    }
                }
            }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(56.dp)) { Text(if (busy) "連線中…" else if (mode == 1) "建立並開始使用" else "加入家庭") }
            if (mode == 1) Panel(Modifier.padding(top = 16.dp)) {
                H2(t("Firestore 安全規則", "Firestore security rules"))
                Text(t("建立前請先到 Firebase → Firestore Database → 規則，貼上這段並按「發布」：", "Before creating, go to Firebase → Firestore Database → Rules, paste this and tap Publish:"), fontSize = 13.sp, color = mute())
                OutlinedButton(onClick = { copy(ctx, RULES, "已複製安全規則") }, Modifier.padding(vertical = 8.dp)) { Text("複製規則") }
                SelectionContainer { Text(RULES, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
            }
        }
    }
}
