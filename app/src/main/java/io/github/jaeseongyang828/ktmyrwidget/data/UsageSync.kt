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
import io.github.jaeseongyang828.ktmyrwidget.work.SessionKeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * 백그라운드 갱신에서 로그인이 처음 만료됐을 때만 알린다.
 * 사용자가 앱·위젯을 보고 있을 때(fromBackground=false)는 화면에 이미 "로그인 필요"가 보이므로 보내지 않고,
 * 이미 만료 상태였다면 같은 알림을 반복하지 않는다.
 */
internal fun shouldNotifyNeedLogin(previous: SyncStatus, current: SyncStatus, fromBackground: Boolean) =
    fromBackground && current == SyncStatus.NEED_LOGIN && previous != SyncStatus.NEED_LOGIN

/** 위젯을 눌러 앱을 열 때 그 위젯의 회선으로 화면을 바꾼 결과 (v1.2.2) */
enum class WidgetLineOpen {
    /** 받아 둔 사용량으로 바로 바꿨다 (조회하지 않았다) */
    CACHED,

    /** 받아 둔 값이 없어 그 회선의 사용량을 조회하며 바꿨다 */
    FETCHED,

    /** 회선 목록에 그 번호가 없어 바꾸지 못했다 */
    NOT_FOUND,
}

/**
 * "조회 → 저장 → 위젯 다시 그리기"와 로그인 유지를 맡는 곳.
 * 앱 화면의 새로고침, 위젯 버튼, 자동 갱신(주기 작업), 안전망 알람이 모두 여기를 거친다.
 * 결과에 따라 자동 갱신과 로그인 유지 알람을 등록·취소하고, 필요하면 재로그인 알림을 보낸다.
 *
 * v1.4.0: 마이알뜰폰 세션이 저절로 풀리지 않게, 조회 전에 마지막 연장에서 15분이 지났으면 먼저
 * 세션을 확인·연장하고([SessionPolicy]), 조용할 때를 대비해 20~25분 간격의 안전망 알람을 맞춘다.
 */
class UsageSync(
    private val context: Context,
    private val repository: UsageRepository,
    private val store: UsageStore,
    private val settings: SettingsStore,
    private val scheduler: RefreshScheduler,
    private val keepAlive: SessionKeepAlive,
    private val notifier: Notifier,
    private val refreshLog: RefreshLog,
) {
    // 화면과 위젯 버튼이 동시에 눌려도 조회는 한 번에 하나씩
    private val mutex = Mutex()

    // 위젯에 지정된 다른 회선들을 이어서 조회하는 일 (v1.2.0)
    private val widgetLineSync = WidgetLineSync()

    /** @param fromBackground 자동 갱신(주기 작업)에서 불렸는지 */
    suspend fun refresh(fromBackground: Boolean = false): SyncStatus = mutex.withLock { refreshLocked(fromBackground) }

    /**
     * 화면에서 다른 회선을 골랐을 때. 고른 회선의 사용량을 바로 가져와서 저장하고 위젯도 다시 그린다.
     * 새로고침 제한(RefreshPolicy)은 두지 않는다: 회선을 바꾸면 새 값이 바로 보여야 한다.
     * 조회에 실패하면 고른 회선을 저장하지 않는다 (보고 있던 회선의 값을 그대로 둔다).
     *
     * v1.0.9: 회선 구분값이 비어 있는 줄(회선 목록을 요금제 JSON으로만 채운 경우)을 누르면
     * 무엇으로 바꿀지 알 수 없어 회선 변경 요청을 보내지 않는다. 대신 목록을 다시 읽어,
     * 이번에 회선 구분값이 있는 목록을 받아 오는지 확인한다. 비어 있는 값으로 "이미 보고 있는
     * 회선"과 같다고 판단해 아무것도 하지 않던 것이 v1.0.8의 증상이었다.
     */
    suspend fun selectLine(seq: String): SyncStatus = mutex.withLock {
        val stored = store.state.first()
        val target = seq.trim()
        // 화면에 보이던 목록에서 이 seq의 번호를 찾아 둔다. seq는 세션이 바뀌면 달라질 수 있어
        // (v1.1.2) 조회할 때 번호로 다시 찾는다. 번호가 없으면 예전처럼 seq로 고른다
        val targetPhone = if (target.isEmpty()) null else stored.lines.firstOrNull { it.seq == target }?.phoneMasked
        // 이미 그 회선의 사용량을 성공적으로 보고 있으면 다시 묻지 않는다.
        // (조회가 실패한 상태·마지막 값이 없는 상태에서는 눌렀을 때 다시 시도해야 하므로 이 조건에 걸리지 않는다)
        if (target.isNotEmpty() && stored.selectedSeq == target && stored.status == SyncStatus.OK && stored.snapshot != null) {
            return@withLock stored.status
        }
        val started = System.currentTimeMillis()
        // 회선을 바꾸는 조회는 앱·위젯 모두의 값이 바뀌므로 모든 위젯이 "갱신 중"을 보여 준다
        store.update { it.copy(refreshingSince = started, refreshingLines = emptySet()) }
        updateWidgets()
        try {
            refreshLocked(
                fromBackground = false,
                requestedSeq = target.takeIf { it.isNotEmpty() },
                requestedPhone = targetPhone,
                switching = true,
            )
        } finally {
            // refreshLocked는 대부분의 오류를 상태로 남기지만, 취소나 예상 못 한 예외로 빠져나가면
            // "갱신 중" 표시가 남아 화면·위젯이 로딩에서 멈춘다.
            // 다른 작업이 새로 건 "갱신 중"을 지우지 않도록, 내가 건 표시일 때만 지운다
            withContext(NonCancellable) {
                runCatching {
                    store.update { state ->
                        val cleared = RefreshPolicy.clearRefreshing(state.refreshingSince, started)
                        if (cleared == state.refreshingSince) {
                            state
                        } else {
                            state.copy(refreshingSince = cleared, refreshingLines = emptySet())
                        }
                    }
                }.onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
            }
        }
    }

    /**
     * 홈 화면 위젯을 눌러 앱을 열 때, 그 위젯에 지정된 회선으로 앱 화면을 바로 바꿔 연다 (v1.2.2).
     *
     * 그 회선의 사용량을 이미 받아 두었으면 네트워크를 기다리지 않고 그 값으로 바로 바꾼다.
     * 받아 둔 값이 없으면 그 회선의 사용량을 바로 조회한다([selectLine]).
     */
    suspend fun openWidgetLine(phone: String): WidgetLineOpen {
        val key = normalizePhoneMasked(phone) ?: return WidgetLineOpen.NOT_FOUND
        if (applyCachedLine(key)) {
            // 진행 중인 조회는 시작할 때의 회선으로 결과를 저장하므로, 그것이 끝난 뒤에 한 번 더 반영한다.
            // (조회는 락을 잡고 있으므로 락을 얻은 시점에는 그 조회가 이미 끝나 있다)
            mutex.withLock { applyCachedLine(key) }
            updateWidgets()
            return WidgetLineOpen.CACHED
        }
        // 아직 그 회선의 사용량을 받은 적이 없다: 그 회선을 바로 조회한다
        val line = store.state.first().lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == key }
            ?: return WidgetLineOpen.NOT_FOUND
        selectLine(line.seq)
        return WidgetLineOpen.FETCHED
    }

    /** 받아 둔 그 회선의 사용량으로 화면 상태를 바꾼다. 받아 둔 값이 없으면 아무것도 하지 않고 false */
    private suspend fun applyCachedLine(key: String): Boolean {
        if (store.state.first().showingLine(key) == null) return false
        store.update { current -> current.showingLine(key) ?: current }
        return true
    }

    /**
     * 조회 한 번을 "갱신 중" 표시 정리까지 책임지고 끝낸다 (v1.2.1).
     *
     * 위젯 회선을 이어서 받는 동안 오류가 나거나 화면이 닫혀 취소돼도, 위젯이 계속 "갱신 중"에 머물지 않도록
     * 어떤 경로로 끝나든 표시를 지우고 위젯을 다시 그린다.
     */
    private suspend fun refreshLocked(
        fromBackground: Boolean,
        requestedSeq: String? = null,
        requestedPhone: String? = null,
        switching: Boolean = false,
    ): SyncStatus {
        // 이 조회를 시작할 때의 표시 시각. 내가 건 표시일 때만 지운다 (다른 작업이 새로 건 표시를 지우지 않게)
        val startedRefreshing = store.state.first().refreshingSince
        try {
            return refreshState(fromBackground, requestedSeq, requestedPhone, switching, startedRefreshing)
        } finally {
            withContext(NonCancellable) {
                runCatching {
                    store.update { state ->
                        val cleared = RefreshPolicy.clearRefreshing(state.refreshingSince, startedRefreshing)
                        // 전체를 새로고침하는 조회라 "갱신 중" 회선 제한도 함께 푼다
                        if (cleared == state.refreshingSince) {
                            state
                        } else {
                            state.copy(refreshingSince = cleared, refreshingLines = emptySet())
                        }
                    }
                }.onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
                // 회선 하나가 받아질 때마다 그리지만, 실패·취소로 끝난 경우에도 이번 상태를 반영해 둔다
                updateWidgets()
            }
        }
    }

    /**
     * @param requestedSeq 회선을 바꾸려고 고른 seq. 있으면 저장된 선택 대신 이것을 조회하고, 성공해야 저장한다
     * @param requestedPhone 같은 회선의 마스킹 번호. seq가 세션마다 달라질 수 있어서(v1.1.2),
     *   번호가 있으면 목록에서 그 번호의 줄을 먼저 찾는다
     * @param switching 화면에서 회선을 눌러 시작한 조회인지. 회선 구분값을 끝내 알아내지 못해 바꾸지 못했으면
     *   아무 일도 없었던 것처럼 넘기지 않고 이유를 남긴다 (v1.0.9까지는 그대로 조용히 다시 읽기만 했다)
     */
    private suspend fun refreshState(
        fromBackground: Boolean,
        requestedSeq: String? = null,
        requestedPhone: String? = null,
        switching: Boolean = false,
        /** 이 조회를 시작할 때 이미 걸려 있던 "갱신 중" 시각. 내가 건 표시일 때만 지운다 */
        startedRefreshing: Long? = null,
    ): SyncStatus {
        if (settings.demoMode()) return demoRefresh(startedRefreshing)
        val stored = store.state.first()
        val previous = stored.status
        // 보던 회선의 번호. 자동 새로고침에서도 저장된 seq가 세션 변경으로 다른 회선을 가리키지 않게 번호로 찾는다
        val storedPhone = stored.lines.firstOrNull { it.seq == stored.selectedSeq && it.seq.isNotBlank() }?.phoneMasked
        val wantPhone = requestedPhone ?: storedPhone
        val wantSeq = requestedSeq ?: stored.selectedSeq
        val status = try {
            // v1.4.0: 마지막 연장에서 15분이 지났으면 사용량을 받기 전에 세션을 먼저 이어 둔다.
            // (네트워크 오류는 뒤이은 조회 결과에 맡기고, 세션이 끝났으면 그대로 NeedLogin으로 알린다)
            extendSessionIfDue()
            // 사이트가 응답하지 않거나 응답이 늦어도 화면이 로딩에서 멈추지 않도록 조회 전체에 시간 제한을 둔다
            var fetch = withTimeout(FETCH_TIMEOUT_MILLIS) {
                // v1.4.4: 대표번호 표시는 마이페이지 홈에서 옛 번호로 남아 있으므로, 회선 관리 화면에서 읽은
                // 실시간 대표번호로 바로잡은 회선 목록을 받는다. 그래야 통신사에서 대표번호를 바꿔도
                // 새로고침만으로 따라간다 (v1.4.2의 따라가기는 홈의 옛 표시 때문에 실제로는 거의 동작하지 않았다)
                repository.fetchUsage(wantSeq, selectedPhone = wantPhone, livePrimary = true)
            }
            // v1.4.2: 사용자가 회선을 직접 고른 것이 아닌 조회에서, 통신사가 대표회선을 바꾼 것이 보이면
            // 예전에 보던 회선에 머물지 않고 새 대표회선의 사용량을 받아 온다. 회선 인증이 끝나지 않은
            // 대표회선은 사이트가 사용량을 보여 주지 않으므로 따라가지 않는다
            val followTarget = if (switching) null else primaryFollowTarget(stored.lastPrimaryKey, fetch.lines)
            if (followTarget?.authenticated == true) {
                fetchPrimary(followTarget)?.let { fetch = it }
            }
            // 고른 회선이 실제로 이번 조회의 회선이 되었는지. 번호를 알면 번호로, 모르면 seq로 본다
            val applied = if (fetch.seq.isBlank()) {
                false
            } else if (!wantPhone.isNullOrBlank()) {
                fetch.lines.firstOrNull { it.seq == fetch.seq }?.phoneMasked == wantPhone
            } else {
                fetch.seq == wantSeq
            }
            if (switching && (requestedSeq == null || !applied)) {
                // 회선을 바꾸려고 눌렀는데 조회 결과가 그 회선이 아니다.
                // 회선 구분값을 끝내 알아내지 못했거나(목록에 seq가 없음), 고른 회선이 목록에서 사라졌거나,
                // 회선 인증 전이라 사이트가 다른 회선을 보여 준 경우다. 지난 값은 그대로 두고 이유를 남긴다
                val reason = if (requestedSeq == null || fetch.seq.isBlank()) {
                    // 어느 화면에서 회선 구분값을 얻었는지 짧게 붙인다 (다음에 또 실패했을 때 원인을 좁히려고)
                    ErrorText.switchUnknownLine(fetch.lineDiagnostics)
                } else {
                    ErrorText.SWITCH_NOT_APPLIED
                }
                // 회선 목록은 새로 저장해 둔다 (다음에 바로 고를 수 있게)
                // 이번 응답에 통신사 이름이 비어 있으면 알고 있던 이름을 남긴다 (v1.3.2)
                store.update {
                    it.copy(
                        lines = fetch.lines.keepingPartnerNames(it.lines),
                        status = SyncStatus.ERROR,
                        errorMessage = reason,
                        refreshingSince = RefreshPolicy.clearRefreshing(it.refreshingSince, startedRefreshing),
                    )
                }
                SyncStatus.ERROR
            } else {
                store.update { state ->
                    // 회선 목록에서 사라졌고 위젯에도 지정되지 않은 회선의 예전 사용량은 지운다
                    // (개인정보인 번호·요금제가 끝없이 쌓이지 않게)
                    val keep = fetch.lines.mapNotNull { normalizePhoneMasked(it.phoneMasked) }.toSet() +
                        state.widgetLines.values.mapNotNull(::normalizePhoneMasked) +
                        state.widgetRefreshLines.values.flatten().mapNotNull(::normalizePhoneMasked)
                    // v1.3.2: 이번 응답에 통신사 이름(사업자 로고 alt)이 비어 있으면, 지금까지 알고 있던
                    // 이름을 지우지 않는다. 지우면 위젯 제목이 통신사에서 요금제 이름으로 바뀐다
                    val lines = fetch.lines.keepingPartnerNames(state.lines)
                    // v1.4.5: 사이트가 이번 응답에서 통신사 이름을 주지 않아도 마지막으로 안 이름을 그대로 쓴다
                    val mainSnapshot = fetch.snapshot.keepingPartnerName(state.knownPartnerName(fetch.snapshot.phoneMasked))
                    val mainKey = normalizePhoneMasked(mainSnapshot.phoneMasked)
                    state.copy(
                        snapshot = mainSnapshot,
                        // 회선 목록과 지금 보고 있는 회선도 함께 저장한다 (다음 조회와 화면의 회선 선택에 쓴다)
                        lines = lines,
                        // 회선 구분값을 이번에 알아내지 못했으면(회선 목록을 못 찾은 조회) 이전에 고른 회선을 지우지 않는다.
                        // 지우면 다음 조회에 사용자가 고른 회선이 첫 회선으로 되돌아간다
                        selectedSeq = fetch.seq.takeIf { it.isNotBlank() } ?: state.selectedSeq,
                        // v1.4.2: 이번 응답의 대표회선을 기억해 둔다. 다음 조회에서 이 값과 달라지면 대표회선이 바뀐 것이다
                        // (따라가지 못한 경우에도 이번 응답의 값을 남겨, 같은 전환을 매번 다시 시도하지 않는다)
                        lastPrimaryKey = nextPrimaryKey(state.lastPrimaryKey, lines),
                        // v1.4.5: 앱에서 보는 회선의 값도 lineSnapshots에 남긴다. 그래야 그 회선을 보여 주는 위젯과
                        // 통신사 이름 기억이 같은 곳에서 유지되고, 다른 회선을 보다 돌아와도 이름이 비지 않는다
                        lineSnapshots = state.lineSnapshots
                            .filterKeys { normalizePhoneMasked(it) in keep }
                            .let { kept -> if (mainKey != null && mainKey in keep) kept + (mainKey to mainSnapshot) else kept },
                        status = SyncStatus.OK,
                        errorMessage = null,
                        refreshingSince = RefreshPolicy.clearRefreshing(state.refreshingSince, startedRefreshing),
                    // v1.4.5: 이번에 확인된 통신사 이름을 knownPartnerNames에 쌓는다
                    ).withKnownPartnerNamesFrom(lines, listOf(mainSnapshot))
                }
                // v1.2.0: 홈 화면의 위젯마다 지정한 다른 회선들도 이어서 받아 회선별로 남긴다.
                // snapshot과 selectedSeq는 방금 저장한, 사용자가 앱에서 고른 회선 값 그대로 둔다.
                // (다른 회선을 받으면서 사이트 세션의 회선은 마지막에 받은 것으로 바뀌지만, 다음 조회는
                //  번호로 그 회선을 다시 고르므로 앱이 보는 회선은 바뀌지 않는다)
                // v1.2.1: 위젯 회선 조회가 실패해도 앱 선택 회선은 이미 성공했으므로 조회 결과를 오류로 바꾸지 않는다
                try {
                    syncWidgetLines(fetch.snapshot)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "widget lines sync failed", e)
                }
                SyncStatus.OK
            }
        } catch (e: KtmyrException.NeedLogin) {
            // 세션 만료: 마지막 값은 남겨 두고 상태만 바꾼다
            store.update {
                it.copy(
                    status = SyncStatus.NEED_LOGIN,
                    errorMessage = null,
                    refreshingSince = RefreshPolicy.clearRefreshing(it.refreshingSince, startedRefreshing),
                )
            }
            SyncStatus.NEED_LOGIN
        } catch (e: TimeoutCancellationException) {
            // 25초 안에 끝나지 않았다. 로딩을 끝내고 사람이 읽을 수 있는 오류로 남긴다
            Log.w(TAG, "refresh timed out after ${FETCH_TIMEOUT_MILLIS}ms", e)
            store.update {
                it.copy(
                    status = SyncStatus.ERROR,
                    errorMessage = ErrorText.TIMEOUT,
                    refreshingSince = RefreshPolicy.clearRefreshing(it.refreshingSince, startedRefreshing),
                )
            }
            SyncStatus.ERROR
        } catch (e: CancellationException) {
            // 화면이 사라지는 등 진짜 취소는 오류로 바꾸지 않고 그대로 알린다
            throw e
        } catch (e: Exception) {
            // IOException뿐 아니라 서버 오류·응답 형식 오류·예상 못 한 오류까지 모두 상태로 남긴다.
            // 여기서 빠져나가면 화면은 "갱신 중"인 채로 영원히 로딩에 머물게 된다.
            Log.w(TAG, "refresh failed", e)
            store.update {
                it.copy(
                    status = SyncStatus.ERROR,
                    errorMessage = ErrorText.of(e, isOnline()),
                    refreshingSince = RefreshPolicy.clearRefreshing(it.refreshingSince, startedRefreshing),
                )
            }
            SyncStatus.ERROR
        }
        Log.i(TAG, "refresh: $status (background=$fromBackground, previous=$previous)")
        refreshLog.append("${if (fromBackground) "background" else "foreground"} $status")

        // 위젯 다시 그리기는 refreshLocked의 finally가 모든 경로에서 한다 (v1.2.1)
        when (status) {
            SyncStatus.OK -> {
                notifier.cancelNeedLogin()
                // 조회가 됐다는 것은 세션이 살아 있다는 뜻이다: 마지막 연장 시각을 지금으로 두고 알람을 다시 맞춘다
                onSessionExtended()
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
     * 통신사에서 바뀐 새 대표회선의 사용량을 받아 온다 (v1.4.2).
     *
     * 받아 온 값이 다른 회선의 것이면(사이트가 회선을 바꾸지 않았거나 인증 전이라 다른 회선을 보여 줬으면)
     * null을 돌려준다: 호출한 쪽은 먼저 받아 온 값을 그대로 쓴다.
     * 로그인 만료는 그대로 알리고, 그 밖의 오류·시간 초과는 이번 조회를 실패로 만들지 않고 삼킨다.
     * (이미 받아 둔 사용량은 화면에 남고, 다음 새로고침에서 대표회선을 다시 조회한다)
     */
    private suspend fun fetchPrimary(target: UsageLine): UsageFetch? {
        val phone = normalizePhoneMasked(target.phoneMasked)
        return try {
            val next = withTimeout(FETCH_TIMEOUT_MILLIS) {
                repository.fetchUsage(target.seq.takeIf { it.isNotBlank() }, selectedPhone = phone, livePrimary = true)
            }
            val shown = normalizePhoneMasked(next.snapshot.phoneMasked)
            if (phone == null || shown == null || shown == phone) next else null
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "primary line fetch timed out", e)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "primary line fetch failed", e)
            null
        }
    }

    /**
     * 위젯에 지정된 다른 회선들의 사용량을 이어서 받아 lineSnapshots에 남긴다 (v1.2.0).
     * 회선을 하나도 지정하지 않았으면 아무것도 하지 않는다 (대부분의 사용자는 여기서 끝난다).
     *
     * v1.2.1: 회선마다 [UsageRepository.fetchUsage]를 통째로 다시 부르면 회선 하나에 5~15초가 걸렸다.
     * 지금은 회선 변경과 사용량만 부르는 [UsageRepository.fetchUsageFast]로 받아 5회선도 몇 초에 끝나고,
     * 회선 하나가 받아질 때마다 위젯을 다시 그려 그 위젯이 바로 새 수치로 바뀐다.
     *
     * @param mainSnapshot 방금 받은 앱 선택 회선의 사용량. 이 회선은 이미 받았으므로 다시 묻지 않는다
     */
    private suspend fun syncWidgetLines(mainSnapshot: UsageSnapshot) {
        val state = store.state.first()
        if (state.widgetLines.isEmpty()) return
        val mainPhone = normalizePhoneMasked(mainSnapshot.phoneMasked)
            ?: normalizePhoneMasked(state.activeLine?.phoneMasked)
        val pending = pendingPhones(state, mainPhone)
        if (pending.isEmpty()) return
        // 위젯 회선의 사업자 이름을 회선마다 다시 찾지 않는다. 모르는 것만 "내 회선 정보" 화면 한 번으로 채운다
        val partnerNames = widgetLinePartnerNames(state, pending)
        // 사이트가 회선 변경 응답만으로 세션의 조회 회선을 바꾸는지 첫 회선에서 한 번 확인한다 (v1.2.1).
        // 확인한 뒤에는 회선마다 서버로 가는 요청이 "회선 변경 + 사용량" 두 번으로 끝난다.
        // (바뀌지 않았다면 사이트의 location.reload()처럼 마이페이지를 한 번 더 열고 다시 받는다)
        val fetcher = WidgetLineFetcher(repository, partnerNames)
        val refreshed = widgetLineSync.sync(
            state = state,
            mainPhone = mainPhone,
            fetch = { line, phone ->
                UsageFetch(snapshot = fetcher.fetch(line, phone), lines = state.lines, seq = line?.seq ?: "")
            },
            onSnapshot = { phone, snapshot ->
                // 회선 하나가 성공할 때마다 바로 저장한다: 뒤 회선에서 실패해도 이미 받은 값은 남는다
                // (이번 응답에 통신사 이름이 비어 있으면 알고 있던 이름을 남긴다 — v1.3.2)
                store.update {
                    it.copy(
                        lineSnapshots = it.lineSnapshots +
                            (phone to snapshot.keepingPartnerName(it.knownPartnerName(phone))),
                    )
                }
                // 그 위젯이 바로 새 수치로 바뀌게 한다 (v1.2.1: 다 받을 때까지 기다리지 않는다)
                updateWidgets()
            },
        )
        Log.i(TAG, "widget lines: $refreshed of ${pending.size} refreshed")
        if (refreshed > 0) refreshLog.append("widget lines +$refreshed")
        // 사이트가 이번에도 이름을 주지 않은 회선은 "내 회선 정보" 화면에서 채운다 (v1.3.2)
        fillPartnerNames(pending)
    }

    /**
     * 통신사 이름이 비어 있는 회선의 이름을 "내 회선 정보" 화면에서 찾아 채운다 (v1.3.2).
     *
     * 회선 목록을 읽을 때 사업자 로고(alt)가 없으면 회선 줄에도, 받은 사용량에도 이름이 없다.
     * 그 상태로 저장하면 위젯 제목이 통신사 대신 요금제 이름으로 바뀌어, 어떤 회선의 위젯인지 알 수 없다.
     * 이미 이름을 아는 회선은 조회하지 않고, 이름을 찾은 뒤에는 회선 목록·회선별 사용량·앱 화면 값에 모두 채운다.
     */
    private suspend fun fillPartnerNames(phones: Collection<String>) {
        val state = store.state.first()
        val missing = phones.mapNotNull(::normalizePhoneMasked).distinct()
            .filter { state.knownPartnerName(it).isNullOrBlank() }
        if (missing.isEmpty()) return
        val looked = repository.partnerNames(missing)
        if (looked.isEmpty()) return
        store.update { current ->
            fun nameFor(phone: String?): String? =
                normalizePhoneMasked(phone)?.let { key -> looked[key]?.takeIf { it.isNotBlank() } }
            current.copy(
                lines = current.lines.map { line ->
                    nameFor(line.phoneMasked)?.let { line.copy(partnerName = it) } ?: line
                },
                lineSnapshots = current.lineSnapshots.mapValues { (key, snapshot) ->
                    snapshot.keepingPartnerName(nameFor(key))
                },
                snapshot = current.snapshot?.let { it.keepingPartnerName(nameFor(it.phoneMasked)) },
                // v1.4.5: 찾은 이름을 쌓아 둔다. 다음 응답이 이름을 주지 않아도 이 이름을 계속 쓴다
                knownPartnerNames = current.knownPartnerNames + looked,
            )
        }
        refreshLog.append("partner names +${looked.size}")
    }

    /**
     * 위젯 회선들의 사업자 이름. 회선 목록 → 이전에 받아 둔 스냅숏 순서로 찾고, 그래도 모르는 회선만
     * "내 회선 정보" 화면을 **한 번** 읽어 채운다 (v1.2.1). 사이트가 홈 카드의 로고를 JS로 그려서
     * OkHttp 응답에 이름이 없는 경우에만 이 화면을 부른다.
     */
    private suspend fun widgetLinePartnerNames(state: UsageState, phones: List<String>): Map<String, String> {
        val known = phones.associateWith { phone -> state.knownPartnerName(phone) }
        val missing = known.filterValues { it.isNullOrBlank() }.keys
        val looked = if (missing.isEmpty()) emptyMap() else repository.partnerNames(missing)
        return phones.mapNotNull { phone ->
            val name = known[phone]?.takeIf { it.isNotBlank() } ?: looked[phone]?.takeIf { it.isNotBlank() }
            name?.let { phone to it }
        }.toMap()
    }

    /**
     * 위젯의 ↻ 로 고른 회선들만 받아 [UsageState.lineSnapshots]에 남긴다 (v1.3.0).
     *
     * 앱에서 보던 회선이 그 안에 있으면 그 화면의 값(snapshot)도 바뀐다. 회선 하나가 받아질 때마다
     * 위젯을 다시 그려 그 회선을 보여 주는 위젯이 바로 새 수치로 바뀌게 한다.
     * 어떤 경로로 끝나든(취소·오류 포함) "갱신 중" 표시와 [UsageState.refreshingLines]를 지운다.
     */
    private suspend fun refreshWidgetLinesLocked(targetPhones: Set<String>, fromBackground: Boolean): SyncStatus {
        val targets = targetPhones.mapNotNull(::normalizePhoneMasked).toSet()
        if (targets.isEmpty()) return refreshLocked(fromBackground)
        val stored = store.state.first()
        val previous = stored.status
        // 이 조회를 시작할 때의 표시 시각. 내가 건 표시일 때만 지운다
        val startedRefreshing = stored.refreshingSince
        var status = SyncStatus.OK
        try {
            if (settings.demoMode()) {
                demoRefreshLines(targets)
            } else {
                val state = store.state.first()
                val partnerNames = widgetLinePartnerNames(state, targets.toList())
                val fetcher = WidgetLineFetcher(repository, partnerNames)
                var refreshed = 0
                var timedOut = false
                var lastError: Exception? = null
                var needLogin = false
                for (phone in targets) {
                    val line = state.lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == phone }
                    var snapshot: UsageSnapshot? = null
                    try {
                        snapshot = withTimeoutOrNull(WidgetLineSync.PER_LINE_TIMEOUT_MILLIS) {
                            fetcher.fetch(line, phone)
                        }
                        if (snapshot == null) timedOut = true
                    } catch (e: CancellationException) {
                        // 화면이 닫히는 등 진짜 취소는 그대로 알린다
                        throw e
                    } catch (e: KtmyrException.NeedLogin) {
                        needLogin = true
                        break
                    } catch (e: Exception) {
                        Log.w(TAG, "widget line refresh failed: $phone", e)
                        lastError = e
                        continue
                    }
                    // 사이트가 다른 회선을 보여 줬다면(회선 인증 전 등) 그 값을 이 회선 것으로 저장하지 않는다
                    val fetched = snapshot
                    if (fetched == null || normalizePhoneMasked(fetched.phoneMasked) != phone) continue
                    store.update { it.withRefreshedLines(mapOf(phone to fetched)) }
                    // 그 회선을 보여 주는 위젯이 바로 새 수치로 바뀌게 한다
                    updateWidgets()
                    refreshed++
                }
                // 사이트가 이번에도 이름을 주지 않은 회선은 "내 회선 정보" 화면에서 채운다 (v1.3.2)
                fillPartnerNames(targets)
                status = when {
                    needLogin -> {
                        store.update { it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null) }
                        SyncStatus.NEED_LOGIN
                    }
                    // 하나도 받지 못했으면 위젯들이 까닭을 보여 줄 수 있게 오류로 남긴다
                    refreshed == 0 -> {
                        val reason = when {
                            lastError != null -> ErrorText.of(lastError, isOnline())
                            timedOut -> ErrorText.TIMEOUT
                            else -> ErrorText.UNREACHABLE
                        }
                        store.update { it.copy(status = SyncStatus.ERROR, errorMessage = reason) }
                        SyncStatus.ERROR
                    }
                    // 고른 회선을 모두 받았으면 서버는 정상이다: 이전 오류 표시를 지운다
                    refreshed == targets.size -> {
                        store.update { it.copy(status = SyncStatus.OK, errorMessage = null) }
                        SyncStatus.OK
                    }
                    else -> SyncStatus.OK
                }
            }
        } finally {
            // refreshLocked와 같은 이유로 어떤 경로에서도 표시를 지운다. 다른 작업이 새로 건 표시는 건드리지 않는다
            withContext(NonCancellable) {
                runCatching {
                    store.update { state ->
                        val cleared = RefreshPolicy.clearRefreshing(state.refreshingSince, startedRefreshing)
                        val lines = state.refreshingLines - targets
                        if (cleared == state.refreshingSince && lines == state.refreshingLines) {
                            state
                        } else {
                            state.copy(refreshingSince = cleared, refreshingLines = lines)
                        }
                    }
                }.onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
                updateWidgets()
            }
        }
        Log.i(TAG, "widget refresh: $status (lines=${targets.size}, background=$fromBackground)")
        refreshLog.append("${if (fromBackground) "background" else "foreground"} widget $status")
        when (status) {
            SyncStatus.OK -> {
                notifier.cancelNeedLogin()
                // 위젯 ↻ 로 회선을 받았다는 것도 세션이 살아 있다는 뜻이다 (v1.4.0)
                onSessionExtended()
            }
            SyncStatus.NEED_LOGIN -> onSessionLost(notify = shouldNotifyNeedLogin(previous, status, fromBackground))
            else -> Unit
        }
        return status
    }

    /** 샘플 데이터 모드에서 위젯의 ↻ 를 누를 때: 고른 회선들에 가짜 사용량을 채운다 */
    private suspend fun demoRefreshLines(targets: Set<String>) {
        delay(DEMO_REFRESH_MILLIS)
        val sample = sampleSnapshot()
        store.update { state ->
            val extra = targets.associateWith { phone ->
                val line = state.lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == phone }
                sample.copy(
                    phoneMasked = line?.phoneMasked ?: phone,
                    partnerName = line?.partnerName ?: sample.partnerName,
                    planName = line?.planName ?: sample.planName,
                )
            }
            state.withRefreshedLines(extra)
        }
        refreshLog.append("demo widget OK")
        updateWidgets()
    }

    /**
     * 위젯·앱의 새로고침 버튼. 3초에 한 번만 받는다(RefreshPolicy).
     * 받으면 "갱신 중"으로 표시해서 위젯과 앱 화면에 같이 보이게 한다.
     *
     * @param viaWorker true(위젯): 조회를 백그라운드 작업에 맡긴다 (위젯 콜백은 오래 실행할 수 없다).
     *                  false(앱 화면): 여기서 바로 조회한다.
     * @return 요청을 받았는지 (3초 제한에 걸리면 false)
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
        store.update { it.copy(refreshingSince = now, lastRequestedAt = now, refreshingLines = emptySet()) }
        updateWidgets()
        if (viaWorker) RefreshWorker.enqueueNow(context) else refresh()
        return true
    }

    /**
     * 위젯의 ↻ 버튼 (v1.3.0). 그 위젯 설정에서 체크한 회선들만 새로고침한다.
     *
     * - 체크한 회선이 있으면(or 표시 회선이 있으면) 그 회선들만 조회한다. 다른 위젯이 보여 주는
     *   회선과 앱에서 보던 회선은 건드리지 않아, 회선이 여러 개일 때 위젯 하나를 눌러도 기다리는 시간이 짧다
     * - 새로고침할 회선을 정할 수 없으면(로그인 전·앱 회선 따라가기) 기존처럼 전체를 새로고침한다
     *
     * "갱신 중"은 그 회선을 보여 주는 위젯에만 표시한다 ([UsageState.refreshingLines]).
     * @return 요청을 받았는지 (3초 제한에 걸리면 false)
     */
    suspend fun requestWidgetRefresh(appWidgetId: Int?): Boolean {
        val state = store.state.first()
        val targets = state.refreshTargetsForWidget(appWidgetId)
        if (targets == null) return requestRefresh(viaWorker = true)
        val now = System.currentTimeMillis()
        if (!RefreshPolicy.canRequest(state.lastRequestedAt, now)) return false
        if (!isOnline()) {
            // 받아 올 수 없는 상태. 앱 화면까지 오류로 바꾸지 않고, 이 회선을 보여 주는 위젯만 다시 그린다
            val shown = state.displayedPhone()
            store.update {
                if (shown != null && shown in targets) {
                    it.copy(status = SyncStatus.ERROR, errorMessage = ErrorText.OFFLINE)
                } else {
                    it
                }
            }
            updateWidgets()
            return true
        }
        store.update { it.copy(refreshingSince = now, lastRequestedAt = now, refreshingLines = targets) }
        updateWidgets()
        RefreshWorker.enqueueNow(context, targets)
        return true
    }

    /**
     * 위젯의 ↻ 로 고른 회선들만 새로고침한다 (백그라운드 작업이 부른다).
     * 대상이 비어 있으면 전체 새로고침과 같다.
     */
    suspend fun refreshLines(targetPhones: Set<String>): SyncStatus = mutex.withLock {
        refreshWidgetLinesLocked(targetPhones, fromBackground = false)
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
        // 로그인이 끝났으면 안전망 알람도 더 울릴 이유가 없다 (다시 로그인하면 조회 성공에서 새로 맞춘다)
        settings.setSessionExtendedAt(0)
        keepAlive.cancel()
        if (notify) notifier.notifyNeedLogin()
        // 반드시 마지막에: 주기 작업 안에서 불렸다면 자기 자신이 취소되어 이후 코드가 중단된다
        scheduler.cancel()
    }

    /**
     * 마지막 연장에서 [SessionPolicy]의 간격이 지났으면 조회 전에 세션을 확인·연장한다 (v1.4.0).
     * 연장 요청이 세션 만료를 알리면 그대로 NeedLogin을 던져 조회를 로그인 필요로 끝낸다.
     * 네트워크 오류는 여기서 삼킨다: 뒤이은 사용량 조회가 같은 상황을 더 정확한 문구로 보여 준다.
     */
    private suspend fun extendSessionIfDue() {
        if (!SessionPolicy.shouldExtend(settings.sessionExtendedAt(), System.currentTimeMillis())) return
        try {
            repository.extendSession()
            onSessionExtended()
            refreshLog.append("extend OK")
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "extend failed: ${e.message}")
            refreshLog.append("extend ERROR ${e.javaClass.simpleName}")
        }
    }

    /** 세션이 살아 있음을 확인했다: 마지막 연장 시각을 지금으로 두고 안전망 알람을 20~25분 뒤로 다시 맞춘다 */
    private suspend fun onSessionExtended() {
        settings.setSessionExtendedAt(System.currentTimeMillis())
        keepAlive.arm(SessionPolicy.nextAlarmDelayMillis())
    }

    /**
     * 안전망 알람이 울렸을 때: 사용량은 받지 않고 로그인 세션만 확인·연장한다 (요청 1개).
     * 세션이 이미 끝났으면 "로그인 필요"로 바꾸고 알람을 취소한다.
     */
    suspend fun keepSessionAlive(): Unit = mutex.withLock {
        if (settings.demoMode()) return@withLock
        refreshLog.append("alarm fired")
        val previous = store.state.first().status
        if (previous == SyncStatus.NEED_LOGIN) {
            keepAlive.cancel()
            return@withLock
        }
        try {
            repository.extendSession()
            onSessionExtended()
            refreshLog.append("alarm extend OK")
        } catch (e: KtmyrException.NeedLogin) {
            refreshLog.append("alarm NEED_LOGIN")
            store.update { it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null) }
            updateWidgets()
            onSessionLost(notify = true)
        } catch (e: IOException) {
            // 절전 중에 통신이 막혔을 수 있다: 잠시 뒤 한 번 더 시도한다 (세션이 끝났을 시간이 지나면 멈춘다)
            refreshLog.append("alarm ERROR ${e.javaClass.simpleName}")
            val now = System.currentTimeMillis()
            if (SessionPolicy.shouldRetryAlarm(settings.sessionExtendedAt(), now)) {
                keepAlive.arm(SessionPolicy.ALARM_RETRY_MILLIS)
            }
        }
    }

    /** 알람 처리가 제한 시간을 넘겼을 때. 취소되면 아래 기록이 남지 않으므로 따로 남긴다. */
    suspend fun recordAlarmTimeout() = refreshLog.append("alarm TIMEOUT")

    /**
     * 앱 프로세스가 뜰 때 안전망 알람을 다시 맞춘다 (v1.4.0). 재부팅하면 알람이 사라지기 때문이다.
     * 로그인한 적이 없거나 이미 만료 상태면 맞추지 않는다.
     */
    suspend fun ensureKeepAliveArmed() {
        val extendedAt = settings.sessionExtendedAt()
        if (extendedAt == 0L || store.state.first().status == SyncStatus.NEED_LOGIN) return
        val dueIn = extendedAt + SessionPolicy.nextAlarmDelayMillis() - System.currentTimeMillis()
        keepAlive.arm(dueIn.coerceAtLeast(MIN_ALARM_DELAY_MILLIS))
    }

    /**
     * 샘플 데이터 모드의 새로고침: 서버에 묻지 않고 잠깐 기다린 뒤 가짜 데이터의 시각만 새로 바꾼다.
     * 위젯에 지정된 회선들에도 샘플 사용량을 채워, 시험용 모드에서도 위젯마다 다른 회선이 보이게 한다.
     */
    private suspend fun demoRefresh(startedRefreshing: Long? = null): SyncStatus {
        delay(DEMO_REFRESH_MILLIS)
        val sample = sampleSnapshot()
        store.update { state ->
            val main = normalizePhoneMasked(sample.phoneMasked)
            val extra = pendingPhones(state, main).associateWith { phone ->
                val line = state.lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == phone }
                sample.copy(
                    phoneMasked = line?.phoneMasked ?: phone,
                    partnerName = line?.partnerName ?: sample.partnerName,
                    planName = line?.planName ?: sample.planName,
                )
            }
            state.copy(
                snapshot = sample,
                lineSnapshots = state.lineSnapshots + extra,
                status = SyncStatus.OK,
                errorMessage = null,
                refreshingSince = RefreshPolicy.clearRefreshing(state.refreshingSince, startedRefreshing),
            )
        }
        refreshLog.append("demo OK")
        updateWidgets()
        return SyncStatus.OK
    }

    /** 테마 색처럼 사용량이 아닌 것이 바뀌었을 때도 홈 화면의 위젯을 다시 그린다. */
    suspend fun redrawWidgets() = updateWidgets()

    /**
     * 화면이 조회를 기다리다 그만둘 때(사용량을 받지 못한 채 너무 오래 걸릴 때).
     * "갱신 중" 표시를 지워 로딩 화면이 계속 돌지 않게 한다.
     * (락을 잡고 있는 다른 조회가 있으면 그 조회가 끝날 때 상태를 정한다)
     */
    suspend fun abandonRefresh() {
        runCatching { store.update { it.copy(refreshingSince = null, refreshingLines = emptySet()) } }
            .onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
    }

    private suspend fun updateWidgets() {
        runCatching { UsageWidget().updateAll(context) }
            .onFailure { Log.w(TAG, "widget update failed", it) }
    }

    private companion object {
        const val TAG = "KtmyrSync"
        const val DEMO_REFRESH_MILLIS = 1_200L
        /** 안전망 알람을 다시 맞출 때 최소 간격 (이미 지났으면 곧 한 번) */
        const val MIN_ALARM_DELAY_MILLIS = 60_000L
        /** 조회 한 번에 걸리는 최대 시간. 넘으면 오류로 끝내 로딩 화면이 멈추지 않게 한다 */
        const val FETCH_TIMEOUT_MILLIS = 25_000L
        // 위젯 회선을 여러 개 이어서 받는 시간은 WidgetLineSync의 회선당/전체 한도가 정한다
    }
}

/**
 * 위젯 회선 하나를 조회하는 곳 (v1.3.0). 전체 갱신이 위젯 회선들을 이어서 받을 때와
 * 위젯의 ↻ 로 고른 회선만 받을 때가 같은 규칙을 쓰도록 [UsageSync] 밖으로 꺼냈다.
 *
 * 사이트가 회선 변경 응답만으로 세션의 조회 회선을 바꾸는지 첫 회선에서 한 번 확인하고,
 * 바뀌지 않았다면 사이트의 location.reload()처럼 마이페이지를 한 번 더 열고 다시 받는다 (v1.2.1).
 */
internal class WidgetLineFetcher(
    private val repository: UsageRepository,
    private val partnerNames: Map<String, String>,
) {
    private var needReload = false
    private var switchChecked = false

    suspend fun fetch(line: UsageLine?, phone: String): UsageSnapshot {
        // 회선 목록에서 그 번호의 줄을 찾았다면 그 줄의 seq로 바로 회선을 바꾼다.
        // 목록에 없는 번호는 번호로 회선을 다시 찾는 기존 경로로 조회한다
        val target = line ?: UsageLine(seq = "", phoneMasked = phone)
        val checked = if (target.phoneMasked != null) target else target.copy(phoneMasked = phone)
        var snapshot = repository.fetchUsageFast(checked, partnerNames[phone], reloadAfterSelect = needReload)
        if (!switchChecked && checked.seq.isNotBlank()) {
            switchChecked = true
            val shown = repository.selectedSeqNow()
            if (shown != null && shown != checked.seq) {
                needReload = true
                snapshot = repository.fetchUsageFast(checked, partnerNames[phone], reloadAfterSelect = true)
            }
        }
        return snapshot
    }
}
