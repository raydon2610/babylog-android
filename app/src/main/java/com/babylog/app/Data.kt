package com.babylog.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.widget.Toast
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

object Prefs {
    lateinit var sp: SharedPreferences
    fun init(c: Context) { if (!::sp.isInitialized) sp = c.getSharedPreferences("babylog", Context.MODE_PRIVATE) }
    private fun s(k: String) = sp.getString(k, "") ?: ""
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    var projectId: String get() = s("p"); set(v) = put("p", v)
    var apiKey: String get() = s("k"); set(v) = put("k", v)
    var appId: String get() = s("a"); set(v) = put("a", v)
    var fid: String get() = s("f"); set(v) = put("f", v)
    var remind: Boolean get() = sp.getBoolean("remind", true); set(v) = sp.edit().putBoolean("remind", v).apply()
    var partnerNotif: Boolean get() = sp.getBoolean("pn", true); set(v) = sp.edit().putBoolean("pn", v).apply()
    var lang: String get() = sp.getString("lang", "zh") ?: "zh"; set(v) = sp.edit().putString("lang", v).apply()
    var cards: String get() = sp.getString("cards", "breast,bottle,diaper,sleep") ?: "breast,bottle,diaper,sleep"; set(v) = sp.edit().putString("cards", v).apply()
    var lastUpdCheck: Long get() = sp.getLong("upd", 0); set(v) = sp.edit().putLong("upd", v).apply()
    var notifiedBuild: Int get() = sp.getInt("nb", 0); set(v) = sp.edit().putInt("nb", v).apply()
    var theme: String get() = sp.getString("theme", "system") ?: "system"; set(v) = sp.edit().putString("theme", v).apply()
    var lastSeen: Long get() = sp.getLong("seen", 0); set(v) = sp.edit().putLong("seen", v).apply()
    val configured get() = projectId.isNotBlank() && apiKey.isNotBlank() && appId.isNotBlank()
    val ready get() = configured && fid.isNotBlank()

    fun inviteCode(): String {
        val raw = listOf(projectId, apiKey, appId, fid).joinToString("|")
        return "BABYLOG-" + Base64.encodeToString(raw.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
    fun parseInvite(code: String): List<String>? = runCatching {
        val c = code.trim().substringAfter("BABYLOG-").trim()
        val parts = String(Base64.decode(c, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)).split("|")
        parts.takeIf { it.size == 4 && it.all { p -> p.isNotBlank() } }
    }.getOrNull()
}

object Fb {
    fun init(c: Context): Boolean {
        if (!Prefs.configured) return false
        if (FirebaseApp.getApps(c).isEmpty()) {
            FirebaseApp.initializeApp(
                c, FirebaseOptions.Builder().setProjectId(Prefs.projectId.trim())
                    .setApiKey(Prefs.apiKey.trim()).setApplicationId(Prefs.appId.trim()).build()
            )
        }
        return true
    }
    fun reset(c: Context) { FirebaseApp.getApps(c).forEach { runCatching { it.delete() } } }
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val uid: String get() = runCatching { auth.currentUser?.uid }.getOrNull() ?: ""
    suspend fun signIn(): String = auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid
    fun fam() = db.collection("families").document(Prefs.fid)
    fun events() = fam().collection("events")
    fun timersRef() = fam().collection("meta").document("timers")
    fun formulaRef() = fam().collection("meta").document("formula")
    fun newId(): String = events().document().id
}

object Repo {
    val events = MutableStateFlow<List<Ev>>(emptyList())
    val family = MutableStateFlow<Map<String, Any?>?>(null)
    val timers = MutableStateFlow(Timers())
    val formula = MutableStateFlow<Map<String, Any?>?>(null)
    val growth = MutableStateFlow<List<Pair<String, Map<String, Any?>>>>(emptyList())
    val moments = MutableStateFlow<List<Pair<String, Map<String, Any?>>>>(emptyList())
    val meds = MutableStateFlow<List<Med>>(emptyList())
    val doses = MutableStateFlow<Map<String, Map<String, Any?>>>(emptyMap())
    private var doseReg: ListenerRegistration? = null
    private var doseDay = ""
    /** Listens to today's dose statuses; call again after midnight to move to the new day. */
    fun watchDoses() {
        val today = java.time.LocalDate.now().toString()
        if (!started || today == doseDay) return
        doseDay = today
        doseReg?.remove()
        doseReg = MedAlarm.dosesRef().whereEqualTo("date", today).addSnapshotListener { s, _ ->
            if (s == null) return@addSnapshotListener
            val m = s.documents.associate { it.id to (it.data ?: emptyMap()) }
            m.filter { it.value["status"] != null }.keys.forEach { MedAlarm.clear(app, it) }
            doses.value = m
        }
    }
    val synced = MutableStateFlow(false)
    val extra = MutableStateFlow<Map<java.time.LocalDate, List<Ev>>>(emptyMap())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val regs = mutableListOf<ListenerRegistration>()
    private var started = false
    lateinit var app: Context

    val uid get() = Fb.uid
    fun baby() = Baby(family.value)
    fun who(id: String?): String = id?.let { baby().roles[it] } ?: "家人"

    fun start(c: Context) {
        if (started) return
        started = true
        val f = Fb.fam()
        val since = now() - 120L * 86_400_000
        regs += Fb.events().whereGreaterThanOrEqualTo("t", since).addSnapshotListener { s, e ->
            if (s == null) { if (e != null) toast("同步錯誤：${e.message}"); return@addSnapshotListener }
            val seen = Prefs.lastSeen
            if (seen > 0 && !MainActivity.visible && Prefs.partnerNotif) {
                for (ch in s.documentChanges) if (ch.type == DocumentChange.Type.ADDED) {
                    val ev = Ev.from(ch.document.id, ch.document.data) ?: continue
                    if (ev.by != uid && ev.createdAt > seen) Notifs.partner(app, ev)
                }
            }
            val list = s.documents.mapNotNull { Ev.from(it.id, it.data ?: emptyMap()) }.sortedByDescending { it.t }
            Prefs.lastSeen = maxOf(seen, list.maxOfOrNull { it.createdAt } ?: 0, if (seen == 0L) now() else 0)
            events.value = list
            if (!s.metadata.isFromCache) synced.value = true
            afterChange()
        }
        regs += f.addSnapshotListener { s, _ -> if (s != null) { family.value = s.data ?: emptyMap(); afterChange() } }
        regs += Fb.timersRef().addSnapshotListener { s, _ ->
            if (s != null) { timers.value = Timers.from(s.data); Notifs.timers(app, timers.value); scope.launch { BabyWidget.refresh(app) } }
        }
        regs += Fb.formulaRef().addSnapshotListener { s, _ -> if (s != null) formula.value = s.data }
        regs += f.collection("growth").addSnapshotListener { s, _ ->
            if (s != null) growth.value = s.documents.map { it.id to (it.data ?: emptyMap()) }
        }
        regs += f.collection("moments").addSnapshotListener { s, _ ->
            if (s != null) moments.value = s.documents.map { it.id to (it.data ?: emptyMap()) }
        }
        regs += MedAlarm.medsRef().addSnapshotListener { s, _ ->
            if (s != null) { meds.value = s.documents.mapNotNull { Med.from(it.id, it.data ?: emptyMap()) }.sortedBy { it.times.firstOrNull() ?: "99" }; MedAlarm.scheduleAll(app, meds.value) }
        }
        watchDoses()
    }

    private fun afterChange() {
        Reminder.schedule(app, events.value, baby().interval)
        scope.launch { BabyWidget.refresh(app) }
    }

    fun loadDay(d: java.time.LocalDate) {
        if (extra.value.containsKey(d)) return
        extra.value = extra.value + (d to emptyList())
        Fb.events().whereGreaterThanOrEqualTo("t", dayStart(d)).whereLessThan("t", dayStart(d.plusDays(1))).get()
            .addOnSuccessListener { s ->
                extra.value = extra.value + (d to s.documents.mapNotNull { Ev.from(it.id, it.data ?: emptyMap()) }.sortedByDescending { it.t })
            }
    }

    fun toast(m: String) {
        if (!this::app.isInitialized) return
        scope.launch(Dispatchers.Main) { runCatching { Toast.makeText(app, tr(m), Toast.LENGTH_SHORT).show() } }
    }

    /* ---------- writes (work offline; Firestore syncs later) ---------- */
    fun save(e: Ev) {
        val ev = e.copy(by = e.by ?: uid, createdAt = if (e.createdAt == 0L) now() else e.createdAt)
        Fb.events().document(ev.id).set(ev.toMap()).addOnFailureListener { toast("儲存失敗：${it.message}") }
        val d = ev.day
        if (extra.value.containsKey(d)) extra.value = extra.value - d
    }
    fun delete(e: Ev) {
        Fb.events().document(e.id).delete()
        if (extra.value.containsKey(e.day)) extra.value = extra.value - e.day
    }
    fun setFamily(data: Map<String, Any?>) { Fb.fam().set(data, SetOptions.merge()) }
    fun setDoc(col: String, id: String?, data: Map<String, Any?>) {
        val c = Fb.fam().collection(col)
        (if (id == null) c.document() else c.document(id)).set(data)
    }
    fun delDoc(col: String, id: String) { Fb.fam().collection(col).document(id).delete() }
    fun setFormula(m: Map<String, Any?>) { Fb.formulaRef().set(m) }

    /* ---------- timers ---------- */
    private suspend fun readTimers(): Timers = runCatching { Timers.from(Fb.timersRef().get().await().data) }.getOrElse { timers.value }
    private fun writeBreast(b: Breast?) {
        Fb.timersRef().set(mapOf("breast" to (b?.toMap() ?: FieldValue.delete())), SetOptions.merge())
    }
    private fun writeSleep(s: Sleep?) {
        Fb.timersRef().set(mapOf("sleep" to (s?.toMap() ?: FieldValue.delete())), SetOptions.merge())
    }

    /** a: startL, startR, L, R, pause, resume, done, cancel */
    suspend fun breastAction(a: String) {
        val n = now()
        val cur = readTimers().breast
        if (a == "startL" || a == "startR") {
            if (cur == null) writeBreast(Breast(n, a.takeLast(1), 0, 0, n, uid))
            return
        }
        cur ?: return
        var accL = cur.accL; var accR = cur.accR
        if (cur.seg != null) { if (cur.side == "L") accL += n - cur.seg else accR += n - cur.seg }
        when (a) {
            "L", "R" -> writeBreast(cur.copy(side = a, accL = accL, accR = accR, seg = n))
            "pause" -> writeBreast(cur.copy(accL = accL, accR = accR, seg = null))
            "resume" -> writeBreast(cur.copy(seg = n))
            "cancel" -> writeBreast(null)
            "done" -> {
                val l = (accL / 60000.0).roundToInt(); val r = (accR / 60000.0).roundToInt()
                if (l + r >= 1) {
                    save(Ev(Fb.newId(), "breast", cur.start, end = n, l = l.takeIf { it > 0 }?.toDouble(),
                        r = r.takeIf { it > 0 }?.toDouble(), by = cur.by ?: uid))
                    toast("已記錄親餵 ${l + r} 分鐘")
                } else toast("時間太短，未儲存")
                writeBreast(null)
            }
        }
    }
    fun startSleep(t: Long) = writeSleep(Sleep(t, uid))
    suspend fun sleepAction(a: String) {
        val cur = readTimers().sleep ?: return
        if (a == "done") {
            val end = now()
            if (end - cur.start >= 60_000) { save(Ev(Fb.newId(), "sleep", cur.start, end = end, by = cur.by ?: uid)); toast("已記錄睡眠 ${dur(end - cur.start)}") }
            else toast("時間太短，未儲存")
        }
        writeSleep(null)
    }

    /** recent events for places where listeners are not running (widget, worker, notification buttons) */
    suspend fun recent(limit: Long = 80): List<Ev> {
        if (started && events.value.isNotEmpty()) return events.value
        return withTimeoutOrNull(8000) {
            Fb.events().orderBy("t", Query.Direction.DESCENDING).limit(limit).get().await()
                .documents.mapNotNull { Ev.from(it.id, it.data ?: emptyMap()) }
        } ?: emptyList()
    }
    suspend fun familyNow(): Map<String, Any?>? =
        family.value ?: withTimeoutOrNull(8000) { runCatching { Fb.fam().get().await().data }.getOrNull() }

    suspend fun quick(kind: String) {
        val n = now()
        when (kind) {
            "pee" -> save(Ev(Fb.newId(), "diaper", n, kind = "小便"))
            "poo" -> save(Ev(Fb.newId(), "diaper", n, kind = "大便"))
            "bottle" -> {
                val last = recent().firstOrNull { it.type == "bottle" }
                save(Ev(Fb.newId(), "bottle", n, ml = last?.ml ?: 120.0, sub = last?.sub ?: "配方奶"))
            }
            "sleep" -> if (readTimers().sleep == null) startSleep(n) else sleepAction("done")
        }
    }
}
