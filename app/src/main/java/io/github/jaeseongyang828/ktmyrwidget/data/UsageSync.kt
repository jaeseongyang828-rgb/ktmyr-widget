package io.github.jaeseongyang828.ktmyrwidget.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.glance.appwidget.updateAll
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import io.github.jaeseongyang828.ktmyrwidget.widget.UsageWidget
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshScheduler
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * 백그라운드 갱신에서 로그인이 처음 만료됐을 때만 알린다.
 * 사용자가 앱·위젯을 보고 있을 때(fromBackground=false)는 화면에 이미 "로그인 필요"가 보이므로 보내지 않고,
 * 이미 만료 상태였다면 같은 알림을 반복하지 않는다.
 */
internal fun shouldNotifyNeedLogin(previous: SyncStatus, current: SyncStatus, fromBackground: Boolean) =
    fromBackground && current == SyncStatus.NEED_LOGIN && previous != SyncStatus.NEED_LOGIN

/**
 * "조회 → 저장 → 위젯 다시 그리기"를 맡는 곳.
 * 앱 화면의 새로고침, 위젯 버튼, 자동 갱신(주기 작업)이 모두 여기를 거친다.
 * 결과에 따라 자동 갱신을 등록·취소하고, 필요하면 재로그인 알림을 보낸다.
 */
class UsageSync(
    private val context: Context,
    private val repository: UsageRepository,
    private val store: UsageStore,
    private val settings: SettingsStore,
    private val scheduler: RefreshScheduler,
    private val notifier: Notifier,
    private val refreshLog: RefreshLog,
) {
    // 화면과 위젯 버튼이 동시에 눌려도 조회는 한 번에 하나씩
    private val mutex = Mutex()

    /** @param fromBackground 자동 갱신(주기 작업)에서 불렸는지 */
    suspend fun refresh(fromBackground: Boolean = false): SyncStatus = mutex.withLock { refreshLocked(fromBackground) }

    /**
     * 화면에서 다른 회선을 골랐을 때. 고른 회선의 사용량을 바로 가져와서 저장하고 위젯도 다시 그린다.
     * 1분 제한(RefreshPolicy)은 두지 않는다: 회선을 바꾸면 새 값이 바로 보여야 한다.
     * 조회에 실패하면 고른 회선을 저장하지 않는다 (보고 있던 회선의 값을 그대로 둔다).
     */
    suspend fun selectLine(seq: String): SyncStatus = mutex.withLock {
        val stored = store.state.first()
        if (stored.selectedSeq == seq && stored.status == SyncStatus.OK && stored.snapshot != null) {
            return@withLock stored.status
        }
        store.update { it.copy(refreshingSince = System.currentTimeMillis()) }
        updateWidgets()
        refreshLocked(fromBackground = false, requestedSeq = seq)
    }

    /** @param requestedSeq 회선을 바꾸려고 고른 seq. 있으면 저장된 선택 대신 이것을 조회하고, 성공해야 저장한다 */
    private suspend fun refreshLocked(fromBackground: Boolean, requestedSeq: String? = null): SyncStatus {
        if (settings.demoMode()) return demoRefresh()
        val stored = store.state.first()
        val previous = stored.status
        val status = try {
            val fetch = repository.fetchUsage(requestedSeq ?: stored.selectedSeq)
            store.update {
                it.copy(
                    snapshot = fetch.snapshot,
                    // 회선 목록과 지금 보고 있는 회선도 함께 저장한다 (다음 조회와 화면의 회선 선택에 쓴다)
                    lines = fetch.lines,
                    selectedSeq = fetch.seq,
                    status = SyncStatus.OK,
                    errorMessage = null,
                    refreshingSince = null,
                )
            }
            SyncStatus.OK
        } catch (e: KtmyrException.NeedLogin) {
            // 세션 만료: 마지막 값은 남겨 두고 상태만 바꾼다
            store.update { it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null, refreshingSince = null) }
            SyncStatus.NEED_LOGIN
        } catch (e: IOException) {
            Log.w(TAG, "refresh failed", e)
            store.update {
                it.copy(status = SyncStatus.ERROR, errorMessage = ErrorText.of(e, isOnline()), refreshingSince = null)
            }
            SyncStatus.ERROR
        }
        Log.i(TAG, "refresh: $status (background=$fromBackground, previous=$previous)")
        refreshLog.append("${if (fromBackground) "background" else "foreground"} $status")

        updateWidgets()
        when (status) {
            SyncStatus.OK -> {
                notifier.cancelNeedLogin()
                // 앱·위젯에서 조회에 성공하면 자동 갱신이 등록돼 있는지 확인한다.
                // 주기 작업 자신이 실행될 때는 건드리지 않는다.
                if (!fromBackground) scheduler.ensureScheduled()
            }
            SyncStatus.NEED_LOGIN -> onSessionLost(notify = shouldNotifyNeedLogin(previous, status, fromBackground))
            else -> Unit
        }
        return status
    }

    /**
     * 위젯·앱의 새로고침 버튼. 1분에 한 번만 받는다(RefreshPolicy).
     * 받으면 "갱신 중"으로 표시해서 위젯과 앱 화면에 같이 보이게 한다.
     *
     * @param viaWorker true(위젯): 조회를 백그라운드 작업에 맡긴다 (위젯 콜백은 오래 실행할 수 없다).
     *                  false(앱 화면): 여기서 바로 조회한다.
     * @return 요청을 받았는지 (1분 제한에 걸리면 false)
     */
    suspend fun requestRefresh(viaWorker: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!RefreshPolicy.canRequest(store.state.first().lastRequestedAt, now)) return false
        if (!isOnline()) {
            // 작업이 네트워크를 기다리는 동안 "갱신 중"이 계속 보이지 않도록 바로 실패로 표시한다
            store.update { it.copy(status = SyncStatus.ERROR, errorMessage = ErrorText.OFFLINE) }
            updateWidgets()
            return true
        }
        store.update { it.copy(refreshingSince = now, lastRequestedAt = now) }
        updateWidgets()
        if (viaWorker) RefreshWorker.enqueueNow(context) else refresh()
        return true
    }

    private fun isOnline(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** 로그아웃: 개인정보인 마지막 사용량도 지우고 "로그인 필요" 상태로 둔다. */
    suspend fun markLoggedOut() {
        notifier.cancelNeedLogin()
        store.update { UsageState(status = SyncStatus.NEED_LOGIN) }
        updateWidgets()
        onSessionLost(notify = false)
    }

    private suspend fun onSessionLost(notify: Boolean) {
        if (notify) notifier.notifyNeedLogin()
        // 반드시 마지막에: 주기 작업 안에서 불렸다면 자기 자신이 취소되어 이후 코드가 중단된다
        scheduler.cancel()
    }

    /** 샘플 데이터 모드의 새로고침: 서버에 묻지 않고 잠깐 기다린 뒤 가짜 데이터의 시각만 새로 바꾼다. */
    private suspend fun demoRefresh(): SyncStatus {
        delay(DEMO_REFRESH_MILLIS)
        store.update {
            it.copy(snapshot = sampleSnapshot(), status = SyncStatus.OK, errorMessage = null, refreshingSince = null)
        }
        refreshLog.append("demo OK")
        updateWidgets()
        return SyncStatus.OK
    }

    /** 테마 색처럼 사용량이 아닌 것이 바뀌었을 때도 홈 화면의 위젯을 다시 그린다. */
    suspend fun redrawWidgets() = updateWidgets()

    private suspend fun updateWidgets() {
        runCatching { UsageWidget().updateAll(context) }
            .onFailure { Log.w(TAG, "widget update failed", it) }
    }

    private companion object {
        const val TAG = "KtmyrSync"
        const val DEMO_REFRESH_MILLIS = 1_200L
    }
}
