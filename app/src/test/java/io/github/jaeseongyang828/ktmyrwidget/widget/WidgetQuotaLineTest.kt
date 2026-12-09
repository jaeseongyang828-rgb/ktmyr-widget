package io.github.jaeseongyang828.ktmyrwidget.widget

import io.github.jaeseongyang828.ktmyrwidget.data.Quota
import io.github.jaeseongyang828.ktmyrwidget.data.UsageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** 위젯의 음성·문자·부가통화 줄 순서와 이름 (알닷 위젯과 같은 형식) */
class WidgetQuotaLineTest {

    private fun minutes(remaining: Long, used: Long) = Quota(total = remaining + used, used = used)

    private fun snapshot(video: Quota?) = UsageSnapshot(
        phoneMasked = "010-12**-34**",
        partnerName = "마이알뜰폰",
        planName = "5G 데이터 15GB+",
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 26,
        data = Quota(total = 15L * 1024 * 1024, used = 3L * 1024 * 1024),
        voice = minutes(remaining = 213L * 60, used = 87L * 60),
        video = video,
        sms = Quota(total = 100, used = 12),
        fetchedAt = Instant.parse("2026-12-05T03:00:00Z"),
    )

    @Test
    fun `줄 순서는 음성 문자 부가통화`() {
        val lines = quotaLines(snapshot(minutes(remaining = 88L * 60, used = 12L * 60)))
        assertEquals(listOf("음성", "문자", "부가통화"), lines.map { it.label })
    }

    @Test
    fun `부가통화가 없는 요금제는 음성 문자 두 줄`() {
        assertEquals(listOf("음성", "문자"), quotaLines(snapshot(null)).map { it.label })
    }

    @Test
    fun `부가통화 줄은 영상통화 사용량을 분으로 쓴다`() {
        val addon = quotaLines(snapshot(minutes(remaining = 88L * 60, used = 12L * 60))).last()
        assertEquals("부가통화", addon.label)
        assertEquals("88분", addon.remaining)
        assertEquals("12분", addon.used)
    }

    @Test
    fun `부가통화 줄은 높이가 낮은 2x2에서 빼도 순서가 그대로`() {
        val lines = quotaLines(snapshot(minutes(remaining = 88L * 60, used = 12L * 60)), includeAddon = false)
        assertEquals(listOf("음성", "문자"), lines.map { it.label })
    }
}
