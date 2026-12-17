package net.neoturbine.seshat.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

class ReflectionStatusWidgetProvider : AppWidgetProvider() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        coordinator(context)?.onWidgetEnabled()
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        coordinator(context)?.onWidgetUpdated(appWidgetIds)
    }

    override fun onRestored(
        context: Context,
        oldWidgetIds: IntArray,
        newWidgetIds: IntArray,
    ) {
        super.onRestored(context, oldWidgetIds, newWidgetIds)
        coordinator(context)?.onWidgetUpdated(newWidgetIds)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        coordinator(context)?.onAllWidgetsRemoved()
    }

    private fun coordinator(context: Context): ReflectionWidgetCoordinator? =
        (context.applicationContext as? ReflectionWidgetCoordinatorProvider)?.reflectionWidgetCoordinator
}
