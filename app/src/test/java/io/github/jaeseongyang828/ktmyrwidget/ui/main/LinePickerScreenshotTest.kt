package io.github.jaeseongyang828.ktmyrwidget.ui.main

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
 * 회선 고르기 시트의 모양 확인용 스냅숏 (v1.4.2).
 * 줄 오른쪽의 순서 바꾸기 손잡이(≡)가 글자를 밀어내거나 잘리지 않는지, 대표번호·인증 필요 표시가
 * 함께 보이는지 확인한다. 끌어서 자리를 바꾸는 동작 자체는 기기에서 확인해야 한다.
 */
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class LinePickerScreenshotTest : ScreenshotTest() {

    private val lines = listOf(
        UsageLine(seq = "0", phoneMasked = "010-12**-34**", planName = "L.POINT 스마트", partnerName = "핀다이렉트", primary = true),
        UsageLine(seq = "1", phoneMasked = "010-56**-78**", planName = "5G 데이터 15GB+", partnerName = "쉐이크모바일"),
        UsageLine(seq = "2", phoneMasked = "010-90**-11**", planName = "LTE 7GB+", partnerName = "프리티", authenticated = false),
    )

    @Test
    fun `회선 선택 - 밝은 화면`() {
        showLinePicker(dark = false, name = "ktmyr-widget-1.4.2-picker")
    }

    @Test
    fun `회선 선택 - 어두운 화면`() {
        showLinePicker(dark = true, name = "ktmyr-widget-1.4.2-picker-dark")
    }

    private fun showLinePicker(dark: Boolean, name: String) {
        show(dark = dark) {
            Column(Modifier.fillMaxWidth().background(KtmyrTheme.colors.bg).padding(vertical = 16.dp)) {
                LinePickerContent(
                    lines = lines,
                    checkedSeq = lines.first().seq,
                    onPick = {},
                    onReorder = {},
                )
            }
        }
        shot(name)
    }
}
