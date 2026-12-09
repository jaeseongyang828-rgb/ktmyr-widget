package io.github.jaeseongyang828.ktmyrwidget.data

/**
 * 화면·위젯에 그릴 강조색 한 쌍 (v1.4.1).
 *
 * - [custom]이면 사용자가 직접 고른 색 하나를 밝은 화면·어두운 화면 모두에 **그대로** 쓴다.
 *   (흰색 `#FFFFFFFF`나 검정 `#FF181B20`을 골라도 그 색으로 그린다)
 * - [custom]이 아니면 예전 12색(`ThemeColor`)의 day/night 한 쌍이다.
 *
 * 글자가 이 색 위에 올라가는 곳(버튼·배지)은 [textOnArgb]로 흰/검정을 골라 읽히게 한다.
 */
data class Accent(val day: Int, val night: Int, val custom: Boolean = false) {

    /** 지금 화면(밝게·어둡게)에서 쓸 색 */
    fun inTheme(dark: Boolean): Int = if (dark) night else day
}

/** 앱 화면의 강조색: 직접 고른 색이 있으면 그것, 없으면 예전 12색의 테마 색 */
fun AppSettings.accent(): Accent =
    customColorArgb?.let { Accent(it, it, custom = true) }
        ?: Accent(themeColor.day.toInt(), themeColor.night.toInt())

/**
 * 위젯 하나에 그릴 강조색 (우선순위, v1.4.1):
 * 1. 이 위젯에서 직접 고른 색(`widgetCustomColors`)
 *   2. 이 위젯에서 예전에 고른 12색(`widgetColors`, v1.4.0)
 *   3. 앱에서 직접 고른 색(`settings.customColorArgb`)
 *   4. 앱 테마 색(`settings.themeColor`)
 */
fun UsageState.widgetAccent(appWidgetId: Int?, settings: AppSettings): Accent {
    if (appWidgetId != null) {
        widgetCustomColors[appWidgetId]?.let { return Accent(it, it, custom = true) }
        widgetColors[appWidgetId]?.let { return Accent(it.day.toInt(), it.night.toInt()) }
    }
    return settings.accent()
}
