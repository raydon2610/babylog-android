package com.babylog.app

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class BabyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        I18n.init()
        Repo.app = this
        Notifs.channels(this)
        if (Prefs.ready) Fb.init(this)
        SyncWorker.enqueue(this)
    }
}

object Notifs {
    const val CH_TIMER = "timer"; const val CH_REMIND = "remind"; const val CH_PARTNER = "partner"; const val CH_UPDATE = "update"; const val CH_MED = "med"
    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TIMER, tr("計時中"), NotificationManager.IMPORTANCE_LOW).apply { description = tr("親餵與睡眠計時") })
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, tr("餵奶提醒"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_PARTNER, tr("家人新增記錄"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_MED, t("用藥提醒", "Medicine reminders"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATE, tr("新版本通知"), NotificationManager.IMPORTANCE_DEFAULT))
    }
    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun open(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun act(c: Context, a: String): PendingIntent = PendingIntent.getBroadcast(
        c, a.hashCode(), Intent(c, ActionReceiver::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    @android.annotation.SuppressLint("MissingPermission")
    fun timers(c: Context, t: Timers) {
        if (!allowed(c)) return
        val nm = NotificationManagerCompat.from(c)
        val n = now()
        val b = t.breast
        if (b == null) nm.cancel(1) else {
            val running = b.seg != null
            val side = if (b.side == "L") "左側" else "右側"
            val nb = NotificationCompat.Builder(c, CH_TIMER).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(tr("親餵計時中 · $side" + if (running) "" else "（已暫停 ${clock(b.total(n))}）"))
                .setContentText(tr("左 ${clock(b.el("L", n))} · 右 ${clock(b.el("R", n))}　（${Repo.who(b.by)} ${hm(b.start)} 開始）"))
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColor(0xFFE2607F.toInt()).setContentIntent(open(c))
                .addAction(0, tr(if (b.side == "L") "換右側" else "換左側"), act(c, "b_" + if (b.side == "L") "R" else "L"))
                .addAction(0, tr(if (running) "暫停" else "繼續"), act(c, if (running) "b_pause" else "b_resume"))
                .addAction(0, tr("完成"), act(c, "b_done"))
            if (running) nb.setUsesChronometer(true).setShowWhen(true).setWhen(n - b.total(n)) else nb.setShowWhen(false)
            nm.notify(1, nb.build())
        }
        val s = t.sleep
        if (s == null) nm.cancel(2) else {
            nm.notify(2, NotificationCompat.Builder(c, CH_TIMER).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(tr("睡眠中")).setContentText(tr("${hm(s.start)} 入睡"))
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColor(0xFF5468D4.toInt()).setContentIntent(open(c))
                .setUsesChronometer(true).setShowWhen(true).setWhen(s.start)
                .addAction(0, tr("醒了"), act(c, "s_done")).build())
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun remind(c: Context, lastT: Long) {
        if (!allowed(c)) return
        NotificationManagerCompat.from(c).notify(3, NotificationCompat.Builder(c, CH_REMIND).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(tr("該餵奶囉")).setContentText(tr("上次餵奶是 ${hm(lastT)}（${ago(lastT)}）"))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
            .setColor(0xFF1F9A6E.toInt()).setContentIntent(open(c)).build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun update(c: Context, r: Rel) {
        if (!allowed(c)) return
        NotificationManagerCompat.from(c).notify(4, NotificationCompat.Builder(c, CH_UPDATE).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(t("寶寶成長記錄有新版本（第 ${r.build} 版）", "Baby Log update available (build ${r.build})"))
            .setContentText(r.notes.lineSequence().firstOrNull()?.ifBlank { null } ?: tr("點一下下載並安裝"))
            .setAutoCancel(true).setColor(0xFF1F8A64.toInt()).setContentIntent(open(c)).build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun partner(c: Context, e: Ev) {
        if (!allowed(c)) return
        NotificationManagerCompat.from(c).notify(e.id.hashCode(), NotificationCompat.Builder(c, CH_PARTNER).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(tr("${Repo.who(e.by)} 記錄了 ${TYPE_NAMES[e.type] ?: ""}"))
            .setContentText(tr("${hm(e.t)} ${desc(e)}") + (e.note?.let { " · $it" } ?: ""))
            .setAutoCancel(true).setGroup("partner")
            .setColor((TYPE_COLORS[e.type] ?: 0xFF1F8A64).toInt()).setContentIntent(open(c)).build())
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val a = i.action ?: return
        val p = goAsync()
        Repo.scope.launch {
            try {
                if (!Prefs.ready || !Fb.init(c)) return@launch
                when {
                    a.startsWith("b_") -> Repo.breastAction(a.removePrefix("b_"))
                    a == "s_done" -> Repo.sleepAction("done")
                }
                kotlinx.coroutines.delay(400)
                val t = withTimeoutOrNull(5000) { Timers.from(Fb.timersRef().get().await().data) }
                if (t != null) Notifs.timers(c, t)
                BabyWidget.refresh(c)
            } catch (_: Exception) {
            } finally { p.finish() }
        }
    }
}

object Reminder {
    private fun pi(c: Context, lastT: Long) = PendingIntent.getBroadcast(
        c, 7, Intent(c, ReminderReceiver::class.java).putExtra("last", lastT),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun next(events: List<Ev>, interval: Double): Pair<Long, Ev>? {
        val last = events.filter(::isFeed).maxByOrNull { it.t } ?: return null
        return (last.t + (interval * 3_600_000).toLong()) to last
    }
    fun schedule(c: Context, events: List<Ev>, interval: Double) {
        val am = c.getSystemService(AlarmManager::class.java)
        val nx = next(events, interval)
        am.cancel(pi(c, 0))
        if (!Prefs.remind || nx == null || nx.first <= now()) return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nx.first, pi(c, nx.second.t))
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c)
        if (Prefs.remind) Notifs.remind(c, i.getLongExtra("last", now()))
    }
}

/** Runs about every 15 minutes, even when the app is closed. */
class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        Prefs.init(c)
        I18n.init()
        runCatching { Updater.backgroundCheck(c) }
        if (!Prefs.ready || !Fb.init(c) || Fb.uid.isBlank()) return Result.success()
        return try {
            val seen = Prefs.lastSeen
            val fam = withTimeoutOrNull(10_000) { Fb.fam().get().await().data }
            Repo.family.compareAndSet(null, fam)
            if (seen > 0) {
                val news = withTimeoutOrNull(10_000) {
                    Fb.events().whereGreaterThan("createdAt", seen).get().await()
                        .documents.mapNotNull { Ev.from(it.id, it.data ?: emptyMap()) }
                } ?: emptyList()
                if (!MainActivity.visible && Prefs.partnerNotif) news.filter { it.by != Fb.uid }.sortedBy { it.t }.forEach { Notifs.partner(c, it) }
                news.maxOfOrNull { it.createdAt }?.let { if (it > Prefs.lastSeen) Prefs.lastSeen = it }
            }
            val recent = withTimeoutOrNull(10_000) {
                Fb.events().orderBy("t", Query.Direction.DESCENDING).limit(40).get().await()
                    .documents.mapNotNull { Ev.from(it.id, it.data ?: emptyMap()) }
            }
            if (recent != null) Reminder.schedule(c, recent, Baby(fam).interval)
            withTimeoutOrNull(10_000) { Timers.from(Fb.timersRef().get().await().data) }?.let { Notifs.timers(c, it) }
            runCatching { MedAlarm.sync(c) }
            BabyWidget.refresh(c)
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
    companion object {
        fun enqueue(c: Context) {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(
                "sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build())
        }
    }
}

/** Generated sleep sounds, no audio files needed. */
object Noise {
    val SOUNDS = listOf("white" to "白噪音", "pink" to "粉紅噪音", "brown" to "低頻噪音", "rain" to "雨聲", "waves" to "海浪", "fan" to "風扇", "heart" to "心跳")
    val playing = MutableStateFlow<String?>(null)
    val until = MutableStateFlow(0L)
    @Volatile private var token = 0

    fun play(kind: String, mins: Int) {
        val my = ++token
        playing.value = kind
        until.value = if (mins > 0) now() + mins * 60_000L else 0L
        thread(name = "noise") { run(kind, my) }
    }
    fun setTimer(mins: Int) { if (playing.value != null) until.value = if (mins > 0) now() + mins * 60_000L else 0L }
    fun stop() { token++; playing.value = null }

    private fun run(kind: String, my: Int) {
        val sr = 22050
        val buf = ShortArray(2048)
        val at = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(16384).build()
        at.play()
        var n = 0L
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        var brown = 0.0; var lp = 0.0
        val rnd = java.util.Random()
        try {
            while (token == my && (until.value == 0L || now() < until.value)) {
                for (i in buf.indices) {
                    val w = rnd.nextDouble() * 2 - 1
                    b0 = .99886 * b0 + w * .0555179; b1 = .99332 * b1 + w * .0750759; b2 = .969 * b2 + w * .153852
                    b3 = .8665 * b3 + w * .3104856; b4 = .55 * b4 + w * .5329522; b5 = -.7616 * b5 - w * .016898
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * .5362) * .09; b6 = w * .115926
                    brown = (brown + .02 * w) / 1.02
                    val t = n.toDouble() / sr
                    val s = when (kind) {
                        "white" -> w * .22
                        "pink" -> pink
                        "brown" -> brown * 3.2
                        "rain" -> { lp += (pink - lp) * .2; (pink - lp) * 2.2 }
                        "fan" -> { lp += (brown * 3.5 - lp) * .08; lp * 1.6 }
                        "waves" -> brown * 3.2 * (.55 + .45 * sin(2 * PI * .09 * t))
                        else -> { // heart
                            val p = t % .9
                            (if (p < .25) exp(-p / .06) * sin(2 * PI * 58 * p) else 0.0) +
                                (if (p in .28..0.53) exp(-(p - .28) / .06) * sin(2 * PI * 48 * (p - .28)) * .8 else 0.0)
                        }
                    }
                    buf[i] = (s.coerceIn(-1.0, 1.0) * 26000).toInt().toShort()
                    n++
                }
                at.write(buf, 0, buf.size)
            }
        } finally {
            runCatching { at.stop(); at.release() }
            if (token == my) playing.value = null
        }
    }
}
