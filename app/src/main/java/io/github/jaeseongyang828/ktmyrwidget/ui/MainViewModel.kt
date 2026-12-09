package io.github.jaeseongyang828.ktmyrwidget.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import io.github.jaeseongyang828.ktmyrwidget.data.AppSettings
import io.github.jaeseongyang828.ktmyrwidget.data.ErrorText
import io.github.jaeseongyang828.ktmyrwidget.data.RefreshInterval
import io.github.jaeseongyang828.ktmyrwidget.data.RefreshPolicy
import io.github.jaeseongyang828.ktmyrwidget.data.SessionManager
import io.github.jaeseongyang828.ktmyrwidget.data.SettingsStore
import io.github.jaeseongyang828.ktmyrwidget.data.SyncStatus
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.data.UsageRepository
import io.github.jaeseongyang828.ktmyrwidget.data.UsageSnapshot
import io.github.jaeseongyang828.ktmyrwidget.data.UsageState
import io.github.jaeseongyang828.ktmyrwidget.data.UsageStore
import io.github.jaeseongyang828.ktmyrwidget.data.UsageSync
import io.github.jaeseongyang828.ktmyrwidget.data.WidgetLineOpen
import io.github.jaeseongyang828.ktmyrwidget.data.orderedLines
import io.github.jaeseongyang828.ktmyrwidget.update.UpdateManager
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 앱 화면이 보여 줄 수 있는 상태. 이 값 하나로 어떤 화면을 그릴지 정한다. */
sealed interface MainUiState {
    data object Loading : MainUiState
    data object NeedLogin : MainUiState
    data class Ready(
        val snapshot: UsageSnapshot,
        val refreshing: Boolean = false,
        /** 새로고침이 실패해도 이전 값은 계속 보여 주고, 오류만 따로 표시한다 */
        val error: String? = null,
        /** 마지막으로 새로고침을 직접 누른 시각. 3초 동안 버튼을 잠근다 */
        val lastRequestedAt: Long? = null,
        /** 이 계정의 회선 목록 (2개 이상이면 회선을 고를 수 있다) */
        val lines: List<UsageLine> = emptyList(),
        /** 마지막으로 성공한 조회에서 보고 있던 회선의 seq */
        val selectedSeq: String? = null,
    ) : MainUiState

    data class Failed(val message: String) : MainUiState
}

/**
 * 저장된 상태 + 지금 새로고침 중인지 → 화면 상태. 안드로이드에 의존하지 않아 단위 테스트할 수 있다.
 * 위젯 버튼으로 시작된 갱신(refreshingSince)도 앱 화면에 "갱신 중"으로 보인다.
 */
internal fun toUiState(stored: UsageState, refreshing: Boolean, now: Long = System.currentTimeMillis()): MainUiState {
    val snapshot = stored.snapshot
    val anyRefreshing = refreshing || RefreshPolicy.isRefreshing(stored.refreshingSince, now)
    return when {
        // 로그인 직후 첫 조회 중에는 로그인 화면 대신 로딩을 보여 준다
        stored.status == SyncStatus.NEED_LOGIN -> if (refreshing) MainUiState.Loading else MainUiState.NeedLogin
        snapshot != null -> MainUiState.Ready(
            snapshot = snapshot,
            refreshing = anyRefreshing,
            error = if (stored.status == SyncStatus.ERROR) stored.errorMessage else null,
            lastRequestedAt = stored.lastRequestedAt,
            // 사용자가 정한 순서대로 보여 준다 (v1.4.2). 저장된 순서가 없으면 서버가 준 순서 그대로
            lines = stored.orderedLines(),
            // 서버가 준 목록에 고른 회선이 아직 있으면 그것, 없으면 마지막 조회에 성공한 회선
            selectedSeq = stored.activeLine?.seq ?: stored.selectedSeq,
        )
        stored.status == SyncStatus.ERROR && !refreshing ->
            MainUiState.Failed(stored.errorMessage ?: ErrorText.UNREACHABLE)
        // 한 번도 조회한 적이 없으면 로그인 전이다 (설치 직후). 로그인 직후 첫 조회 중에만 로딩
        stored.status == SyncStatus.NEVER && !refreshing -> MainUiState.NeedLogin
        else -> MainUiState.Loading
    }
}

/**
 * 화면 상태를 들고 있는 객체. 화면 회전처럼 Activity가 다시 만들어져도 살아남아서,
 * 회전할 때마다 API를 다시 부르지 않는다.
 *
 * 사용량 값 자체는 UsageStore(DataStore)가 유일한 출처이고, 이 클래스는 그걸 화면 상태로 바꿔 보여 줄 뿐이다.
 * 그래서 위젯 버튼으로 갱신해도 앱 화면이 같이 바뀐다.
 */
class MainViewModel(
    private val sync: UsageSync,
    private val store: UsageStore,
    private val repository: UsageRepository,
    private val session: SessionManager,
    private val settingsStore: SettingsStore,
    private val scheduler: RefreshScheduler,
    /** 업데이트 확인·설치. 앱 전체에서 하나라서 화면이 다시 만들어져도 받는 중인 상태가 이어진다 */
    val updates: UpdateManager,
    /**
     * 홈 화면 위젯을 눌러 앱을 열었으면 그 위젯의 회선 번호 (v1.2.2).
     * 첫 조회부터 이 회선을 보도록 ViewModel을 만드는 시점에 받는다
     */
    private val openPhone: String? = null,
) : ViewModel() {

    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<MainUiState> = combine(store.state, refreshing, ::toUiState)
        // 화면이 구독하는 동안만 흐름을 유지 (화면 회전 같은 5초 미만의 끊김은 유지)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState.Loading)

    /** 저장소에서 읽기 전에는 null. 읽기 전 기본값(안내 미완료)으로 안내 화면이 잠깐 깜빡이는 것을 막는다. */
    val settings: StateFlow<AppSettings?> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setRefreshInterval(interval: RefreshInterval) {
        viewModelScope.launch {
            settingsStore.setRefreshInterval(interval)
            // 로그인된 상태에서만 주기 작업이 있어야 한다
            if (state.value is MainUiState.Ready) scheduler.ensureScheduled()
        }
    }

    /**
     * 빨주노초파남보+흰·검정에서 고른 앱 테마 색을 저장한다 (v1.4.1).
     * 앱 화면은 설정 흐름을 보고 있어서 바로 바뀌고, 앱 색을 따르는 위젯도 새 색으로 다시 그린다.
     * 자기 색을 따로 정한 위젯은 자기 색을 그대로 쓴다([UsageState.widgetAccent]).
     */
    fun setAccentColor(argb: Int) {
        viewModelScope.launch {
            settingsStore.setCustomColorArgb(argb)
            sync.redrawWidgets()
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsStore.setOnboardingCompleted() }
    }

    init {
        // 로그인한 적이 없으면 조회하지 않는다. 실패할 때까지 기다리느라 첫 화면이 몇 초씩 늦게 뜬다.
        // 위젯을 눌러 열었으면 첫 조회 전에 그 위젯의 회선으로 바꿔 둔다 (v1.2.2):
        // 그래야 조회가 그 회선으로 가서, 화면이 다른 회선으로 잠깐 바뀌었다가 돌아오지 않는다
        viewModelScope.launch {
            val opened = openPhone?.let { sync.openWidgetLine(it) }
            // 위젯 회선을 조회하며 바꿨으면 이미 새 값이 있다. 받아 둔 값으로 바로 바꿨거나
            // 바꾼 회선이 없으면, 로그인한 적이 있을 때 화면 값을 새로 받아 온다
            // (조회는 지금 고른 회선으로 가므로 위젯을 눌러 연 회선이 그대로 보인다)
            if (opened != WidgetLineOpen.FETCHED && store.state.first().status != SyncStatus.NEVER) refresh()
        }
        // 앱을 열 때도 하루가 지났으면 새 버전을 확인한다
        updates.checkIfDueInBackground()
    }

    fun refresh() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                // UsageSync 안에서도 조회 시간을 제한하지만, 앞선 조회가 락을 잡고 있어 기다리는 시간까지
                // 합치면 로딩이 길어질 수 있어 화면 쪽에도 마지막 안전장치를 둔다
                val done = withTimeoutOrNull(UI_REFRESH_TIMEOUT_MILLIS) { sync.refresh() }
                if (done == null) {
                    Log.w(TAG, "refresh: gave up after ${UI_REFRESH_TIMEOUT_MILLIS}ms")
                    // "갱신 중" 표시가 남아 로딩 화면이 계속 돌지 않게 한다
                    sync.abandonRefresh()
                }
            } finally {
                refreshing.value = false
            }
        }
    }

    /** 새로고침 버튼. 3초 제한은 UsageSync가 지킨다 (위젯 버튼과 같은 제한을 공유). */
    fun refreshFromButton() {
        if (refreshing.value) return
        viewModelScope.launch { sync.requestRefresh(viaWorker = false) }
    }

    /** 홈 화면에서 다른 회선을 골랐을 때. 그 회선의 사용량을 바로 가져와 화면과 위젯을 함께 바꾼다. */
    fun selectLine(seq: String) {
        viewModelScope.launch { sync.selectLine(seq) }
    }

    /**
     * 회선 목록을 끌어 바꾼 순서를 저장한다 (v1.4.2). [keys]는 화면에 보이는 위에서부터의 회선 키([lineKey])다.
     * 순서만 바뀌고 사용량 값은 그대로라서 다시 조회하지 않는다(앱 화면·위젯 설정이 바로 새 순서로 그려진다).
     * v1.4.3: 설정 화면도 같은 함수를 쓰고, 저장 방법은 [UsageStore.reorderLines]에 하나로 모았다
     */
    fun reorderLines(keys: List<String>) {
        viewModelScope.launch { store.reorderLines(keys) }
    }

    /**
     * 이미 떠 있는 앱을 위젯으로 다시 열었을 때(다른 위젯을 누른 경우), 그 위젯의 회선으로 바꾼다 (v1.2.2).
     * 받아 둔 사용량이 있으면 네트워크를 기다리지 않고 바로 바뀐다.
     */
    fun openWidgetLine(phone: String) {
        viewModelScope.launch { sync.openWidgetLine(phone) }
    }

    /** 로그인 화면이 "로그인이 끝났는지" 물어볼 때 쓴다. */
    suspend fun isLoggedIn(): Boolean = repository.isLoggedIn()

    fun onLoginCompleted() = refresh()

    fun logout() {
        viewModelScope.launch {
            session.logout()
            sync.markLoggedOut()
        }
    }

    companion object {
        private const val TAG = "KtmyrViewModel"

        /**
         * 화면이 로딩에 머물 수 있는 최대 시간 (조회 25초 + 위젯 회선을 이어서 받는 45초 + 앞선 조회를 기다리는 시간).
         * 위젯에 회선을 여러 개 지정하면 조회가 회선 수만큼 길어져서 v1.2.0에서 55초에서 늘렸고,
         * v1.2.1에서 위젯 회선 조회가 빨라져 여유가 생겼다
         */
        private const val UI_REFRESH_TIMEOUT_MILLIS = 95_000L

        /** ViewModel은 직접 생성하지 않고 이 팩토리를 통해 만든다 (수동 DI). */
        fun factory(openPhone: String? = null) = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as KtmyrApp).container
                MainViewModel(
                    sync = container.usageSync,
                    store = container.usageStore,
                    repository = container.usageRepository,
                    session = container.sessionManager,
                    settingsStore = container.settingsStore,
                    scheduler = container.refreshScheduler,
                    updates = container.updates,
                    openPhone = openPhone,
                )
            }
        }
    }
}
