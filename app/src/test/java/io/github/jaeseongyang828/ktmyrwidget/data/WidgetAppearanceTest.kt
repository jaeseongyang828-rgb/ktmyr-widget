package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 위젯별 색·배경 불투명도 (v1.4.0): 위젯마다 고른 값 찾기, 기본값, 저장 형식(JSON) 호환.
 */
class WidgetAppearanceTest {

    private val snapshot = UsageSnapshot(
        phoneMasked = "010-12**-34**",
        partnerName = "핀다이렉트",
        planName = "요금제",
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 25,
        data = Quota(total = 10_000, used = 1_000),
        voice = Quota(total = 100, used = 1),
        sms = Quota(total = 100, used = 1),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    @Test
    fun `테마 색은 12가지이고 이름이 모두 다르다`() {
        val colors = ThemeColor.entries
        assertEquals(12, colors.size)
        assertEquals(colors.size, colors.map { it.name }.distinct().size)
        assertEquals(colors.size, colors.map { it.label }.distinct().size)
        // 밝은 화면과 어두운 화면의 색이 서로 다르고, 같은 계열끼리도 값이 겹치지 않는다
        colors.forEach { assertNotEquals(it.day, it.night) }
        assertEquals(colors.size, colors.map { it.day }.distinct().size)
        assertEquals(colors.size, colors.map { it.night }.distinct().size)
        // 기본값은 예전과 같은 파랑이어야 한다 (업데이트해도 고른 색이 바뀌지 않게)
        assertEquals(ThemeColor.BLUE, ThemeColor.DEFAULT)
    }

    @Test
    fun `고른 색이 없는 위젯은 앱 테마 색을 따른다`() {
        val state = UsageState(snapshot, SyncStatus.OK, widgetColors = mapOf(7 to ThemeColor.PINK))
        val settings = AppSettings(themeColor = ThemeColor.GREEN)
        assertEquals(ThemeColor.PINK.day.toInt(), state.widgetAccent(7, settings).day)
        // 지정이 없는 위젯·위젯 번호가 없는 미리보기는 앱 테마 색
        assertEquals(ThemeColor.GREEN.day.toInt(), state.widgetAccent(8, settings).day)
        assertEquals(ThemeColor.GREEN.day.toInt(), state.widgetAccent(null, settings).day)
    }

    @Test
    fun `불투명도는 지정이 없으면 100, 범위를 벗어난 값은 다듬는다`() {
        val state = UsageState(
            snapshot, SyncStatus.OK,
            widgetOpacities = mapOf(7 to 35, 8 to 150, 9 to -20, 10 to 0),
        )
        assertEquals(100, UsageState().opacityForWidget(7))
        assertEquals(100, state.opacityForWidget(null))
        assertEquals(35, state.opacityForWidget(7))
        assertEquals(100, state.opacityForWidget(8))
        assertEquals(0, state.opacityForWidget(9))
        assertEquals(0, state.opacityForWidget(10))
    }

    @Test
    fun `위젯별 색과 불투명도도 저장 형식으로 바꿨다가 되돌려도 남는다`() {
        val state = UsageState(
            snapshot = snapshot,
            status = SyncStatus.OK,
            widgetColors = mapOf(7 to ThemeColor.INDIGO, 12 to ThemeColor.LIME),
            widgetOpacities = mapOf(7 to 40, 12 to 0),
        )
        val json = UsageStateJson.encode(state)
        // 색은 이름으로 저장한다 (색 목록이 바뀌어도 예전 값을 읽을 수 있게)
        assertTrue(json.contains("\"INDIGO\""))
        val restored = UsageStateJson.decode(json)
        assertEquals(state, restored)
        assertEquals(ThemeColor.INDIGO.day.toInt(), restored.widgetAccent(7, AppSettings(themeColor = ThemeColor.BLUE)).day)
        assertEquals(40, restored.opacityForWidget(7))
        assertEquals(0, restored.opacityForWidget(12))
    }

    @Test
    fun `색과 불투명도가 없던 예전 저장값도 읽는다`() {
        // v1.3.2까지 저장한 JSON에는 widgetColors·widgetOpacities가 없다: 기본값으로 읽어야 저장값이 지워지지 않는다
        val old = """{"snapshot":null,"status":"OK","lines":[],"selectedSeq":null,"widgetLines":{"7":"010-12**-34**"}}"""
        val state = UsageStateJson.decode(old)
        assertEquals(emptyMap<Int, ThemeColor>(), state.widgetColors)
        assertEquals(emptyMap<Int, Int>(), state.widgetOpacities)
        assertEquals(ThemeColor.BLUE.day.toInt(), state.widgetAccent(7, AppSettings(themeColor = ThemeColor.BLUE)).day)
        assertEquals(100, state.opacityForWidget(7))
        assertEquals("010-12**-34**", state.widgetLines[7])
    }
}
