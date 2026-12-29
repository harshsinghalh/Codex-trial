// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class IssueReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget get() = IssueWidget()
}

class InboxReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget get() = InboxWidget()
}

class TodayReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget get() = TodayWidget()
}

class IssueWidget : WorkspaceWidget(HomeAction.Assigned)

class InboxWidget : WorkspaceWidget(HomeAction.Unread)

class TodayWidget : WorkspaceWidget(HomeAction.Schedule)

abstract class WorkspaceWidget(
    private val route: HomeAction,
) : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val info =
            flow { emit(context.widgetData(route)) }
                .flowOn(Dispatchers.IO)
                .catch { emit(WidgetData("Unlock Huly to refresh.")) }
                .first()
        provideContent { WidgetBody(route, info) }
    }
}

private const val HEADER_HEIGHT = 82f
private const val ROW_HEIGHT = 48f
private const val CANVAS = 0xFF17191D
private const val PRIMARY = 0xFFFAFAFB
private const val SUPPORTING = 0xFFBCC3CD
private const val ACCENT = 0xFFC5B9FF

@Composable
private fun WidgetBody(
    route: HomeAction,
    info: WidgetData,
) {
    val context = LocalContext.current
    val height = LocalSize.current.height.value
    val count = ((height - HEADER_HEIGHT) / ROW_HEIGHT).toInt().coerceAtLeast(1)
    val open = actionStartActivity(homeIntent(context, route))
    val ink = TextStyle(color = ColorProvider(Color(PRIMARY)), fontSize = 14.sp)
    val secondary = TextStyle(color = ColorProvider(Color(SUPPORTING)), fontSize = 12.sp)
    val heading = TextStyle(color = ColorProvider(Color(ACCENT)), fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Column(GlanceModifier.fillMaxSize().background(Color(CANVAS)).padding(12.dp)) {
        Text(route.label, modifier = GlanceModifier.fillMaxWidth().clickable(open), style = heading, maxLines = 1)
        Text(info.subtitle, modifier = GlanceModifier.fillMaxWidth().clickable(open), style = secondary, maxLines = 1)
        if (info.rows.isEmpty()) {
            Text(
                "Open Huly",
                modifier = GlanceModifier.fillMaxWidth().clickable(open).padding(vertical = 12.dp),
                style = ink,
            )
        }
        info.rows.take(count).forEach { row ->
            val tap = actionStartActivity(homeIntent(context, route, row))
            val line = GlanceModifier.fillMaxWidth().clickable(tap).padding(vertical = 12.dp)
            Text(row.title, modifier = line, style = ink, maxLines = 1)
        }
    }
}

fun Context.scheduleWidgets() {
    val manager = android.appwidget.AppWidgetManager.getInstance(this)
    val providers = listOf(IssueReceiver::class.java, InboxReceiver::class.java, TodayReceiver::class.java)
    for (receiver in providers) {
        val target = android.content.ComponentName(this, receiver)
        val ids = manager.getAppWidgetIds(target)
        if (ids.isNotEmpty()) {
            val intent =
                android.content
                    .Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .setComponent(target)
                    .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            sendBroadcast(intent)
        }
    }
}
