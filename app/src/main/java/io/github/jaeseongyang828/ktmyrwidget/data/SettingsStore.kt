package io.github.jaeseongyang828.ktmyrwidget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * 자동 갱신 주기. 사이트에 부담을 주지 않도록 기본값은 1시간이다.
 * (마이알뜰폰도 "전산 반영이 늦을 수 있다"고 안내해서 30분보다 자주 조회해도 얻는 게 적다)
 * WorkManager 주기 작업의 최소 주기는 15분이다.
 * (저장된 값이 목록에 없으면 기본값으로 돌아간다)
 */
enum class RefreshInterval(val minutes: Long, val label: String) {
    MINUTES_30(30, "30분"),
    HOUR_1(60, "1시간");

    companion object {
        val DEFAULT = HOUR_1
    }
}

/**
 * 테마 색. 앱과 홈 화면 위젯이 함께 쓴다.
 * day: 밝은 화면의 강조색이자 버튼 바탕(흰 글자가 읽히는 진한 색).
 * night: 어두운 화면에서 글자·막대에 쓰는 같은 계열의 밝은 색.
 * 대비를 시안에서 확인한 색들이라, 아무 색이나 고르는 대신 이 중에서만 고르게 한다.
 *
 * v1.4.0: 4색에서 12색으로 늘렸다. 위젯마다 다른 색을 지정할 수 있어서(UsageState.widgetColors),
 * 회선이 여러 개인 홈 화면에서 위젯끼리 색으로도 구분된다. day는 모두 흰 글자와 4.5:1 이상,
 * night는 위젯의 어두운 배경(0xFF1F242C)에서 읽히는 밝은 색으로 골랐다.
 * 저장은 이름(name)으로 하므로 중간에 색을 넣거나 빼도 기존에 고른 색은 그대로 남는다.
 */
enum class ThemeColor(val label: String, val day: Long, val night: Long) {
    BLUE("파랑", 0xFF1B64DA, 0xFF7FB0FF),
    SKY("하늘", 0xFF0369A1, 0xFF7DD3FC),
    MINT("민트", 0xFF0F766E, 0xFF5EEAD4),
    GREEN("초록", 0xFF0B7A55, 0xFF5FD3A6),
    LIME("연두", 0xFF4D7C0F, 0xFFBEF264),
    AMBER("노랑", 0xFFA16207, 0xFFFDE047),
    ORANGE("주황", 0xFFC2410C, 0xFFFF9F70),
    RED("빨강", 0xFFB91C1C, 0xFFFF8A80),
    PINK("분홍", 0xFFBE185D, 0xFFF9A8D4),
    PURPLE("보라", 0xFF5B47D6, 0xFFA99BFF),
    INDIGO("남색", 0xFF3730A3, 0xFFA5B4FC),
    SLATE("회색", 0xFF475569, 0xFFCBD5E1);

    companion object {
        val DEFAULT = BLUE

        /** 그리드 한 줄에 놓는 색 수. 12색이면 두 줄이 된다 (ThemeColorPicker) */
        const val GRID_COLUMNS = 6
    }
}

data class AppSettings(
    val refreshInterval: RefreshInterval = RefreshInterval.DEFAULT,
    /** 첫 로그인 뒤 단계별 안내(알림·배터리·위젯)를 끝냈는지. 한 번만 보여 준다. */
    val onboardingCompleted: Boolean = false,
    /**
     * 예전 12색에서 고른 테마 색 (v1.4.0까지). v1.4.1부터는 무지개 슬라이더에서 고른 [customColorArgb]를 먼저 쓰고,
     * 그 값이 없을 때만 이 색을 쓴다(업데이트해도 예전에 고른 색이 그대로 보이게).
     */
    val themeColor: ThemeColor = ThemeColor.DEFAULT,
    /**
     * 빨주노초파남보+흰·검정 중에서 고른 색의 ARGB (v1.4.1). null이면 [themeColor]를 따른다.
     * 앱 화면과, 자기 색을 따로 정하지 않은 위젯이 이 색을 쓴다.
     */
    val customColorArgb: Int? = null,
)

/**
 * 저장된 값 → 설정. 저장된 이름이 지금 목록에 없으면(예: 없어진 "3시간" 주기, 바뀐 색 이름) 기본값으로 돌아간다.
 * 안드로이드 없이 테스트할 수 있게 저장소와 분리했다.
 */
internal fun appSettingsFrom(prefs: Preferences) = AppSettings(
    refreshInterval = prefs[SettingsKeys.INTERVAL]
        ?.let { name -> RefreshInterval.entries.firstOrNull { it.name == name } }
        ?: RefreshInterval.DEFAULT,
    onboardingCompleted = prefs[SettingsKeys.ONBOARDING_COMPLETED] ?: false,
    themeColor = prefs[SettingsKeys.THEME_COLOR]
        ?.let { name -> ThemeColor.entries.firstOrNull { it.name == name } }
        ?: ThemeColor.DEFAULT,
    customColorArgb = prefs[SettingsKeys.CUSTOM_COLOR_ARGB],
)

internal object SettingsKeys {
    val INTERVAL = stringPreferencesKey("refresh_interval")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val THEME_COLOR = stringPreferencesKey("theme_color")
    val CUSTOM_COLOR_ARGB = intPreferencesKey("custom_color_argb")
    val DEMO_MODE = booleanPreferencesKey("demo_mode")
    val SESSION_EXTENDED_AT = longPreferencesKey("session_extended_at")
}

// 사용량(usage)과 다른 파일에 저장한다. 로그아웃할 때 사용량은 지우지만 설정은 남긴다.
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map(::appSettingsFrom)

    suspend fun current(): AppSettings = settings.first()

    suspend fun setRefreshInterval(interval: RefreshInterval) {
        dataStore.edit { it[SettingsKeys.INTERVAL] = interval.name }
    }

    suspend fun setThemeColor(color: ThemeColor) {
        dataStore.edit { it[SettingsKeys.THEME_COLOR] = color.name }
    }

    /**
     * 빨주노초파남보+흰·검정에서 고른 색을 저장한다 (v1.4.1).
     * null이면 지워서 예전 12색 테마 색을 따르게 한다.
     */
    suspend fun setCustomColorArgb(argb: Int?) {
        dataStore.edit { prefs ->
            if (argb == null) prefs.remove(SettingsKeys.CUSTOM_COLOR_ARGB) else prefs[SettingsKeys.CUSTOM_COLOR_ARGB] = argb
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean = true) {
        dataStore.edit { it[SettingsKeys.ONBOARDING_COMPLETED] = completed }
    }

    /**
     * 샘플 데이터 모드: 서버 대신 가짜 데이터로 앱과 위젯을 그린다 (화면 확인용).
     * 개발용 앱에만 있는 DemoReceiver(src/debug)로만 켤 수 있다. 배포용 앱에서는 항상 false.
     */
    suspend fun demoMode(): Boolean = dataStore.data.first()[SettingsKeys.DEMO_MODE] ?: false

    suspend fun setDemoMode(on: Boolean) {
        dataStore.edit { it[SettingsKeys.DEMO_MODE] = on }
    }

    /** 로그인을 마지막으로 연장한(세션 활동을 남긴) 시각 (epoch 밀리초). 로그인 전이거나 만료됐으면 0 */
    suspend fun sessionExtendedAt(): Long = dataStore.data.first()[SettingsKeys.SESSION_EXTENDED_AT] ?: 0L

    suspend fun setSessionExtendedAt(epochMillis: Long) {
        dataStore.edit { it[SettingsKeys.SESSION_EXTENDED_AT] = epochMillis }
    }
}
