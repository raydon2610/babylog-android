package com.babylog.app

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDate
import kotlinx.coroutines.tasks.await

private val KIND = ActionParameters.Key<String>("kind")

class WData(val ok: Boolean, val name: String = "寶寶", val s: DayStats = DayStats(emptyList()),
            val next: Long? = null, val sleeping: Boolean = false, val breast: Boolean = false, val lastMl: Double? = null)

class BabyWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent { Content(d) }
    }

    private suspend fun load(c: Context): WData {
        Prefs.init(c)
        if (!Prefs.ready || !Fb.init(c) || Fb.uid.isBlank()) return WData(false)
        val evs = runCatching { Repo.recent() }.getOrDefault(emptyList())
        val fam = runCatching { Repo.familyNow() }.getOrNull()
        val baby = Baby(fam)
        val t = runCatching { kotlinx.coroutines.withTimeoutOrNull(5000) { Timers.from(Fb.timersRef().get().await().data) } }.getOrNull() ?: Repo.timers.value
        return WData(true, baby.name, DayStats(evs.filter { it.day == LocalDate.now() }),
            Reminder.next(evs, baby.interval)?.first, t.sleep != null, t.breast != null,
            evs.firstOrNull { it.type == "bottle" }?.ml)
    }

    @androidx.compose.runtime.Composable
    private fun Content(d: WData) {
        val ink = ColorProvider(Color(0xFF1D2421))
        val mute = ColorProvider(Color(0xFF5F6B65))
        Column(GlanceModifier.fillMaxSize().background(Color(0xFFF2FAF6)).cornerRadius(20.dp).padding(12.dp)) {
            if (!d.ok) {
                Text(t("打開 App 完成設定", "Open the app to finish setup"), style = TextStyle(color = ink, fontSize = 15.sp),
                    modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>()))
                return@Column
            }
            Row(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(d.name), style = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    tr(when { d.breast -> "親餵計時中"; d.sleeping -> "睡眠中"; d.next != null -> "下次餵奶 ${hm(d.next)}"; else -> "" }),
                    style = TextStyle(color = ColorProvider(Color(if (d.next != null && d.next < now()) 0xFFD9473F else 0xFF1F8A64)), fontSize = 13.sp))
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(t("今天 瓶餵 ${num(d.s.bm)}ml · 親餵 ${num(d.s.br)}分 · 尿布 小${d.s.pee} 大${d.s.poo} · 睡 ${num(r1(d.s.sl / 3.6e6))}h",
                "Today: bottle ${num(d.s.bm)}ml · breast ${num(d.s.br)}m · pee ${d.s.pee} poop ${d.s.poo} · sleep ${num(r1(d.s.sl / 3.6e6))}h"),
                style = TextStyle(color = mute, fontSize = 12.sp))
            Spacer(GlanceModifier.height(8.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                Btn("瓶餵 ${num(d.lastMl ?: 120.0)}", 0xFF1F9A6E, "bottle")
                Spacer(GlanceModifier.width(6.dp))
                Btn("小便", 0xFFD4921F, "pee")
                Spacer(GlanceModifier.width(6.dp))
                Btn("大便", 0xFFB07418, "poo")
                Spacer(GlanceModifier.width(6.dp))
                Btn(if (d.sleeping) "醒了" else "睡著", 0xFF5468D4, "sleep")
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Btn(label: String, color: Long, kind: String) {
        Box(GlanceModifier.height(44.dp).width(66.dp).background(Color(color)).cornerRadius(12.dp)
            .clickable(actionRunCallback<QuickAction>(actionParametersOf(KIND to kind))),
            contentAlignment = Alignment.Center) {
            Text(tr(label), style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
    }

    companion object {
        suspend fun refresh(c: Context) { runCatching { BabyWidget().updateAll(c) } }
    }
}

class QuickAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Prefs.init(context)
        if (!Prefs.ready || !Fb.init(context)) return
        val k = parameters[KIND] ?: return
        Repo.quick(k)
        Repo.toast(when (k) { "pee" -> "已記錄小便"; "poo" -> "已記錄大便"; "bottle" -> "已記錄瓶餵"; else -> "已更新睡眠" })
        kotlinx.coroutines.delay(500)
        BabyWidget.refresh(context)
    }
}

class BabyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BabyWidget()
}
