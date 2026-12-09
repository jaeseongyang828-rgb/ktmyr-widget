package io.github.jaeseongyang828.ktmyrwidget.data

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 색 고르기 (v1.4.1). 안드로이드에 기대지 않는 계산만 모아 단위 테스트로 확인한다.
 *
 * 색은 ARGB 정수 하나로 저장한다(`AppSettings.customColorArgb`, `UsageState.widgetCustomColors`).
 * 예전 12색(`ThemeColor`)은 이름으로 저장돼 있던 값을 그대로 읽을 수 있게 남겨 두고,
 * 새로 고르는 색은 모두 이 파일의 계산으로 만든다.
 */

/** 흰색. 무지개(색상환) 위에 없는 색이라 빠른 선택에서 따로 둔다 */
val COLOR_WHITE: Int = 0xFFFFFFFF.toInt()

/** 검정. 위젯의 어두운 카드 바탕(0xFF1F242C)과 구분되도록 살짝 푸른 검정을 쓴다 */
val COLOR_BLACK: Int = 0xFF181B20.toInt()

/**
 * HSV → ARGB. 무지개 슬라이더는 채도·밝기를 100%로 두고 색상(Hue)만 바꾼다.
 * @param hueDegrees 0°~360° (360°는 0°와 같은 빨강)
 */
fun hsvToArgb(hueDegrees: Float, saturation: Float = 1f, value: Float = 1f): Int {
    val h = ((hueDegrees % 360f) + 360f) % 360f
    val c = value * saturation
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = value - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/** ARGB의 색상(0°~360°). 회색은 물론이고, 검정에 가까운 색(#FF181B20)처럼 색을 알아볼 수 없을 만큼 어두운 색도 null */
fun hueOf(argb: Int): Float? {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    if (delta == 0) return null
    // 밝기가 아주 낮으면(RGB 최대 48 미만) 색상 이름이 의미가 없다: 슬라이더는 무채색으로 본다
    if (max < MIN_VISIBLE_BRIGHTNESS) return null
    val hue = when (max) {
        r -> 60f * (((g - b).toFloat() / delta) % 6f)
        g -> 60f * ((b - r).toFloat() / delta + 2f)
        else -> 60f * ((r - g).toFloat() / delta + 4f)
    }
    return ((hue % 360f) + 360f) % 360f
}

/** 색상이 있다고 볼 수 있는 최소 밝기(RGB 최댓값). 검정(#FF181B20)은 32라서 여기에 걸린다 */
private const val MIN_VISIBLE_BRIGHTNESS = 48

/**
 * 무지개 슬라이더의 0%~100% ↔ 색.
 *
 * 0%가 빨강, 100%도 빨강이다(빨→주→노→초→파→남→보→빨). 100%를 360°로 두면 0°와 같은 색이라
 * 다시 슬라이더 위치를 계산할 때 왼쪽 끝(0%)으로 튀어서, 100%만 359°를 쓴다.
 */
object Rainbow {
    const val MIN = 0
    const val MAX = 100

    /** 1%가 3.6°라서 색상환 한 바퀴가 슬라이더 끝까지 이어진다 */
    private const val DEGREES_PER_PERCENT = 3.6f

    fun hueAt(percent: Int): Float =
        if (percent >= MAX) 359f else percent.coerceIn(MIN, MAX) * DEGREES_PER_PERCENT

    fun argbAt(percent: Int): Int = hsvToArgb(hueAt(percent))

    /** 그 색이 슬라이더의 몇 % 위치인지. 흰색·검정처럼 무채색이면 null */
    fun percentOf(argb: Int): Int? =
        hueOf(argb)?.let { (it / DEGREES_PER_PERCENT).roundToInt().coerceIn(MIN, MAX) }
}

/**
 * 빠른 선택 9개: 빨·주·노·초·파·남·보 + 흰·검정.
 * 무지개 일곱 색은 슬라이더 위의 한 위치(색상)이고, 흰·검정은 슬라이더로 만들 수 없어 고정값이다.
 */
enum class QuickColor(val label: String, val hue: Int?, val fixedArgb: Int?) {
    RED("빨강", 0, null),
    ORANGE("주황", 30, null),
    YELLOW("노랑", 60, null),
    GREEN("초록", 130, null),
    BLUE("파랑", 240, null),
    NAVY("남색", 275, null),
    PURPLE("보라", 305, null),
    WHITE("흰색", null, 0xFFFFFFFF.toInt()),
    BLACK("검정", null, 0xFF181B20.toInt());

    val argb: Int get() = fixedArgb ?: hsvToArgb(hue!!.toFloat())
}

/**
 * 화면에 보여 줄 색 이름: 빠른 선택과 같은 색이면 그 이름, 예전 12색(v1.4.0)에 있던 색이면 그 이름(업데이트 직후에도
 * 고른 이름이 보이게), 아니면 "무지개 37%".
 */
fun colorNameOf(argb: Int): String =
    QuickColor.entries.firstOrNull { it.argb == argb }?.label
        ?: ThemeColor.entries.firstOrNull { it.day.toInt() == argb || it.night.toInt() == argb }?.label
        ?: Rainbow.percentOf(argb)?.let { "무지개 $it%" }
        ?: "직접 고른 색"

/** WCAG 상대 휘도 (0=검정, 1=흰색). 글자색을 고를 때 쓴다 */
fun relativeLuminance(argb: Int): Double {
    fun channel(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel((argb shr 16) and 0xFF) +
        0.7152 * channel((argb shr 8) and 0xFF) +
        0.0722 * channel(argb and 0xFF)
}

/**
 * 그 색 위에 올릴 글자색(v1.4.1): 고른 색이 밝으면 검정, 어두우면 흰색.
 * 노랑·연두처럼 밝은 색 위의 흰 글자가 안 보이는 것을 막는다. 휘도 0.179가 흰색·검정의 대비가 같아지는 지점이다.
 */
fun textOnArgb(argb: Int): Int = if (relativeLuminance(argb) > 0.179) COLOR_BLACK else COLOR_WHITE
