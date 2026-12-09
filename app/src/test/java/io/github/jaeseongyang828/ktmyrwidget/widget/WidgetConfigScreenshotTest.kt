package io.github.jaeseongyang828.ktmyrwidget.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jaeseongyang828.ktmyrwidget.data.AppSettings
import io.github.jaeseongyang828.ktmyrwidget.data.QuickColor
import io.github.jaeseongyang828.ktmyrwidget.data.Rainbow
import io.github.jaeseongyang828.ktmyrwidget.data.SyncStatus
import io.github.jaeseongyang828.ktmyrwidget.data.ThemeColor
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.data.UsageState
import io.github.jaeseongyang828.ktmyrwidget.data.sampleSnapshot
import io.github.jaeseongyang828.ktmyrwidget.screenshot.ScreenshotTest
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.ThemeColorPicker
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * 색 고르기와 위젯 설정 화면의 모양 확인용 스냅숏 (v1.4.1).
 * 9개 버튼과 무지개 슬라이더가 한 화면에서 겹치거나 잘리지 않는지, 고른 색이 미리보기에 반영되는지 본다.
 * 기기 없이 그리는 그림이라 실제 런처 위젯의 투명도는 확인하지 못한다.
 */
@Config(qualifiers = "w390dp-h1700dp-xhdpi")
class WidgetConfigScreenshotTest : ScreenshotTest() {

    private val lines = listOf(
        UsageLine(seq = "1", phoneMasked = "010-12**-34**", planName = "5G 데이터 15GB+", partnerName = "핀다이렉트", primary = true),
        UsageLine(seq = "2", phoneMasked = "010-56**-78**", planName = "LTE 7GB+", partnerName = "쉐이크모바일"),
    )

    @Test
    fun `위젯 설정 - 색과 불투명도`() {
        val state = UsageState(
            snapshot = sampleSnapshot(),
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            widgetLines = mapOf(5 to "010-12**-34**"),
            // 이 위젯만 노랑으로, 배경은 45%로 골라 둔 상태
            widgetCustomColors = mapOf(5 to QuickColor.YELLOW.argb),
            widgetOpacities = mapOf(5 to 45),
        )
        show {
            WidgetConfigScreen(
                state = state,
                appWidgetId = 5,
                appSettings = AppSettings(themeColor = ThemeColor.BLUE, customColorArgb = Rainbow.argbAt(60)),
                onSave = { _, _, _, _, _, _ -> },
                onOpenApp = { _, _, _, _ -> },
            )
        }
        shot("widget_config_appearance")
    }

    @Test
    fun `위젯 설정 - 앱 색 따라가기`() {
        val state = UsageState(
            snapshot = sampleSnapshot(),
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            widgetLines = mapOf(5 to "010-12**-34**"),
        )
        show {
            WidgetConfigScreen(
                state = state,
                appWidgetId = 5,
                appSettings = AppSettings(themeColor = ThemeColor.BLUE),
                onSave = { _, _, _, _, _, _ -> },
                onOpenApp = { _, _, _, _ -> },
            )
        }
        shot("widget_config_follow_app")
    }

    @Test
    fun `색 고르기 - 밝은 화면`() {
        showPicker(dark = false, name = "theme_color_picker")
    }

    @Test
    fun `색 고르기 - 어두운 화면`() {
        showPicker(dark = true, name = "theme_color_picker_dark")
    }

    private fun showPicker(dark: Boolean, name: String) {
        show(dark = dark) {
            Column(Modifier.fillMaxWidth().background(KtmyrTheme.colors.bg).padding(20.dp)) {
                ThemeColorPicker(selectedArgb = Rainbow.argbAt(37), onSelect = {})
            }
        }
        shot(name)
    }
}
