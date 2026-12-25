package io.github.bqj6666.sonyear

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log

class AliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!KeepAlive.shouldRecover(context)) return
        Log.i(TAG, "watchdog wake -> ensuring HeadsetDetectService")
        runCatching { context.startService(Intent(context, HeadsetDetectService::class.java)) }
        scheduleNext(context)
    }

    companion object {
        private const val TAG = "SonyEar/Alive"
        private const val ACTION_ALIVE = "io.github.bqj6666.sonyear.ALIVE_TICK"
        private const val INTERVAL_MS = 15 * 60 * 1000L

        private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx,
            0x5310,
            Intent(ctx, AliveReceiver::class.java).setAction(ACTION_ALIVE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        @JvmStatic
        fun scheduleNext(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            am.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + INTERVAL_MS, pending(ctx))
        }

        @JvmStatic
        fun cancel(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(pending(ctx))
        }
    }
}
