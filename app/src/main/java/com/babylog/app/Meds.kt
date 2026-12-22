package com.babylog.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime

/** A medicine or supplement schedule, shared by the family. */
data class Med(val id: String, val name: String, val dose: String, val times: List<String>, val active: Boolean, val note: String) {
    fun toMap() = mapOf("name" to name, "dose" to dose, "times" to times, "active" to active, "note" to note, "by" to Fb.uid)
    companion object {
        fun from(id: String, m: Map<String, Any?>): Med? {
            val name = m["name"] as? String ?: return null
            @Suppress("UNCHECKED_CAST")
            val times = ((m["times"] as? List<Any?>) ?: emptyList()).mapNotNull { it as? String }.filter { runCatching { LocalTime.parse(it) }.isSuccess }.sorted()
            return Med(id, name, m["dose"] as? String ?: "", times, m["active"] != false, m["note"] as? String ?: "")
        }
    }
}

/** One planned dose: a med at a time on a date. Its status lives in families/{fid}/doses/{key}. */
data class Dose(val med: Med, val date: LocalDate, val time: String) {
    val key get() = "${med.id}_${date.toString().replace("-", "")}_${time.replace(":", "")}"
    val at: Long get() = date.atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
}

object MedAlarm {
    private const val MAX_NAGS = 8          // re-alert every 15 minutes for up to 2 hours
    private const val NAG_MS = 15 * 60_000L

    fun dosesRef() = Fb.fam().collection("doses")
    fun medsRef() = Fb.fam().collection("meds")
    fun notifId(key: String) = 100_000 + (key.hashCode() and 0x3fffffff) % 800_000

    private fun am(c: Context) = c.getSystemService(AlarmManager::class.java)
    private fun pi(c: Context, code: Int, i: Intent?) = PendingIntent.getBroadcast(c, code,
        i ?: Intent(c, MedReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun set(c: Context, at: Long, p: PendingIntent) {
        val a = am(c)
        if (Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
    }

    private fun fireIntent(c: Context, d: Dose, nag: Int) = Intent(c, MedReceiver::class.java).setAction(MedReceiver.FIRE)
        .putExtra("med", d.med.id).putExtra("name", d.med.name).putExtra("dose", d.med.dose)
        .putExtra("date", d.date.toString()).putExtra("time", d.time).putExtra("nag", nag)

    /** Plans the next occurrence of every active schedule; cancels plans for removed ones. */
    fun scheduleAll(c: Context, meds: List<Med>) {
        val old = Prefs.sp.getStringSet("medCodes", emptySet()) ?: emptySet()
        val now = now()
        val codes = mutableSetOf<String>()
        for (m in meds.filter { it.active }) for (time in m.times) {
            var d = Dose(m, LocalDate.now(), time)
            if (d.at <= now) d = d.copy(date = d.date.plusDays(1))
            val code = "${m.id}@$time".hashCode()
            codes += code.toString()
            set(c, d.at, pi(c, code, fireIntent(c, d, 0)))
        }
        for (o in old - codes) o.toIntOrNull()?.let { am(c).cancel(pi(c, it, null)) }
        Prefs.sp.edit().putStringSet("medCodes", codes).apply()
    }

    fun nag(c: Context, d: Dose, nag: Int, delay: Long = NAG_MS) {
        if (nag > MAX_NAGS) return
        set(c, now() + delay, pi(c, d.key.hashCode(), fireIntent(c, d, nag)))
    }
    fun cancelNag(c: Context, key: String) = am(c).cancel(pi(c, key.hashCode(), null))

    fun clear(c: Context, key: String) {
        NotificationManagerCompat.from(c).cancel(notifId(key))
        cancelNag(c, key)
    }

    @SuppressLint("MissingPermission")
    fun notify(c: Context, d: Dose, nag: Int) {
        fun act(a: String, label: String) = NotificationCompat.Action(0, label, PendingIntent.getBroadcast(c, (d.key + a).hashCode(),
            fireIntent(c, d, nag).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        val title = t("該吃 ${d.med.name} 了", "Time for ${d.med.name}")
        val text = listOfNotNull(d.med.dose.ifBlank { null }, t("${d.time} 的劑量", "${d.time} dose"),
            if (nag > 0) t("尚未記錄", "not logged yet") else null).joinToString(" · ")
        runCatching {
            NotificationManagerCompat.from(c).notify(notifId(d.key), NotificationCompat.Builder(c, Notifs.CH_MED)
                .setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(false)
                .setColor(0xFF2D8FD0.toInt())
                .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .addAction(act(MedReceiver.TAKEN, t("吃了", "Taken")))
                .addAction(act(MedReceiver.SNOOZE, t("10 分鐘後提醒", "In 10 min")))
                .addAction(act(MedReceiver.SKIP, t("略過", "Skip")))
                .build())
        }
    }

    suspend fun status(key: String): String? =
        withTimeoutOrNull(6000) { runCatching { dosesRef().document(key).get().await().getString("status") }.getOrNull() }

    /** Marks a dose taken (logs a med record) or skipped. Safe to call from either phone. */
    fun mark(c: Context, d: Dose, taken: Boolean) {
        clear(c, d.key)
        val evId = if (taken) Fb.newId() else null
        dosesRef().document(d.key).set(mapOf(
            "medId" to d.med.id, "name" to d.med.name, "date" to d.date.toString(), "time" to d.time,
            "status" to if (taken) "taken" else "skipped", "at" to now(), "by" to Fb.uid, "evId" to evId,
        ), SetOptions.merge())
        if (evId != null) Repo.save(Ev(evId, "med", now(), name = d.med.name, dose = d.med.dose.ifBlank { null }))
        Repo.toast(if (taken) t("已記錄：${d.med.name}", "Logged: ${d.med.name}") else t("已略過：${d.med.name}", "Skipped: ${d.med.name}"))
    }

    /** Background catch-up: reschedule and clear reminders the other phone already handled. */
    suspend fun sync(c: Context) {
        val meds = withTimeoutOrNull(10_000) { medsRef().get().await().documents.mapNotNull { Med.from(it.id, it.data ?: emptyMap()) } } ?: return
        scheduleAll(c, meds)
        val today = LocalDate.now().toString()
        val done = withTimeoutOrNull(10_000) { dosesRef().whereEqualTo("date", today).get().await().documents.filter { it.getString("status") != null }.map { it.id } } ?: return
        done.forEach { clear(c, it) }
    }
}

class MedReceiver : BroadcastReceiver() {
    companion object {
        const val FIRE = "med_fire"; const val TAKEN = "med_taken"; const val SNOOZE = "med_snooze"; const val SKIP = "med_skip"
    }
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c); I18n.init()
        if (!Prefs.ready || !Fb.init(c)) return
        val med = Med(i.getStringExtra("med") ?: return, i.getStringExtra("name") ?: "", i.getStringExtra("dose") ?: "", emptyList(), true, "")
        val d = Dose(med, LocalDate.parse(i.getStringExtra("date") ?: return), i.getStringExtra("time") ?: return)
        val nag = i.getIntExtra("nag", 0)
        val p = goAsync()
        Repo.scope.launch {
            try {
                when (i.action) {
                    FIRE -> {
                        if (nag == 0) MedAlarm.sync(c)        // also plans tomorrow's dose
                        if (MedAlarm.status(d.key) != null) MedAlarm.clear(c, d.key)
                        else { MedAlarm.notify(c, d, nag); MedAlarm.nag(c, d, nag + 1) }
                    }
                    TAKEN -> MedAlarm.mark(c, d, true)
                    SKIP -> MedAlarm.mark(c, d, false)
                    SNOOZE -> { NotificationManagerCompat.from(c).cancel(MedAlarm.notifId(d.key)); MedAlarm.nag(c, d, nag, 10 * 60_000L) }
                }
            } catch (_: Exception) {
            } finally { p.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c)
        if (!Prefs.ready || !Fb.init(c)) return
        val p = goAsync()
        Repo.scope.launch { try { MedAlarm.sync(c) } catch (_: Exception) {} finally { p.finish() } }
    }
}
