package us.snakepit.gravitywell.widget

import android.content.Context

/**
 * Unified coordinator for keeping all Gravity Well home screen widgets synchronized
 * whenever cached host, session, action, observatory, or quick-note data changes.
 */
object GravityWellWidgets {

    fun refreshAllFromCache(context: Context) {
        val appCtx = context.applicationContext
        QuotaWidgetUpdater.renderAllWidgetsFromCache(appCtx)
        QuickLaunchWidgetUpdater.renderFromCache(appCtx)
        LiveSessionsWidgetUpdater.renderFromCache(appCtx)
        ActionsInboxWidgetUpdater.renderFromCache(appCtx)
        HostVitalsWidgetUpdater.renderFromCache(appCtx)
    }

    fun refreshSessionWidgets(context: Context) {
        val appCtx = context.applicationContext
        LiveSessionsWidgetUpdater.renderFromCache(appCtx)
        QuickLaunchWidgetUpdater.renderFromCache(appCtx)
        HostVitalsWidgetUpdater.renderFromCache(appCtx)
    }

    fun refreshActionWidgets(context: Context) {
        val appCtx = context.applicationContext
        ActionsInboxWidgetUpdater.renderFromCache(appCtx)
        QuickLaunchWidgetUpdater.renderFromCache(appCtx)
    }

    fun refreshObservatoryWidgets(context: Context) {
        val appCtx = context.applicationContext
        QuotaWidgetUpdater.renderAllWidgetsFromCache(appCtx)
        HostVitalsWidgetUpdater.renderFromCache(appCtx)
    }

    fun refreshQuickNoteWidgets(context: Context) {
        QuickLaunchWidgetUpdater.renderFromCache(context.applicationContext)
    }
}
