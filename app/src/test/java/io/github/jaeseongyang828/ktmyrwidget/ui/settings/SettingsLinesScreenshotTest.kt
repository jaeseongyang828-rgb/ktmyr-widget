package io.github.jaeseongyang828.ktmyrwidget.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.screenshot.ScreenshotTest
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * 설정 화면 '회선' 분음의 모양 확인용 스냅숏 (v1.4.3).
 * 회선 고르기 시트·위젯 설정과 같은 손잡이(≡)가 줄 오른쪽에 붙어 이름·번호를 밀어내거나 잘리지 않는지 본다.
 * 끌어서 자리를 바꾸는 동작 자체는 기기에서 확인해야 한다.
 */
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class SettingsLinesScreenshotTest : ScreenshotTest() {

    private val lines = listOf(
        UsageLine(seq = "0", phoneMasked = "010-12**-34**", planName = "L.POINT 스마트", partnerName = "핀다이렉트", primary = true),
        UsageLine(seq = "1", phoneMasked = "010-56**-78**", planName = "5G 데이터 15GB+", partnerName = "쉐이크모바일"),
        UsageLine(seq = "2", phoneMasked = "010-90**-11**", planName = "LTE 7GB+", partnerName = "프리티", authenticated = false),
    )

    @Test
    fun `설정 회선 목록 - 밝은 화면`() {
        showSection(dark = false, name = "ktmyr-widget-1.4.3-settings-lines")
    }

    @Test
    fun `설정 회선 목록 - 어두운 화면`() {
        showSection(dark = true, name = "ktmyr-widget-1.4.3-settings-lines-dark")
    }

    private fun showSection(dark: Boolean, name: String) {
        show(dark = dark) {
            Column(Modifier.fillMaxWidth().background(KtmyrTheme.colors.bg).padding(20.dp)) {
                SectionTitle("회선")
                LineSettingsSection(
                    lines = lines,
                    checkedSeq = lines.first().seq,
                    onSelectLine = {},
                    onReorderLines = {},
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        shot(name)
    }
}
