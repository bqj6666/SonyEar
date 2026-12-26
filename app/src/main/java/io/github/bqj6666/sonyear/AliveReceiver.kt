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
        if (intent == null || ACTION != intent.action) return
        if (!KeepAlive.shouldRecover(context)) {
            cancel(context)
            Log.i(TAG, "keepalive skipped (user stopped)")
            return
        }
        if (!HeadsetDetectService.RUNNING) {
            try {
                context.startService(Intent(context, HeadsetDetectService::class.java))
                Log.i(TAG, "keepalive: service ensured")
            } catch (e: Exception) {
                cancel(context)
                Log.e(TAG, "keepalive start failed: $e")
                return
            }
        }
        scheduleNext(context)
    }

    companion object {
        private const val TAG = "SonyEar/Alive"
        internal const val ACTION = "io.github.bqj6666.sonyear.KEEPALIVE"
        private const val LEGACY_ACTION = "io.github.bqj6666.sonyear.ALIVE_TICK"
        private const val LEGACY_REQ_CODE = 0x5310
        private const val INTERVAL_MS = 30_000L

        @JvmStatic
        fun scheduleNext(ctx: Context) {
            if (!KeepAlive.shouldRecover(ctx)) {
                cancel(ctx)
                return
            }
            try {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val i = Intent(ctx, AliveReceiver::class.java).setAction(ACTION)
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    0,
                    i,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + INTERVAL_MS, pi)
                Log.i(TAG, "keepalive alarm scheduled")
            } catch (e: Exception) {
                Log.e(TAG, "alarm schedule failed: $e")
            }
        }

        @JvmStatic
        fun cancel(ctx: Context) {
            try {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val cur = PendingIntent.getBroadcast(
                    ctx,
                    0,
                    Intent(ctx, AliveReceiver::class.java).setAction(ACTION),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
                if (cur != null) {
                    am.cancel(cur)
                    cur.cancel()
                }
                val legacy = PendingIntent.getBroadcast(
                    ctx,
                    LEGACY_REQ_CODE,
                    Intent(ctx, AliveReceiver::class.java).setAction(LEGACY_ACTION),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
                if (legacy != null) {
                    am.cancel(legacy)
                    legacy.cancel()
                }
                Log.i(TAG, "keepalive alarm cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "alarm cancel failed: $e")
            }
        }
    }
}
