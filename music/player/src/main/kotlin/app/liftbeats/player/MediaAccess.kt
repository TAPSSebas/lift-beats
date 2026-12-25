package app.liftbeats.player

import android.service.notification.NotificationListenerService

/**
 * Empty on purpose. Android only lets an app see and control another app's player when the user has
 * turned on "notification access" for a service like this one. The manifest tells Android not to
 * deliver any notifications to it, and nothing here would read them.
 */
class MediaAccess : NotificationListenerService()
