package io.github.jaeseongyang828.ktmyrwidget.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import kotlinx.coroutines.launch

// 위젯 목록의 항목 하나 = 수신기 하나 + 메타데이터 XML 하나 (매니페스트에 각각 등록).
// 세 수신기 모두 같은 위젯(UsageWidget)을 쓴다. 차이는 처음 놓이는 크기와 목록의 이름·미리보기뿐이고,
// 놓은 뒤 크기를 바꾸면 모양이 크기에 맞게 바뀐다 (2×2를 넓히면 막대 세 줄 모양).
// 수신기 클래스 이름을 바꾸거나 지우면 이미 홈 화면에 놓인 그 위젯이 사라지므로 주의한다.

/**
 * 위젯 수신기 공통: 위젯이 홈 화면에서 지워지면 그 위젯에 지정해 둔 회선과
 * ↻ 로 함께 새로고침할 회선 목록, 이 위젯만의 색·배경 불투명도, 직접 적은 표시 이름도 같이 지운다
 * (v1.2.0, v1.3.0, v1.4.0, v1.4.1, v1.4.5).
 * 남겨 두면 나중에 시스템이 같은 appWidgetId를 새 위젯에 다시 줄 때 엉뚱한 회선·색이 보일 수 있다.
 */
abstract class LineAwareWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = UsageWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.applicationContext as? KtmyrApp ?: return
        // 수신기는 오래 살 수 없어서 앱 프로세스 범위의 코루틴에 맡긴다 (지우지 못해도 위젯을 새로 놓을 때
        // 회선 선택 화면에서 다시 지정되므로 화면이 잘못된 채로 남지는 않는다)
        app.appScope.launch {
            runCatching {
                app.container.usageStore.update { state ->
                    val removed = appWidgetIds.toSet()
                    state.copy(
                        widgetLines = state.widgetLines.filterKeys { it !in removed },
                        widgetRefreshLines = state.widgetRefreshLines.filterKeys { it !in removed },
                        widgetColors = state.widgetColors.filterKeys { it !in removed },
                        widgetOpacities = state.widgetOpacities.filterKeys { it !in removed },
                        widgetCustomColors = state.widgetCustomColors.filterKeys { it !in removed },
                        widgetCustomNames = state.widgetCustomNames.filterKeys { it !in removed },
                    )
                }
            }.onFailure { Log.w("KtmyrWidget", "widget line cleanup failed", it) }
        }
    }
}

/** 1×1: 데이터 고리 */
class TinyWidgetReceiver : LineAwareWidgetReceiver()

/** 2×1: 고리와 데이터 남은 양 */
class CompactWidgetReceiver : LineAwareWidgetReceiver()

/** 2×2: 데이터 크게 + 음성·문자 */
class SquareWidgetReceiver : LineAwareWidgetReceiver()

val allWidgetReceivers = listOf(
    TinyWidgetReceiver::class,
    CompactWidgetReceiver::class,
    SquareWidgetReceiver::class,
)
