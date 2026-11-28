package ir.subrunner.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ir.subrunner.R

/** Notification surfaces for the VPN process: one ongoing status notification, one event channel. */
class VpnNotifications(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        createChannels()
    }

    private fun createChannels() {
        val status = NotificationChannel(
            CHANNEL_STATUS,
            context.getString(R.string.notif_channel_status),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_status_desc)
            setShowBadge(false)
        }
        val events = NotificationChannel(
            CHANNEL_EVENTS,
            context.getString(R.string.notif_channel_events),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager?.createNotificationChannels(listOf(status, events))
    }

    fun buildStateNotification(state: VpnState): Notification {
        val title = when (state.phase) {
            VpnPhase.CONNECTED.name -> context.getString(R.string.notif_connected)
            VpnPhase.CONNECTING.name, VpnPhase.PREPARING.name -> context.getString(R.string.notif_connecting)
            VpnPhase.RECONNECTING.name -> context.getString(R.string.notif_reconnecting)
            VpnPhase.ERROR.name -> context.getString(R.string.notif_error)
            else -> context.getString(R.string.notif_idle)
        }
        val text = buildString {
            append(state.nodeLabel.ifBlank { context.getString(R.string.notif_no_node) })
            if (state.candidates > 1) append(" · ").append(context.getString(R.string.notif_candidates, state.candidates))
            if (state.error.isNotBlank()) append(" · ").append(state.error)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(state.phase != VpnPhase.ERROR.name)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
        if (state.phase != VpnPhase.IDLE.name) {
            builder.addAction(0, context.getString(R.string.action_disconnect), disconnectIntent())
        }
        return builder.build()
    }

    fun update(notification: Notification) {
        runCatching { manager?.notify(NOTIFICATION_ID, notification) }
    }

    fun notifyEvent(id: Int, title: String, body: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        manager?.notify(id, notification)
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent().apply {
            setClassName(context.packageName, "ir.subrunner.MainActivity")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun disconnectIntent(): PendingIntent {
        val intent = Intent(context, SubRunnerVpnService::class.java).apply {
            action = SubRunnerVpnService.ACTION_STOP
        }
        return PendingIntent.getService(context, 2, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val CHANNEL_STATUS = "vpn_status"
        const val CHANNEL_EVENTS = "vpn_events"
        const val NOTIFICATION_ID = 1001
    }
}
