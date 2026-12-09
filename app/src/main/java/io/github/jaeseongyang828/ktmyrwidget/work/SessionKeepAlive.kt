package io.github.jaeseongyang828.ktmyrwidget.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 로그인 유지용 안전망 알람 (v1.4.0).
 *
 * WorkManager 작업(자동 갱신)은 폰이 절전 모드(Doze)에 들어가면 몇 시간씩 밀린다. 마이알뜰폰 세션은
 * 그보다 먼저 끊겨서, 아침에 위젯이 "로그인이 필요해요"로 바뀌어 있었다. 절전 중에도 울리는
 * setAndAllowWhileIdle 알람으로 20~25분마다 세션 활동을 남긴다. 정확한 시각을 보장하지 않는 대신
 * 특별한 권한이 필요 없고, 시스템이 앱당 약 9분에 1번으로 제한한다. 폰 전체의 절전을 깨지 않고
 * 이 앱만 잠깐 실행된다.
 *
 * 같은 PendingIntent로 다시 맞추면 이전 알람이 대체되므로, 연장할 때마다 뒤로 밀려서 평소에는
 * 울리지 않다가 정말 조용할 때만 울린다. 재부팅하면 알람이 사라지지만 앱 프로세스가 뜰 때
 * [io.github.jaeseongyang828.ktmyrwidget.data.UsageSync.ensureKeepAliveArmed]가 다시 맞춘다.
 */
class SessionKeepAlive(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    private fun pendingIntent() = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, KeepAliveReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun arm(delayMillis: Long) {
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMillis,
            pendingIntent(),
        )
        Log.i(TAG, "keep-alive alarm armed: in ${delayMillis / 60_000} min")
    }

    fun cancel() {
        alarmManager.cancel(pendingIntent())
        Log.i(TAG, "keep-alive alarm cancelled")
    }

    private companion object {
        const val TAG = "KtmyrSync"
    }
}

/** 알람이 울리면 시스템이 부르는 수신기. 앱 안에서만 쓰므로 매니페스트에서 exported=false로 등록한다. */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 수신기는 원래 곧바로 끝나야 한다. goAsync는 네트워크 요청이 끝날 때까지 프로세스를 잠시 살려 둔다.
        val pending = goAsync()
        val sync = (context.applicationContext as KtmyrApp).container.usageSync
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val finished = withTimeoutOrNull(TIMEOUT_MS) { sync.keepSessionAlive() }
                if (finished == null) sync.recordAlarmTimeout()
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
