package com.example.multi

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Home screen widget opening the most recently viewed note. */
class LastNoteWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            val clickIntent = Intent(context, LastNoteWidget::class.java).apply { action = ACTION_OPEN }
            val pending = PendingIntent.getBroadcast(
                context,
                0,
                clickIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val views = RemoteViews(context.packageName, R.layout.last_note_widget).apply {
                setOnClickPendingIntent(R.id.widget_root, pending)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_OPEN) {
            CoroutineScope(Dispatchers.IO).launch {
                // If they can't be read (#1018), the page with all of them says so.
                val note = runCatching { ServiceLocator.provideNotesRepository(context).getNotes() }.getOrNull()?.firstOrNull()
                val screen = if (note != null) Screen.Note(note.id) else Screen.Notes
                context.startActivity(linkIntent(context, screen))
            }
        }
    }

    companion object {
        /** What a tap on the widget sends. */
        internal const val ACTION_OPEN = "com.example.multi.action.OPEN_LAST_NOTE"
    }
}

