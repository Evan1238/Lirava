package com.lirava.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.lirava.music.LiravaApplication
import com.lirava.music.MainActivity
import com.lirava.music.R
import com.lirava.music.model.Track

/**
 * Home screen frosted-glass Mini Player widget with Play/Pause, Previous, and Next controls.
 */
class LiravaMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val state = (context.applicationContext as? LiravaApplication)
            ?.container
            ?.playerController
            ?.state
            ?.value
        updateWidgets(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            track = state?.currentTrack,
            isPlaying = state?.isPlaying == true,
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val controller = (context.applicationContext as? LiravaApplication)
            ?.container
            ?.playerController ?: return

        when (intent.action) {
            ACTION_TOGGLE_PLAY -> controller.togglePlayPause()
            ACTION_NEXT -> controller.skipNext()
            ACTION_PREV -> controller.skipPrevious()
        }
    }

    companion object {
        const val ACTION_TOGGLE_PLAY = "com.lirava.music.widget.ACTION_TOGGLE_PLAY"
        const val ACTION_NEXT = "com.lirava.music.widget.ACTION_NEXT"
        const val ACTION_PREV = "com.lirava.music.widget.ACTION_PREV"

        fun updateAllWidgets(
            context: Context,
            track: Track?,
            isPlaying: Boolean,
        ) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, LiravaMusicWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    updateWidgets(context, manager, ids, track, isPlaying)
                }
            }
        }

        private fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            track: Track?,
            isPlaying: Boolean,
        ) {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPi = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val prevPi = actionPendingIntent(context, ACTION_PREV, 101)
            val togglePi = actionPendingIntent(context, ACTION_TOGGLE_PLAY, 102)
            val nextPi = actionPendingIntent(context, ACTION_NEXT, 103)

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_lirava_player).apply {
                    setTextViewText(R.id.widget_title, track?.title ?: "Lirava Ready")
                    setTextViewText(
                        R.id.widget_artist,
                        track?.let { "${it.artist} — ${it.album}" } ?: "Tap to browse music",
                    )
                    setImageViewResource(
                        R.id.widget_play_pause,
                        if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                    )
                    setOnClickPendingIntent(R.id.widget_root, openAppPi)
                    setOnClickPendingIntent(R.id.widget_prev, prevPi)
                    setOnClickPendingIntent(R.id.widget_play_pause, togglePi)
                    setOnClickPendingIntent(R.id.widget_next, nextPi)
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, LiravaMusicWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
