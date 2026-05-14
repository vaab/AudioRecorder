/*
 * Copyright 2024 Valentin Lab
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 */

package com.dimowner.audiorecorder

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.widget.RemoteViews
import com.dimowner.audiorecorder.app.textnote.TextNoteActivity

/**
 * Home-screen widget that opens a blank [TextNoteActivity] in NEW mode on tap.
 *
 * Pattern mirrors [RecordingWidget] / [WidgetReceiver] exactly: AppWidgetProvider
 * registers a PendingIntent that fires a broadcast to a dedicated receiver, which
 * launches the activity. We use a receiver (rather than a direct activity
 * PendingIntent) for symmetry with the audio widget — keeps the launch path uniform.
 */
class TextNoteWidget : AppWidgetProvider() {
	override fun onUpdate(
		context: Context,
		appWidgetManager: AppWidgetManager,
		appWidgetIds: IntArray
	) {
		for (appWidgetId in appWidgetIds) {
			updateTextNoteAppWidget(context, appWidgetManager, appWidgetId)
		}
	}
}

internal fun updateTextNoteAppWidget(
	context: Context,
	appWidgetManager: AppWidgetManager,
	appWidgetId: Int
) {
	val views = RemoteViews(context.packageName, R.layout.text_note_widget)
	views.setOnClickPendingIntent(R.id.btn_text_note_widget, getTextNotePendingIntent(context))
	appWidgetManager.updateAppWidget(appWidgetId, views)
}

@SuppressLint("WrongConstant")
private fun getTextNotePendingIntent(context: Context): PendingIntent {
	val intent = Intent(context, TextNoteWidgetReceiver::class.java)
	// Request code 12 — distinct from RecordingWidget's 11 so the two PendingIntents
	// don't collide in the system's PendingIntent registry.
	return PendingIntent.getBroadcast(context, 12, intent, AppConstants.PENDING_INTENT_FLAGS)
}

class TextNoteWidgetReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		// Launch with FLAG_ACTIVITY_NEW_TASK so we can start an Activity from a
		// BroadcastReceiver context, and tag the intent so TextNoteActivity knows
		// to use finishAndRemoveTask() on exit — returning the user to the
		// launcher rather than back to whatever MainActivity / RecordsActivity
		// the app's main task happened to be on.
		val activityIntent = TextNoteActivity.getNewIntent(context).apply {
			flags = FLAG_ACTIVITY_NEW_TASK
			putExtra(TextNoteActivity.EXTRA_FROM_WIDGET, true)
		}
		context.startActivity(activityIntent)
	}
}
