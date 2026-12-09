package io.github.jaeseongyang828.ktmyrwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jaeseongyang828.ktmyrwidget.AppContainer
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import io.github.jaeseongyang828.ktmyrwidget.MainActivity
import io.github.jaeseongyang828.ktmyrwidget.R
import io.github.jaeseongyang828.ktmyrwidget.data.AppSettings
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.data.UsageState
import io.github.jaeseongyang828.ktmyrwidget.data.accent
import io.github.jaeseongyang828.ktmyrwidget.data.colorNameOf
import io.github.jaeseongyang828.ktmyrwidget.data.defaultWidgetLine
import io.github.jaeseongyang828.ktmyrwidget.data.displayDetail
import io.github.jaeseongyang828.ktmyrwidget.data.displayName
import io.github.jaeseongyang828.ktmyrwidget.data.lineKey
import io.github.jaeseongyang828.ktmyrwidget.data.lineSnapshot
import io.github.jaeseongyang828.ktmyrwidget.data.normalizePhoneMasked
import io.github.jaeseongyang828.ktmyrwidget.data.opacityForWidget
import io.github.jaeseongyang828.ktmyrwidget.data.orderedLines
import io.github.jaeseongyang828.ktmyrwidget.data.pinnableLines
import io.github.jaeseongyang828.ktmyrwidget.data.textOnArgb
import io.github.jaeseongyang828.ktmyrwidget.data.widgetAccent
import io.github.jaeseongyang828.ktmyrwidget.ui.main.LineReorderHint
import io.github.jaeseongyang828.ktmyrwidget.ui.main.MaxContentWidth
import io.github.jaeseongyang828.ktmyrwidget.ui.main.ReorderableLineList
import io.github.jaeseongyang828.ktmyrwidget.ui.settings.AppIcon
import io.github.jaeseongyang828.ktmyrwidget.ui.settings.WideButton
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrWidgetTheme
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.ThemeColorPicker
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshWorker
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 위젯 하나에 보여 줄 회선을 고르는 화면 (v1.2.0).
 *
 * 두 때에 열린다.
 * - 위젯을 홈 화면에 처음 놓을 때 (위젯 메타데이터의 android:configure). 시스템이 결과 코드를 보고 위젯을 남길지 정해서,
 *   "저장"을 누르면 RESULT_OK로 끝낸다
 * - 이미 놓인 위젯의 왼쪽 위 통신사 이름을 눌렀을 때 (Android 12+의 재설정, 그 아래 버전도 같은 화면)
 *
 * 앱에서 로그인하기 전이라 회선 목록이 비어 있어도 위젯 배치가 막히지 않게, "앱에서 고른 회선 따라가기"로 저장할 수 있게 한다.
 * 회선을 고르면 appWidgetId → 마스킹 번호를 UsageState.widgetLines에 저장하고, 그 회선의 사용량을 아직 받은 적이 없으면
 * 백그라운드 갱신을 바로 걸어 위젯이 빈 화면으로 오래 있지 않게 한다.
 *
 * v1.2.3: 지정이 없는 위젯은 화면이 열릴 때 [defaultWidgetLine]으로 회선을 미리 골라 둔다.
 * 예전에는 "앱에서 고른 회선 따라가기"가 골라져 있어서, 그대로 저장한 위젯(v1.1.x에서 놓은 위젯 포함)이
 * 다른 위젯을 눌러 앱 회선이 바뀔 때 같이 바뀌었다.
 *
 * v1.3.0: 표시할 회선 아래에 "↻ 누를 때 같이 새로고침할 회선" 체크 목록을 두었다. 위젯의 새로고침 버튼을
 * 누르면 여기 체크한 회선들만 받아 와서, 회선이 여러 개여도 위젯 하나를 누를 때 기다리는 시간이 짧다.
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent
            ?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            // 위젯의 이름 클릭으로 열 때는 PendingIntent가 거치는 경로(Glance 트램펄린)에서 extra가 빠질 수 있어
            // Intent의 주소에 적어 둔 위젯 번호도 본다 (configureAction 참고)
            ?: intent?.data?.lastPathSegment?.toIntOrNull()
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 위젯을 찾지 못하면 고를 것도 없다 (홈 화면이 아닌 곳에서 열린 경우)
            finish()
            return
        }
        // 위젯을 처음 놓을 때는 "저장"을 누른 뒤에만 RESULT_OK로 바꾼다 (뒤로 나가면 위젯이 놓이지 않는다)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        enableEdgeToEdge()

        val container = (applicationContext as KtmyrApp).container
        setContent {
            val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = null)
            val appSettings = settings ?: AppSettings()
            KtmyrWidgetTheme(themeColor = appSettings.themeColor, customColorArgb = appSettings.customColorArgb) {
                val state by container.usageStore.state.collectAsStateWithLifecycle(initialValue = null)
                val scope = rememberCoroutineScope()
                // 색: followApp이면 이 위젯의 색을 지우고 앱 색을 따르고, colorArgb가 있으면 그 색을 이 위젯 색으로 저장한다.
                // 둘 다 아니면(예전 12색 그대로) 저장된 색을 건드리지 않는다
                // customName은 위젯 왼쪽 위에 늘 보여 줄 이름이다. 비어 있으면 저장된 이름을 지워 자동 인식을 따른다 (v1.4.5)
                val save: (String?, Set<String>, Int?, Boolean, Int, String?) -> Unit = { phone, refreshPhones, colorArgb, followApp, opacity, customName ->
                    scope.launch {
                        applySelection(container, appWidgetId, phone, refreshPhones, colorArgb, followApp, opacity, customName)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                val openApp: (Int?, Boolean, Int, String?) -> Unit = { colorArgb, followApp, opacity, customName ->
                    scope.launch {
                        // 앱을 열어 로그인하게 하더라도 위젯은 기본값(앱 선택 따라가기)으로 남겨 둔다.
                        // 다만 이 화면에서 고른 색·불투명도·이름은 그대로 저장한다
                        applySelection(container, appWidgetId, null, emptySet(), colorArgb, followApp, opacity, customName)
                        startActivity(Intent(this@WidgetConfigActivity, MainActivity::class.java))
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                WidgetConfigScreen(
                    state = state,
                    appWidgetId = appWidgetId,
                    appSettings = appSettings,
                    onSave = save,
                    onOpenApp = openApp,
                    // 회선 순서를 바꾸면 바로 저장한다 (v1.4.3). "저장"을 누르지 않고 뒤로 나가도 순서는 남는다
                    onReorder = { keys ->
                        scope.launch { container.usageStore.reorderLines(keys) }
                    },
                )
            }
        }
    }

    /**
     * 고른 회선·↻ 로 함께 새로고침할 회선과, 이 위젯만의 색·배경 불투명도, 직접 적은 표시 이름을 저장하고 위젯을 다시 그린다.
     * 번호가 null이면 "앱에서 고른 회선 따라가기".
     * [followApp]이면 이 위젯의 색(직접 고른 ARGB와 예전 12색)을 지워 앱 색을 따르고,
     * [customColorArgb]가 있으면 그 색을 이 위젯의 색으로 저장한다(예전 12색은 지운다).
     * 불투명도 100은 기본값이라 저장하지 않는다(지우면 그리는 쪽이 100으로 본다).
     * [customName]이 비어 있으면 저장된 표시 이름을 지워 자동으로 알아낸 통신사 이름을 쓴다 (v1.4.5).
     */
    private suspend fun applySelection(
        container: AppContainer,
        appWidgetId: Int,
        phone: String?,
        refreshPhones: Set<String>,
        customColorArgb: Int?,
        followApp: Boolean,
        opacity: Int,
        customName: String? = null,
    ) {
        val normalized = normalizePhoneMasked(phone)
        val refresh = refreshPhones.mapNotNull(::normalizePhoneMasked).toSet()
        val opacityValue = opacity.coerceIn(0, 100)
        val widgetName = customName?.trim()?.takeIf { it.isNotEmpty() }
        var needsRefresh = false
        container.usageStore.update { state ->
            val widgetLines = state.widgetLines.toMutableMap()
            val refreshLines = state.widgetRefreshLines.toMutableMap()
            val widgetColors = state.widgetColors.toMutableMap()
            val widgetCustomColors = state.widgetCustomColors.toMutableMap()
            val widgetOpacities = state.widgetOpacities.toMutableMap()
            val widgetCustomNames = state.widgetCustomNames.toMutableMap()
            // 직접 적은 이름은 회선을 고르지 않아도 저장한다 (v1.4.5)
            if (widgetName == null) widgetCustomNames.remove(appWidgetId) else widgetCustomNames[appWidgetId] = widgetName
            if (normalized == null) {
                widgetLines.remove(appWidgetId)
                refreshLines.remove(appWidgetId)
            } else {
                widgetLines[appWidgetId] = normalized
                // 위젯이 보여 주는 회선은 체크와 상관없이 늘 함께 새로고침한다. 그래야 체크를 모두 풀어도
                // 그 위젯의 숫자가 갱신된다 (v1.3.0)
                refreshLines[appWidgetId] = refresh + normalized
            }
            when {
                followApp -> {
                    widgetCustomColors.remove(appWidgetId)
                    widgetColors.remove(appWidgetId)
                }
                customColorArgb != null -> {
                    widgetCustomColors[appWidgetId] = customColorArgb
                    // 새 방식의 색을 골랐으면 예전 12색은 지운다 (우선순위는 widgetAccent 참고)
                    widgetColors.remove(appWidgetId)
                }
            }
            if (opacityValue >= 100) widgetOpacities.remove(appWidgetId) else widgetOpacities[appWidgetId] = opacityValue
            // 이 회선의 사용량을 아직 받은 적이 없으면 바로 받아 오게 한다 (앱에서 고른 회선과 같은 회선이면 이미 있다)
            if (normalized != null) {
                val shown = normalizePhoneMasked(state.snapshot?.phoneMasked)
                needsRefresh = (refresh + normalized).any { target ->
                    target != shown && state.lineSnapshot(target) == null
                }
            }
            state.copy(
                widgetLines = widgetLines,
                widgetRefreshLines = refreshLines,
                widgetColors = widgetColors,
                widgetCustomColors = widgetCustomColors,
                widgetOpacities = widgetOpacities,
                widgetCustomNames = widgetCustomNames,
            )
        }
        if (needsRefresh) RefreshWorker.enqueueNow(this)
        // 이 위젯만 다시 그린다 (다른 위젯은 자기 회선을 그대로 보여 주고 있다)
        runCatching {
            UsageWidget().update(this, GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId))
        }.onFailure { Log.w(TAG, "widget update failed", it) }
    }

    private companion object {
        const val TAG = "KtmyrWidget"
    }
}

/**
 * 회선 선택 화면. [state]가 아직 없으면(저장소를 읽는 중) 고리만 보여 준다.
 * 지금 지정된 회선과 ↻ 로 함께 새로고침할 회선들은 처음 읽은 상태에서 한 번만 기억한다
 * (새로고침으로 상태가 바뀌어도 사용자가 누른 선택을 지우지 않는다).
 *
 * v1.4.0: 아래에 이 위젯만의 막대 색과 배경 불투명도(0~100% 슬라이더 + 직접 입력)를 고르는 칸을 두었다.
 * v1.4.1: 색은 빨주노초파남보+흰·검정 버튼과 무지개 슬라이더로 고른다. 맨 위의 "앱 테마 따라가기"를 고르면
 * 이 위젯의 색을 지워 앱에서 고른 색을 그대로 따른다.
 * v1.4.3: 회선 목록의 손잡이(≡)를 끌어 순서를 바꿀 수 있다. 바꾼 순서는 즉시 저장해
 * "이 계정의 회선"과 "같이 새로고침할 회선"이 같은 순서로 바뀐다.
 */
@Composable
internal fun WidgetConfigScreen(
    state: UsageState?,
    appWidgetId: Int,
    /** 앱 설정 (앱이 지금 쓰는 색을 알려 주고, "앱 테마 따라가기"의 기본값이 된다) */
    appSettings: AppSettings,
    onSave: (String?, Set<String>, Int?, Boolean, Int, String?) -> Unit,
    onOpenApp: (Int?, Boolean, Int, String?) -> Unit,
    /** 회선 순서를 끌어 바꿨을 때 (위에서부터의 회선 키). v1.4.3 */
    onReorder: (List<String>) -> Unit = {},
) {
    val colors = KtmyrTheme.colors
    // 화면을 돌려도 고르던 값이 유지되게 한다
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // ↻ 로 함께 새로고침할 회선들. rememberSaveable에 저장할 수 있도록 List로 둔다
    var refreshChosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    // 이 위젯만의 색과 배경 불투명도. 앱 색을 따르면 followApp = true
    var followApp by rememberSaveable { mutableStateOf(true) }
    // 이 화면에서 새 색을 골랐는지와 그 색(ARGB). 고르지 않았으면 예전 12색 선택을 그대로 둔다
    var pickedCustom by rememberSaveable { mutableStateOf(false) }
    var pickedArgb by rememberSaveable { mutableIntStateOf(0) }
    var opacity by rememberSaveable { mutableStateOf(100f) }
    var opacityText by rememberSaveable { mutableStateOf("100") }
    // 위젯 왼쪽 위에 늘 보여 줄 이름 (v1.4.5). 비어 있으면 자동으로 알아낸 통신사 이름을 쓴다
    var customName by rememberSaveable { mutableStateOf("") }
    var initialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (!initialized && state != null) {
            // 이미 지정한 위젯은 그 회선, 처음 놓는 위젯은 다른 위젯이 쓰지 않는 첫 회선을 미리 골라 둔다 (v1.2.3)
            val display = state.defaultWidgetLine(appWidgetId)
            chosen = display
            // 저장된 체크가 있으면 그것, 없으면 지금 표시할 회선 하나만 체크해 둔다 (v1.3.0)
            // 회선 목록에서 사라진 번호는 화면에 줄이 없으니 빼고 시작한다
            val pinnable = state.lines.mapNotNull { normalizePhoneMasked(it.phoneMasked) }.toSet()
            val saved = state.widgetRefreshLines[appWidgetId].orEmpty()
                .mapNotNull(::normalizePhoneMasked)
                .filter { it in pinnable }
            refreshChosen = (if (saved.isEmpty()) listOfNotNull(display) else saved).distinct()
            // 이 위젯에 저장해 둔 색·불투명도 (v1.4.0, v1.4.1)
            val custom = state.widgetCustomColors[appWidgetId]
            val legacy = state.widgetColors[appWidgetId]
            followApp = custom == null && legacy == null
            pickedCustom = custom != null
            pickedArgb = custom ?: 0
            val savedOpacity = state.opacityForWidget(appWidgetId)
            opacity = savedOpacity.toFloat()
            opacityText = savedOpacity.toString()
            // 이 위젯에 직접 적어 둔 표시 이름 (v1.4.5)
            customName = state.widgetCustomNames[appWidgetId].orEmpty()
            initialized = true
        }
    }
    // 회선 목록은 앱에서 정한 순서를 따른다 (v1.4.2): 회선 고르기와 ↻ 함께 새로고침 목록 모두 같은 순서
    // 이 화면에서 방금 바꾼 순서(v1.4.3): 저장이 끝나기 전에도 두 목록이 같이 바뀌게 먼저 화면 순서로 쓴다
    var shownOrder by remember(state?.lineOrder) { mutableStateOf<List<String>?>(null) }
    val lines = state?.let { orderedLines(pinnableLines(it), shownOrder ?: it.lineOrder) }.orEmpty()
    // 이 화면이 보여 줄 색: 앱을 따르면 앱 색, 새로 골랐으면 그 색, 아니면 예전 12색의 지금 화면 색
    val currentAccent = state?.widgetAccent(appWidgetId, appSettings) ?: appSettings.accent()
    val shownArgb = if (!followApp && pickedCustom) pickedArgb else currentAccent.inTheme(colors.isDark)
    // 이 화면에서 저장할 색: 앱을 따르거나 예전 선택을 그대로 두면 null (색을 건드리지 않고),
    // 새로 골랐으면 그 ARGB
    val argbToSave = if (!followApp && pickedCustom) pickedArgb else null
    // 입력 칸의 글자를 기준으로 저장한다. 비어 있거나 숫자가 아니면 슬라이더 값을 쓴다
    val opacityValue = opacityText.toIntOrNull()?.coerceIn(0, 100) ?: opacity.roundToInt().coerceIn(0, 100)
    val selectOpacity: (Float) -> Unit = { value ->
        opacity = value
        opacityText = value.roundToInt().coerceIn(0, 100).toString()
    }
    // 직접 입력: 숫자만 남기고 세 자리까지. 100을 넘으면 그 자리에서 100으로 보정한다
    val typeOpacity: (String) -> Unit = { input ->
        val digits = input.filter { it.isDigit() }.take(3)
        val parsed = digits.toIntOrNull()
        when {
            digits.isEmpty() -> opacityText = ""
            parsed != null && parsed > 100 -> {
                opacityText = "100"
                opacity = 100f
            }
            else -> {
                opacityText = digits
                if (parsed != null) opacity = parsed.toFloat()
            }
        }
    }

    // 표시할 회선을 고르면, 그 회선이 ↻ 로도 기본으로 체크되어 있게 한다
    val select: (String?) -> Unit = { phone ->
        val previous = chosen
        chosen = phone
        if (phone != null) {
            // 아직 기본값(이전 표시 회선 하나)뿐이면 새 표시 회선으로 바꾸고, 아니면 기존 체크에 더한다
            refreshChosen = if (refreshChosen.toSet() == setOfNotNull(previous)) {
                listOf(phone)
            } else {
                (refreshChosen + phone).distinct()
            }
        }
    }
    val toggle: (String) -> Unit = { phone ->
        refreshChosen = if (phone in refreshChosen) refreshChosen - phone else refreshChosen + phone
    }

    Surface(color = colors.bg, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().weight(1f)) {
                Header()
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    when {
                        state == null -> Box(
                            Modifier.fillMaxWidth().height(120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = colors.accent, strokeWidth = 2.5.dp)
                        }
                        lines.isEmpty() && state.lines.isEmpty() -> GuidanceCard()
                        else -> {
                            Options(
                                lines = lines, allLineCount = state.lines.size, chosen = chosen, onSelect = select,
                                onReorder = { keys ->
                                    // 화면을 먼저 바꾸고 저장한다: 위 목록과 아래 ↻ 목록이 한 번에 새 순서로 바뀐다
                                    shownOrder = keys
                                    onReorder(keys)
                                },
                            )
                            // 표시할 회선을 고른 뒤에만, ↻ 로 함께 새로고침할 회선을 고른다 (v1.3.0)
                            if (chosen != null) {
                                RefreshOptions(lines = lines, chosen = refreshChosen.toSet(), onToggle = toggle)
                            }
                        }
                    }
                    // 위젯 왼쪽 위 이름을 직접 적는다 (v1.4.5). 회선을 고르지 않아도(로그인 전에도) 적을 수 있다
                    CustomNameSection(name = customName, onNameChange = { input -> customName = input.take(20) })
                    // 색·불투명도는 회선을 고르지 않아도(로그인 전에도) 바꿀 수 있다 (v1.4.0)
                    AppearanceSection(
                        shownArgb = shownArgb,
                        appArgb = appSettings.accent().inTheme(colors.isDark),
                        followApp = followApp,
                        onFollowApp = { followApp = true; pickedCustom = false },
                        onSelectColor = { argb -> pickedArgb = argb; pickedCustom = true; followApp = false },
                        opacity = opacity,
                        opacityText = opacityText,
                        opacityValue = opacityValue,
                        onOpacityChange = selectOpacity,
                        onOpacityTextChange = typeOpacity,
                    )
                }
            }
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()) {
                if (state != null && lines.isEmpty()) {
                    // 로그인 전: 위젯 배치를 막지 않으면서 앱에서 로그인하도록 안내한다
                    WideButton("앱에서 고른 회선 따라가기", primary = true, onClick = { onSave(null, emptySet(), argbToSave, followApp, opacityValue, customName) })
                    Spacer(Modifier.height(8.dp))
                    WideButton("앱 열기", primary = false, onClick = { onOpenApp(argbToSave, followApp, opacityValue, customName) })
                } else {
                    WideButton(
                        "저장", primary = true, enabled = state != null,
                        onClick = { onSave(chosen, refreshChosen.toSet(), argbToSave, followApp, opacityValue, customName) },
                    )
                }
                Text(
                    "위젯을 놓은 뒤에도 왼쪽 위 통신사 이름을 누르면 여기로 돌아와요",
                    fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Header() {
    val colors = KtmyrTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(size = 40.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text("위젯에 표시할 회선", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, color = colors.text)
            Text(
                "홈 화면의 위젯마다 다른 회선을 보여 줄 수 있어요",
                fontSize = 13.sp, lineHeight = 18.sp, color = colors.sub, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Options(
    lines: List<UsageLine>,
    allLineCount: Int,
    chosen: String?,
    onSelect: (String?) -> Unit,
    /** 손잡이를 끌어 회선 순서를 바꿈을 때 (위에서부터의 회선 키). v1.4.3 */
    onReorder: (List<String>) -> Unit,
) {
    val colors = KtmyrTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("이 계정의 회선")
        if (lines.size > 1) {
            LineReorderHint(Modifier.padding(start = 4.dp, bottom = 2.dp))
        }
        // 줄 오른쪽 손잡이(≡)를 위아래로 끌면 순서가 바뀐다. 아래 ↻ 목록도 같은 순서를 따른다 (v1.4.3)
        ReorderableLineList(
            items = lines,
            keyOf = ::lineKey,
            onReorder = onReorder,
        ) { line, rowModifier, handle ->
            val phone = normalizePhoneMasked(line.phoneMasked)
            OptionRow(
                title = line.displayName(),
                detail = line.displayDetail().takeIf { it.isNotEmpty() },
                icon = R.drawable.ic_phone,
                selected = phone != null && phone == chosen,
                onClick = { onSelect(phone) },
                modifier = rowModifier,
                trailing = handle,
            )
        }
        if (allLineCount > lines.size) {
            Text(
                "번호를 읽지 못한 회선은 여기서 고를 수 없어요",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
        // 회선을 직접 고르지 않을 때의 선택지. 위젯마다 회선을 정해 두는 것이 기본이라 맨 아래에 둔다 (v1.2.3)
        SectionLabel("직접 고르지 않으면")
        OptionRow(
            title = "앱에서 고른 회선 따라가기",
            detail = "다른 위젯을 눌러 앱 회선이 바뀌면 같이 바뀝니다",
            icon = R.drawable.ic_phone,
            selected = chosen == null,
            onClick = { onSelect(null) },
        )
    }
}

/**
 * ↻ 로 함께 새로고침할 회선 고르기 (v1.3.0).
 * 위젯의 새로고침 버튼을 누르면 여기 체크한 회선들의 사용량만 받아 와서, 회선이 여러 개여도
 * 그 위젯의 숫자가 빠르게 바뀐다.
 */
@Composable
private fun RefreshOptions(lines: List<UsageLine>, chosen: Set<String>, onToggle: (String) -> Unit) {
    val colors = KtmyrTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("↻ 누를 때 같이 새로고침할 회선")
        Text(
            "위젯의 새로고침 버튼을 누르면 체크한 회선의 사용량을 함께 받아 와요. 위젯에 표시하는 회선은 항상 포함돼요",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
        lines.forEach { line ->
            val phone = normalizePhoneMasked(line.phoneMasked) ?: return@forEach
            CheckRow(
                title = line.displayName(),
                detail = line.displayDetail().ifEmpty { phone },
                checked = phone in chosen,
                onToggle = { onToggle(phone) },
            )
        }
    }
}

/** 체크 상자가 달린 회선 줄 */
@Composable
private fun CheckRow(title: String, detail: String, checked: Boolean, onToggle: () -> Unit) {
    val colors = KtmyrTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(if (checked) colors.accent else colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colors.bg,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                title, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(detail, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 위젯 왼쪽 위에 늘 보여 줄 이름을 직접 적는 칸 (v1.4.5).
 * 사이트가 통신사 이름(사업자 로고 alt)을 주지 않아 위젯 제목이 요금제 이름으로 보이는 경우의 보험이다.
 * 비워 두면 지금까지처럼 자동으로 알아낸 이름을 쓰고, 적으면 새로고침해도 이 이름을 가장 먼저 쓴다.
 */
@Composable
private fun CustomNameSection(name: String, onNameChange: (String) -> Unit) {
    val colors = KtmyrTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("위젯 표시 이름 (선택)")
        Text(
            "비워 두면 사이트에서 알아낸 통신사 이름을 써요. 직접 적으면 새로고침해도 늘 이 이름으로 보여 줘요 (예: 핀다이렉트)",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            singleLine = true,
            placeholder = { Text("예: 핀다이렉트", fontSize = 14.sp) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}

/**
 * 이 위젯만의 모양 고르기 (v1.4.0, v1.4.1).
 *
 * - 막대 색: 맨 위 "앱 테마 따라가기"(기본)를 고르거나, 빨·주·노·초·파·남·보+흰·검정 버튼과
 *   무지개 슬라이더(0~100%)로 이 위젯만의 색을 고른다. 고른 색은 이 위젯의 고리·막대·강조 표시에만 쓰인다
 * - 배경 불투명도: 0~100% 슬라이더와 숫자 직접 입력. 0%면 카드 바탕 없이 글자·막대만 보이고,
 *   100%면 지금까지처럼 불투명한 카드다
 * - 맨 아래 미리보기 카드는 고른 색과 불투명도가 그대로 반영된다
 */
@Composable
private fun AppearanceSection(
    /** 이 화면에서 지금 보여 줄 색(ARGB) */
    shownArgb: Int,
    /** 앱이 지금 쓰는 색(ARGB). "앱 테마 따라가기"를 골랐을 때의 색 */
    appArgb: Int,
    followApp: Boolean,
    onFollowApp: () -> Unit,
    onSelectColor: (Int) -> Unit,
    opacity: Float,
    opacityText: String,
    opacityValue: Int,
    onOpacityChange: (Float) -> Unit,
    onOpacityTextChange: (String) -> Unit,
) {
    val colors = KtmyrTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("막대 색상")
        Text(
            "이 위젯만 다른 색으로 바꿀 수 있어요. 고르지 않으면 앱에서 고른 색을 따라가요",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
        OptionRow(
            title = "앱 테마 따라가기",
            detail = "지금 앱 색: ${colorNameOf(appArgb)}",
            icon = R.drawable.ic_palette,
            selected = followApp,
            onClick = onFollowApp,
        )
        ThemeColorPicker(
            selectedArgb = shownArgb,
            onSelect = onSelectColor,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp),
        )
        AppearancePreview(argb = shownArgb, opacity = opacityValue)

        SectionLabel("배경 불투명도")
        Text(
            "낮출수록 홈 화면 배경이 비쳐 보여요. 0%면 카드 바탕 없이 숫자와 막대만 보여요",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = opacity,
                onValueChange = onOpacityChange,
                valueRange = 0f..100f,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${opacityValue}%",
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.text,
                textAlign = TextAlign.End,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = opacityText,
                onValueChange = onOpacityTextChange,
                singleLine = true,
                label = { Text("직접 입력 (0~100)", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(150.dp),
            )
            Text("%", fontSize = 14.sp, color = colors.sub, modifier = Modifier.padding(start = 6.dp))
            Spacer(Modifier.weight(1f))
            // 버튼의 기본 여백 때문에 좁은 화면에서 글자가 잘려서, 글자를 직접 누를 수 있게 두었다
            Text(
                "100%로",
                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpacityChange(100f) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * 지금 고른 색·불투명도가 실제로 어떻게 보이는지 작게 보여 준다 (홈 화면 배경 대신 색 띠 위에 얹는다).
 * 오른쪽 알약은 색 위에 글자가 올라가는 모양이라, 밝은 색이면 검정·어두운 색이면 흰 글자로 나온다(v1.4.1).
 */
@Composable
private fun AppearancePreview(argb: Int, opacity: Int) {
    val colors = KtmyrTheme.colors
    val dark = colors.isDark
    val accent = Color(argb)
    val alpha = opacity.coerceIn(0, 100) / 100f
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp)
            .height(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.45f), colors.stage, accent.copy(alpha = 0.20f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background((if (dark) Color(0xFF1F242C) else Color.White).copy(alpha = alpha))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 위젯의 데이터 막대와 같은 모양
            Box(Modifier.size(width = 44.dp, height = 7.dp).clip(RoundedCornerShape(4.dp)).background(accent))
            Spacer(Modifier.size(10.dp))
            Text(
                "배경 ${opacity.coerceIn(0, 100)}%",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.text,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(accent).padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(colorNameOf(argb), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(textOnArgb(argb)))
            }
        }
    }
}

/** 로그인 전 안내. 위젯을 놓는 일이 막히지 않게 이 화면에서 바로 "앱 선택 따라가기"로 저장할 수 있다 */
@Composable
private fun GuidanceCard() {
    val colors = KtmyrTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.stage)
            .padding(16.dp),
    ) {
        Text("아직 회선 정보가 없어요", fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = colors.text)
        Text(
            "먼저 앱에서 로그인한 뒤 위젯 왼쪽 위 이름을 눌러 회선을 고를 수 있어요",
            fontSize = 13.sp, lineHeight = 19.sp, color = colors.sub, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = KtmyrTheme.colors.muted,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** 회선 하나를 고르는 줄. 고른 줄은 테마 색 바탕과 체크 표시로 알린다 */
@Composable
private fun OptionRow(
    title: String,
    detail: String?,
    icon: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 오른쪽 끝에 덧붙일 것 (회선 순서를 바꾸는 손잡이, v1.4.3) */
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = KtmyrTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.stage else colors.bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.sub, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(detail, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = "선택됨", tint = colors.accent, modifier = Modifier.size(20.dp))
        }
        trailing?.invoke()
    }
}
