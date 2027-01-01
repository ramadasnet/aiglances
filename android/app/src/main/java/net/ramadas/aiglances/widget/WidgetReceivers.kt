package net.ramadas.aiglances.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import net.ramadas.aiglances.App
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.WidgetKind
import net.ramadas.aiglances.ui.MainActivity

/** Runs [block] after onReceive returned, while the system keeps the process alive for it. */
private fun BroadcastReceiver.launch(context: Context, block: suspend (App) -> Unit) {
    val app = context.applicationContext as App
    val pending = goAsync()
    val work = app.scope.launch { block(app) }
    app.scope.launch {
        // Android gives a receiver 10 seconds. What takes longer goes on without it.
        withTimeoutOrNull(8_000) { work.join() }
        pending.finish()
    }
}

sealed class UsageWidget(private val kind: WidgetKind) : AppWidgetProvider() {

    /** After a restart, an app update, or when a widget is placed. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = launch(context) { app ->
        val state = app.store.updateData { state ->
            // A widget without settings gets the defaults, so that it is refreshed and listed like the others.
            val missing = ids.filterNot(state.widgets::containsKey)
            if (missing.isEmpty()) state else state.copy(widgets = state.widgets + missing.associateWith { state.defaultConfig(kind) })
        }
        app.updater.update(state, ids.toList())
        app.jobs.update(state)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        launch(context) { app -> app.updater.update(app.store.data.first(), listOf(id)) }

    override fun onDeleted(context: Context, ids: IntArray) = launch(context) { app -> app.removeWidgets(ids.toList()) }
}

class SquareWidget : UsageWidget(WidgetKind.SQUARE)
class BarWidget : UsageWidget(WidgetKind.BAR)
class ListWidget : UsageWidget(WidgetKind.LIST)

/** A tap on a widget's refresh button. */
class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        launch(context) { app -> app.refreshWidget(id) }
    }
}

/**
 * A tap on a widget without a refresh button: a double tap refreshes it, and a single one opens the app. Android lets a
 * receiver open an activity for some seconds after a tap in the launcher.
 */
class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        // A first tap may not wait with goAsync: Android holds the second one back until this receiver is done.
        app.doubleTaps.tap(id, onDouble = { refresh(context, id) }) {
            val open = Intent(app, MainActivity::class.java).setData(intent.getStringExtra(EXTRA_OPEN)?.toUri())
            app.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun refresh(context: Context, id: Int) = launch(context) { app ->
        try {
            app.refreshWidget(id)
        } finally {
            withContext(Dispatchers.Main) { app.doubleTaps.finished(id) }
        }
    }

    companion object {
        private const val EXTRA_OPEN = "open"

        /** For a tap on the widget [id] that opens [activity], a [MainActivity], when it stays alone. */
        fun intent(context: Context, id: Int, activity: Intent): Intent = Intent(context, TapReceiver::class.java)
            // The data makes the intent of each widget and provider distinct.
            .setData("aiglances://tap/$id".toUri().buildUpon().appendQueryParameter(EXTRA_OPEN, activity.dataString.orEmpty()).build())
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(EXTRA_OPEN, activity.dataString)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    }
}

/** The launcher placed a widget that was set up in the app first. */
class PinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = intent.getStringExtra(EXTRA_CONFIG) ?: return
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        launch(context) { app -> app.saveWidget(id, Json.decodeFromString(WidgetConfig.serializer(), config)) }
    }

    companion object {
        private const val EXTRA_CONFIG = "config"

        /** Asks the launcher to place a widget with [config]. False when it doesn't support that. */
        fun requestPin(context: Context, config: WidgetConfig, preview: (SizeF) -> RemoteViews): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            val intent = Intent(context, PinnedReceiver::class.java)
                .putExtra(EXTRA_CONFIG, Json.encodeToString(WidgetConfig.serializer(), config))
            // Mutable, because the system adds the new widget's ID. The target is explicit and not exported.
            val callback = PendingIntent.getBroadcast(
                context, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val extras = Bundle().apply {
                putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview(WidgetUpdater.pinPreviewSize(config.kind)))
            }
            return manager.requestPinAppWidget(WidgetUpdater.componentFor(context, config.kind), extras, callback)
        }
    }
}
