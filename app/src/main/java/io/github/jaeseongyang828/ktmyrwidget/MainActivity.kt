package io.github.jaeseongyang828.ktmyrwidget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jaeseongyang828.ktmyrwidget.data.ThemeColor
import io.github.jaeseongyang828.ktmyrwidget.ui.MainUiState
import io.github.jaeseongyang828.ktmyrwidget.ui.MainViewModel
import io.github.jaeseongyang828.ktmyrwidget.ui.batteryExemptionIntent
import io.github.jaeseongyang828.ktmyrwidget.ui.canPostNotifications
import io.github.jaeseongyang828.ktmyrwidget.ui.isIgnoringBatteryOptimizations
import io.github.jaeseongyang828.ktmyrwidget.ui.notificationSettingsIntent
import io.github.jaeseongyang828.ktmyrwidget.ui.login.LoginActivity
import io.github.jaeseongyang828.ktmyrwidget.ui.login.LoginButtonScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.main.ErrorScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.main.LoadingScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.main.HomeScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.OnboardingScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.StepPosition
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.WelcomeScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.onboardingSteps
import io.github.jaeseongyang828.ktmyrwidget.ui.settings.SettingsScreen
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrWidgetTheme
import io.github.jaeseongyang828.ktmyrwidget.widget.SquareWidgetReceiver
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** 새 버전 알림을 눌러 열렸는지. 홈 → 설정으로 가서 업데이트 창을 띄운다 */
    private val openUpdate = mutableStateOf(false)

    /**
     * 위젯을 눌러 앱을 새로 열었을 때 그 위젯의 회선 (v1.2.2).
     * 화면을 만들기 전에 정해져 있어야 ViewModel의 첫 조회가 그 회선으로 간다
     */
    private var openPhone: String? = null

    /** 이미 떠 있는 앱을 다른 위젯으로 다시 연 경우의 회선. 한 번 처리하고 비운다 */
    private val widgetTapPhone = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            readOpenUpdate(intent)
            openPhone = WidgetOpen.phoneFrom(intent)
        }
        setContent {
            val viewModel: MainViewModel = viewModel(factory = remember { MainViewModel.factory(openPhone) })
            KtmyrRoot(
                openUpdate = openUpdate.value,
                onOpenUpdateHandled = { openUpdate.value = false },
                widgetTapPhone = widgetTapPhone.value,
                onWidgetTapHandled = { widgetTapPhone.value = null },
                viewModel = viewModel,
            )
        }
    }

    // 앱이 이미 떠 있을 때 알림·위젯을 누르면 새 화면을 만들지 않고 여기로 온다 (singleTop)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readOpenUpdate(intent)
        // 다른 위젯을 눌러 들어왔으면 그 위젯의 회선으로 화면을 바꾼다
        WidgetOpen.phoneFrom(intent)?.let { widgetTapPhone.value = it }
    }

    private fun readOpenUpdate(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATE, false) == true) openUpdate.value = true
    }

    companion object {
        const val EXTRA_OPEN_UPDATE = "open_update"
    }
}

/** 상태에 따라 로딩 / 로그인 / 첫 실행 안내 / 홈·설정 / 오류 화면 중 하나를 그린다. */
@Composable
private fun KtmyrRoot(
    openUpdate: Boolean,
    onOpenUpdateHandled: () -> Unit,
    widgetTapPhone: String?,
    onWidgetTapHandled: () -> Unit,
    viewModel: MainViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val update by viewModel.updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 배터리 예외와 알림 허용 여부. 설정 화면이나 요청 창에서 돌아온 뒤 바로 반영되도록 화면으로 돌아올 때마다 다시 확인한다.
    var ignoringBatteryOptimizations by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var notificationsOn by remember { mutableStateOf(canPostNotifications(context)) }
    LifecycleResumeEffect(Unit) {
        ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context)
        notificationsOn = canPostNotifications(context)
        onPauseOrDispose { }
    }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context)
    }

    // 홈 ↔ 설정. 화면이 몇 개뿐이라 내비게이션 라이브러리 없이 상태로 바꾼다 (회전해도 유지).
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // 알림을 눌러 들어왔으면 설정에서 업데이트 창을 바로 띄운다 (한 번만)
    var openSheetOnStart by remember { mutableStateOf(false) }
    BackHandler(enabled = showSettings) { showSettings = false; openSheetOnStart = false }
    // 로그아웃 뒤 다시 로그인하면 설정이 아니라 홈으로 돌아오게 한다
    val needLogin = state is MainUiState.NeedLogin
    LaunchedEffect(needLogin) { if (needLogin) showSettings = false }
    LaunchedEffect(openUpdate) {
        if (openUpdate) {
            showSettings = true
            openSheetOnStart = true
            onOpenUpdateHandled()
        }
    }
    // 위젯을 눌러 들어왔으면 그 위젯의 회선으로 바로 바꾸고 사용량 화면을 보여 준다 (v1.2.2)
    LaunchedEffect(widgetTapPhone) {
        val phone = widgetTapPhone ?: return@LaunchedEffect
        showSettings = false
        openSheetOnStart = false
        viewModel.openWidgetLine(phone)
        onWidgetTapHandled()
    }

    val addWidget: () -> Unit = {
        // 런처에 "이 위젯을 홈 화면에 추가할까요?" 창을 띄워 달라고 요청한다 (Android 8+ 표준 기능)
        scope.launch {
            val supported = GlanceAppWidgetManager(context)
                .requestPinGlanceAppWidget(SquareWidgetReceiver::class.java)
            if (!supported) {
                Toast.makeText(context, "이 홈 화면 앱은 위젯 추가 요청을 지원하지 않아요. 홈 화면을 길게 눌러 추가해 주세요", Toast.LENGTH_LONG).show()
            }
        }
    }

    // 첫 실행에서 환영 화면을 지나 로그인으로 갔는지 (로그인 화면의 뒤로 가기로 돌아올 수 있다)
    var welcomeDone by rememberSaveable { mutableStateOf(false) }

    // 로그인 화면을 자동으로 한 번만 연다. 뒤로 나온 뒤에는 화면의 버튼으로 다시 열 수 있다
    var loginOpened by rememberSaveable { mutableStateOf(false) }

    // 로그인은 앱 안의 순수 안드로이드 화면(LoginActivity)에서 한다.
    // RESULT_OK로 돌아오면 로그인이 끝난 것이라 바로 사용량을 다시 조회한다.
    val loginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            // 로그인 화면이 스스로 닫혔다 = 사이트가 로그인됨을 확인했다는 뜻.
            // 이 직후 조회가 어떤 이유로 실패해도 로그인 화면을 또 자동으로 열지 않는다
            // (로그인 → 조회 실패 → 로그인 화면 → 로그인 … 으로 끝없이 도는 것을 막는다)
            loginOpened = true
            viewModel.onLoginCompleted()
        }
    }
    val openLogin: () -> Unit = { loginLauncher.launch(Intent(context, LoginActivity::class.java)) }
    // 로그인 버튼 화면이 실제로 떠 있는 순간 (첫 실행은 환영 화면을 지난 뒤, 평소에는 로그인이 풀리면 바로)
    val loginButtonVisible = needLogin && (welcomeDone || settings?.onboardingCompleted == true)
    LaunchedEffect(loginButtonVisible) {
        if (!loginButtonVisible || loginOpened) return@LaunchedEffect
        loginOpened = true
        openLogin()
    }
    // 첫 실행 로그인 화면에서 시스템 뒤로 가기: 앱을 닫지 않고 환영 화면으로 (사이트 안에서 뒤로 갈 곳이 있으면 그쪽이 먼저)
    BackHandler(enabled = needLogin && welcomeDone && settings?.onboardingCompleted == false) { welcomeDone = false }

    // 테마 색은 설정에 저장돼 있어서, 고르는 즉시 앱 전체가 다시 그려진다 (v1.4.1: 직접 고른 ARGB를 먼저 쓴다)
    KtmyrWidgetTheme(
        themeColor = settings?.themeColor ?: ThemeColor.DEFAULT,
        customColorArgb = settings?.customColorArgb,
    ) {
        // 색 고르기 화면이 보여 줄 '지금 색' (밝게·어둡게 화면에 실제로 그려지는 색)
        val accentArgb = KtmyrTheme.colors.accent.toArgb()
        // Scaffold가 상태 표시줄·내비게이션 바 높이를 innerPadding으로 알려 준다 (edge-to-edge 대응)
        Scaffold(Modifier.fillMaxSize()) { innerPadding ->
            val modifier = Modifier.padding(innerPadding)
            val current = settings
            when (val s = state) {
                MainUiState.Loading -> LoadingScreen(modifier)
                MainUiState.NeedLogin -> when {
                    current == null -> LoadingScreen(modifier)
                    // 첫 실행: ① 환영 → ② 로그인. 로그인이 풀려 다시 로그인할 때는 로그인 화면만
                    !current.onboardingCompleted && !welcomeDone -> WelcomeScreen(onStart = { welcomeDone = true }, modifier = modifier)
                    else -> LoginButtonScreen(
                        onLogin = openLogin,
                        modifier = modifier,
                        firstRun = if (current.onboardingCompleted) {
                            null
                        } else {
                            StepPosition(1, onboardingSteps(context).size + 1) to { welcomeDone = false }
                        },
                    )
                }
                is MainUiState.Ready -> when {
                    current == null -> LoadingScreen(modifier)
                    !current.onboardingCompleted -> OnboardingScreen(
                        accentArgb = accentArgb,
                        onAccentChange = viewModel::setAccentColor,
                        refreshInterval = current.refreshInterval,
                        onFinished = viewModel::completeOnboarding,
                        modifier = modifier,
                    )
                    showSettings -> SettingsScreen(
                        refreshInterval = current.refreshInterval,
                        onRefreshIntervalChange = viewModel::setRefreshInterval,
                        accentArgb = accentArgb,
                        onAccentChange = viewModel::setAccentColor,
                        batteryOn = ignoringBatteryOptimizations,
                        onFixBattery = { batteryLauncher.launch(batteryExemptionIntent(context)) },
                        notificationsOn = notificationsOn,
                        onFixNotifications = { context.startActivity(notificationSettingsIntent(context)) },
                        update = update,
                        updates = viewModel.updates,
                        onLogout = viewModel::logout,
                        onBack = { showSettings = false; openSheetOnStart = false },
                        modifier = modifier,
                        lines = s.lines,
                        selectedSeq = s.selectedSeq,
                        onSelectLine = viewModel::selectLine,
                        onReorderLines = viewModel::reorderLines,
                        openSheetOnStart = openSheetOnStart,
                    )
                    else -> HomeScreen(
                        ready = s,
                        showBatteryWarning = !ignoringBatteryOptimizations,
                        onFixBattery = { batteryLauncher.launch(batteryExemptionIntent(context)) },
                        onRefresh = viewModel::refreshFromButton,
                        onAddWidget = addWidget,
                        onOpenSettings = { showSettings = true },
                        onSelectLine = viewModel::selectLine,
                        onReorderLines = viewModel::reorderLines,
                        // 홈의 테마 색 영역은 상태 표시줄 뒤까지 칠하므로 위쪽 여백은 홈 화면이 직접 넣는다
                        modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
                    )
                }
                is MainUiState.Failed -> ErrorScreen(s.message, onRetry = viewModel::refresh, modifier = modifier)
            }
        }
    }
}
