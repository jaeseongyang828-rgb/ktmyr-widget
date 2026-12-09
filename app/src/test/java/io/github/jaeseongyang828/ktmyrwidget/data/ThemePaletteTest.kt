package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 색 고르기 (v1.4.1): 빨주노초파남보+흰·검정 9색, 무지개 슬라이더의 %↔ARGB 변환, 색 위 글자색,
 * 위젯별 색 우선순위, 저장 형식(JSON) 호환.
 */
class ThemePaletteTest {

    @Test
    fun `빠른 선택은 빨주노초파남보흰검정 9개이고 색이 모두 다르다`() {
        assertEquals(9, QuickColor.entries.size)
        assertEquals(
            listOf("빨강", "주황", "노랑", "초록", "파랑", "남색", "보라", "흰색", "검정"),
            QuickColor.entries.map { it.label },
        )
        assertEquals(9, QuickColor.entries.map { it.argb }.distinct().size)
        // 흰색과 검정은 슬라이더 위에 없는 무채색이라 정확히 이 값이어야 한다
        assertEquals(COLOR_WHITE, QuickColor.WHITE.argb)
        assertEquals(COLOR_BLACK, QuickColor.BLACK.argb)
        // 무지개 일곱 색은 색상이 있고, 이름과 화면에 보이는 색이 일치한다
        QuickColor.entries.filter { it.hue != null }.forEach { color ->
            assertEquals(color.label, colorNameOf(color.argb))
            assertNotEquals(COLOR_WHITE, color.argb)
            assertNotEquals(COLOR_BLACK, color.argb)
        }
    }

    @Test
    fun `무지개 0%는 빨강 50%는 청록 100%는 다시 빨강`() {
        assertEquals(0xFFFF0000.toInt(), Rainbow.argbAt(0))
        // 50%는 색상 180° = 청록
        assertEquals(0xFF00FFFF.toInt(), Rainbow.argbAt(50))
        // 100%는 한 바퀴 돌아 빨강이다 (0%와 같은 색. 360°를 그대로 쓰면 0°가 되어 슬라이더가 왼쪽 끝으로 튄다)
        val end = Rainbow.argbAt(100)
        assertEquals(255, (end shr 16) and 0xFF)
        assertEquals(0, (end shr 8) and 0xFF)
        assertTrue("100%는 빨강이어야 한다", (end and 0xFF) <= 4)
        // 범위를 벗어난 값은 끝으로 다듬는다
        assertEquals(Rainbow.argbAt(0), Rainbow.argbAt(-40))
        assertEquals(Rainbow.argbAt(100), Rainbow.argbAt(400))
    }

    @Test
    fun `퍼센트와 색을 서로 바꿔도 0부터 100까지 그대로다`() {
        // 슬라이더를 끌 때마다 저장된 색에서 위치를 다시 계산하므로 왕복이 어긋나면 손잡이가 튄다
        for (percent in Rainbow.MIN..Rainbow.MAX) {
            assertEquals("${percent}%", percent, Rainbow.percentOf(Rainbow.argbAt(percent)))
        }
        // 무채색은 색상이 없어 슬라이더 위치를 정할 수 없다
        assertNull(Rainbow.percentOf(COLOR_WHITE))
        assertNull(Rainbow.percentOf(COLOR_BLACK))
        assertNull(Rainbow.percentOf(0xFF808080.toInt()))
    }

    @Test
    fun `빠른 선택의 빨주노초파남보는 슬라이더 위의 한 위치다`() {
        // 빨강은 0%, 보라는 오른쪽(보라 구간)에 있다. 흰·검정만 위치가 없다
        assertEquals(0, Rainbow.percentOf(QuickColor.RED.argb))
        val purple = Rainbow.percentOf(QuickColor.PURPLE.argb)!!
        assertTrue(purple in 70..100)
        assertNull(Rainbow.percentOf(QuickColor.WHITE.argb))
        assertNull(Rainbow.percentOf(QuickColor.BLACK.argb))
    }

    @Test
    fun `색 이름은 빠른 선택이면 이름, 아니면 무지개 퍼센트`() {
        assertEquals("노랑", colorNameOf(QuickColor.YELLOW.argb))
        assertEquals("흰색", colorNameOf(COLOR_WHITE))
        assertEquals("검정", colorNameOf(COLOR_BLACK))
        val tuned = Rainbow.argbAt(37)
        assertEquals("무지개 37%", colorNameOf(tuned))
        // 예전 12색에서 고른 색은 업데이트 직후에도 그 이름으로 보인다
        assertEquals("파랑", colorNameOf(ThemeColor.BLUE.day.toInt()))
        assertEquals("분홍", colorNameOf(ThemeColor.PINK.night.toInt()))
    }

    @Test
    fun `색 위 글자는 밝은 색이면 검정, 어두운 색이면 흰색`() {
        assertEquals(COLOR_BLACK, textOnArgb(QuickColor.YELLOW.argb))
        assertEquals(COLOR_BLACK, textOnArgb(COLOR_WHITE))
        assertEquals(COLOR_WHITE, textOnArgb(QuickColor.BLUE.argb))
        assertEquals(COLOR_WHITE, textOnArgb(COLOR_BLACK))
        assertEquals(COLOR_WHITE, textOnArgb(QuickColor.NAVY.argb))
        // 흰 글자와 검정 글자 중 대비가 큰 쪽을 고른다
        QuickColor.entries.forEach { color ->
            val luminance = relativeLuminance(color.argb)
            val contrastWhite = 1.05 / (luminance + 0.05)
            val contrastBlack = (luminance + 0.05) / 0.05
            assertTrue("${color.label}: 대비가 더 큰 글자색을 골라야 한다", contrastWhite != contrastBlack)
            assertEquals(
                color.label,
                if (contrastBlack > contrastWhite) COLOR_BLACK else COLOR_WHITE,
                textOnArgb(color.argb),
            )
        }
    }

    // --- 위젯별 색 우선순위 ---

    private val appCustom = 0xFFEA580C.toInt()

    @Test
    fun `위젯 색은 위젯에서 고른 색, 예전 12색, 앱에서 고른 색, 앱 테마 색 순서로 고른다`() {
        val settings = AppSettings(themeColor = ThemeColor.GREEN, customColorArgb = appCustom)
        val state = UsageState(
            widgetColors = mapOf(10 to ThemeColor.PINK),
            widgetCustomColors = mapOf(7 to COLOR_BLACK),
        )
        // 1순위: 이 위젯에서 직접 고른 색
        assertEquals(COLOR_BLACK, state.widgetAccent(7, settings).day)
        // 2순위: 이 위젯에서 예전(v1.4.0)에 고른 12색
        assertEquals(ThemeColor.PINK.day.toInt(), state.widgetAccent(10, settings).day)
        // 3순위: 앱에서 직접 고른 색
        assertEquals(appCustom, state.widgetAccent(11, settings).day)
        // 4순위: 앱 테마 색 (직접 고른 색이 없을 때)
        val plain = AppSettings(themeColor = ThemeColor.GREEN)
        assertEquals(ThemeColor.GREEN.day.toInt(), state.widgetAccent(11, plain).day)
        assertEquals(ThemeColor.GREEN.night.toInt(), state.widgetAccent(11, plain).night)
        // 위젯 번호가 없는 미리보기는 앱 색
        assertEquals(appCustom, state.widgetAccent(null, settings).day)
    }

    @Test
    fun `직접 고른 색은 밝은 화면과 어두운 화면 모두 그 색 그대로다`() {
        val settings = AppSettings(customColorArgb = COLOR_WHITE)
        val accent = settings.accent()
        assertTrue(accent.custom)
        assertEquals(COLOR_WHITE, accent.day)
        assertEquals(COLOR_WHITE, accent.night)
        // 예전 12색은 밝게·어둡게 서로 다른 색을 쓴다
        val legacy = AppSettings(themeColor = ThemeColor.BLUE).accent()
        assertNotEquals(legacy.day, legacy.night)
        assertEquals(ThemeColor.BLUE.day.toInt(), legacy.day)
        assertEquals(ThemeColor.BLUE.night.toInt(), legacy.night)
    }

    @Test
    fun `위젯별 직접 고른 색과 불투명도는 저장했다 되돌려도 남는다`() {
        val state = UsageState(
            widgetCustomColors = mapOf(7 to COLOR_BLACK, 12 to Rainbow.argbAt(37)),
            widgetOpacities = mapOf(7 to 40),
            widgetColors = mapOf(9 to ThemeColor.LIME),
        )
        val json = UsageStateJson.encode(state)
        assertTrue(json.contains("widgetCustomColors"))
        val restored = UsageStateJson.decode(json)
        assertEquals(state, restored)
        assertEquals(COLOR_BLACK, restored.widgetAccent(7, AppSettings()).day)
        assertEquals(Rainbow.argbAt(37), restored.widgetAccent(12, AppSettings()).day)
        assertEquals(40, restored.opacityForWidget(7))
    }

    @Test
    fun `직접 고른 색이 없던 예전 저장값도 읽는다`() {
        // v1.4.0까지 저장한 JSON에는 widgetCustomColors가 없다: 기본값으로 읽어야 저장값이 지워지지 않는다
        val old = """{"snapshot":null,"status":"OK","lines":[],"selectedSeq":null,"widgetColors":{"7":"PINK"}}"""
        val state = UsageStateJson.decode(old)
        assertEquals(emptyMap<Int, Int>(), state.widgetCustomColors)
        assertEquals(ThemeColor.PINK.day.toInt(), state.widgetAccent(7, AppSettings()).day)
    }

    @Test
    fun `앱 설정은 고른 색을 따로 저장하고 없으면 테마 색을 따른다`() {
        val prefs = androidx.datastore.preferences.core.mutablePreferencesOf(
            SettingsKeys.THEME_COLOR to "ORANGE",
            SettingsKeys.CUSTOM_COLOR_ARGB to appCustom,
        )
        val settings = appSettingsFrom(prefs)
        assertEquals(appCustom, settings.customColorArgb)
        assertEquals(ThemeColor.ORANGE, settings.themeColor)
        assertEquals(appCustom, settings.accent().day)

        val plain = appSettingsFrom(androidx.datastore.preferences.core.emptyPreferences())
        assertNull(plain.customColorArgb)
        assertEquals(ThemeColor.DEFAULT.day.toInt(), plain.accent().day)
    }
}
