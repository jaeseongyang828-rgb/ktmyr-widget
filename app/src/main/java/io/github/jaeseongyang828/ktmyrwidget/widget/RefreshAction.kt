package io.github.jaeseongyang828.ktmyrwidget.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp

/**
 * 위젯의 새로고침 버튼. 직접 조회하지 않고, 그 위젯이 설정에서 체크해 둔 회선들만 새로고침하도록
 * "갱신 중" 표시와 백그라운드 작업 예약만 한다 (위젯 콜백은 실행 시간이 짧다).
 *
 * v1.3.0: 누른 위젯의 appWidgetId를 함께 넘겨, 회선이 여러 개일 때도 그 위젯의 회선만 받는다.
 */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as KtmyrApp
        // 이 버튼을 그린 위젯의 번호. 위젯마다 체크해 둔 회선(widgetRefreshLines)을 찾는 키다
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        }.getOrNull()
        app.container.usageSync.requestWidgetRefresh(appWidgetId)
    }
}
