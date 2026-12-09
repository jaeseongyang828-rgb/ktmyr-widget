package io.github.jaeseongyang828.ktmyrwidget.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.forEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jaeseongyang828.ktmyrwidget.data.QuickColor
import io.github.jaeseongyang828.ktmyrwidget.data.Rainbow
import io.github.jaeseongyang828.ktmyrwidget.data.colorNameOf
import io.github.jaeseongyang828.ktmyrwidget.data.hsvToArgb
import kotlin.math.roundToInt

/**
 * 색 고르기 (v1.4.1). 앱 설정·첫 실행 안내·위젯 설정이 함께 쓴다.
 *
 * 1. 빠른 선택 9개: 빨 · 주 · 노 · 초 · 파 · 남 · 보 · 흰 · 검정 (동그라미, 고른 색에는 테두리)
 * 2. 무지개 슬라이더 0%~100%: 빨→주→노→초→파→남→보→빨 색상환을 따라가며 그 사이 색을 미세하게 조율한다.
 *    빠른 선택의 빨~보를 누르면 슬라이더도 그 위치로 함께 움직인다(위치는 고른 색에서 계산한다).
 *
 * 흰·검정은 색상이 없어 슬라이더 위치가 없으므로, 그때는 슬라이더 옆에 "무채색"이라고 적는다.
 */
@Composable
fun ThemeColorPicker(
    selectedArgb: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 첫 실행 안내처럼 자리가 좁은 곳에서는 슬라이더를 빼고 9개 버튼만 쓸 수 있다 */
    showSlider: Boolean = true,
) {
    val colors = KtmyrTheme.colors
    Column(modifier) {
        QuickColorRow(selectedArgb = selectedArgb, onSelect = onSelect)
        if (showSlider) {
            Spacer(Modifier.height(8.dp))
            val percent = Rainbow.percentOf(selectedArgb)
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RainbowColorSlider(
                    percent = percent ?: 0,
                    onPercentChange = { onSelect(Rainbow.argbAt(it)) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (percent != null) "$percent%" else "무채색",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.text,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(42.dp),
                )
            }
            Text(
                "고른 색: ${colorNameOf(selectedArgb)}",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.sub,
                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
            )
        }
    }
}

/** 빨·주·노·초·파·남·보·흰·검정 동그라미. 한 줄에 5개씩 두 줄로 놓는다(좁은 폰에서도 잘리지 않게) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickColorRow(selectedArgb: Int, onSelect: (Int) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        maxItemsInEachRow = QuickColorRowColumns,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        QuickColor.entries.forEach { color ->
            ColorChip(color, selected = color.argb == selectedArgb, onClick = { onSelect(color.argb) })
        }
    }
}

/** 첫 줄에 놓는 동그라미 수 (9개라 5+4) */
private const val QuickColorRowColumns = 5

@Composable
private fun ColorChip(color: QuickColor, selected: Boolean, onClick: () -> Unit) {
    val colors = KtmyrTheme.colors
    val fill = Color(color.argb)
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .semantics { contentDescription = color.label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(if (selected) 32.dp else 26.dp)
                .then(if (selected) Modifier.border(2.dp, colors.text, CircleShape) else Modifier)
                .padding(if (selected) 3.dp else 0.dp)
                // 흰색·검정 동그라미는 바탕과 구분되지 않아서(특히 어두운 화면의 검정) 얇은 테두리를 둔다
                .then(
                    if (color == QuickColor.WHITE || color == QuickColor.BLACK) {
                        Modifier.border(1.dp, colors.line, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .clip(CircleShape)
                .background(fill),
        )
    }
}

/**
 * 무지개 색상 슬라이더 (v1.4.1). 빨→주→노→초→파→남→보→빨 그라데이션 위를 끌어 0%~100%를 고른다.
 * 누르기와 끌기 모두 한 곳에서 처리하고, 지금 색으로 칠한 동그라미 손잡이를 그 위에 둔다.
 */
@Composable
fun RainbowColorSlider(
    percent: Int,
    onPercentChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KtmyrTheme.colors
    val stops = remember { rainbowStops() }
    val value = percent.coerceIn(Rainbow.MIN, Rainbow.MAX)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = "무지개 색상 슬라이더"
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), Rainbow.MIN.toFloat()..Rainbow.MAX.toFloat())
                setProgress { target ->
                    onPercentChange(target.roundToInt().coerceIn(Rainbow.MIN, Rainbow.MAX))
                    true
                }
            }
            .pointerInput(Unit) {
                fun report(x: Float) {
                    val radius = ThumbRadius.toPx()
                    val usable = (size.width - radius * 2).coerceAtLeast(1f)
                    val fraction = ((x - radius) / usable).coerceIn(0f, 1f)
                    onPercentChange((fraction * Rainbow.MAX).roundToInt().coerceIn(Rainbow.MIN, Rainbow.MAX))
                }
                forEachGesture {
                    awaitPointerEventScope {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        report(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            report(change.position.x)
                            change.consume()
                        }
                    }
                }
            },
    ) {
        val radius = ThumbRadius.toPx()
        val trackHeight = TrackHeight.toPx()
        val usable = (size.width - radius * 2).coerceAtLeast(1f)
        val top = (size.height - trackHeight) / 2f
        drawRoundRect(
            brush = Brush.horizontalGradient(*stops.toTypedArray()),
            topLeft = Offset(radius, top),
            size = Size(usable, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f),
        )
        // 손잡이: 지금 고른 색 동그라미. 흰·검정도 배경과 구분되게 흰 바탕 + 얇은 테두리를 둔다
        val center = Offset(radius + usable * (value / Rainbow.MAX.toFloat()), size.height / 2f)
        drawCircle(Color.White, radius = radius, center = center)
        drawCircle(Color(Rainbow.argbAt(value)), radius = radius - 3.dp.toPx(), center = center)
        drawCircle(colors.text.copy(alpha = 0.28f), radius = radius, center = center, style = Stroke(1.5.dp.toPx()))
    }
}

private val ThumbRadius = 11.dp
private val TrackHeight = 14.dp

/** 무지개 그라데이션의 색 정지점. 30°마다(13개) 넣어 색이 자연스럽게 이어진다 */
private fun rainbowStops(): List<Pair<Float, Color>> =
    (0..12).map { step -> (step / 12f) to Color(hsvToArgb((step * 30).toFloat().coerceAtMost(359f))) }
