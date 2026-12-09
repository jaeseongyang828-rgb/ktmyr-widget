package io.github.jaeseongyang828.ktmyrwidget.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import io.github.jaeseongyang828.ktmyrwidget.data.SyncStatus

/**
 * WorkManager가 실행하는 백그라운드 조회 작업. 앱 화면이 없어도, 앱 프로세스가 죽어 있어도 시스템이 띄워서 실행한다.
 * 위젯 버튼(일회성)과 자동 갱신(주기, RefreshScheduler)이 같은 작업을 쓴다.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as KtmyrApp).container
        val sync = container.usageSync
        val fromBackground = inputData.getBoolean(KEY_FROM_BACKGROUND, false)
        // 위젯의 ↻ 로 고른 회선들만 새로고침할 때는 그 목록이 함께 온다 (v1.3.0)
        val targets = inputData.getStringArray(KEY_TARGET_PHONES)?.toSet().orEmpty()
        val status = if (targets.isEmpty()) {
            sync.refresh(fromBackground = fromBackground)
        } else {
            sync.refreshLines(targets)
        }
        // 자동 갱신에 얹어 하루 한 번 새 버전을 확인한다 (실패해도 갱신 결과와 상관없다)
        if (fromBackground) container.updates.checkIfDue()
        return when (status) {
            // 네트워크 오류는 잠시 뒤 두 번까지 다시 시도 (WorkManager가 간격을 늘려 가며 재실행)
            SyncStatus.ERROR -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
            else -> Result.success()
        }
    }

    companion object {
        /** 자동 갱신에서 실행됐는지. 사용자가 보고 있지 않을 때만 재로그인 알림을 보낸다. */
        const val KEY_FROM_BACKGROUND = "from_background"

        /** 위젯의 ↻ 로 새로고침할 회선 번호들 (v1.3.0). 없으면 전체를 새로고침한다 */
        const val KEY_TARGET_PHONES = "target_phones"

        private const val UNIQUE_REFRESH_NOW = "usage-refresh-now"
        private const val MAX_RETRIES = 2

        /**
         * 지금 한 번 조회.
         *
         * v1.2.3: 이미 예약·실행 중인 조회가 있어도 이 요청을 그 뒤에 붙인다 (APPEND_OR_REPLACE).
         * 예전에는 KEEP이라 요청이 그냥 버려졌는데, 위젯을 방금 놓아 조회가 걸린 직후에 새로고침을 누르면
         * "갱신 중" 표시만 걸리고 실제 조회는 하지 않아, 그 표시가 2분 안전 시간이 지날 때까지 남았다.
         * 조회는 UsageSync의 mutex가 한 번에 하나씩만 돌리므로 붙여 두면 차례로 실행된다.
         * 버튼 연타는 3초 제한(RefreshPolicy)이 막는다.
         *
         * @param targetPhones 위젯의 ↻ 로 새로고침할 회선들 (v1.3.0). 비어 있으면 전체를 새로고침한다
         */
        fun enqueueNow(context: Context, targetPhones: Set<String>? = null) {
            val builder = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
            if (!targetPhones.isNullOrEmpty()) {
                builder.setInputData(workDataOf(KEY_TARGET_PHONES to targetPhones.toTypedArray()))
            }
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_REFRESH_NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, builder.build())
        }
    }
}
