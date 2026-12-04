package io.github.jaeseongyang828.ktmyrwidget.ui

import io.github.jaeseongyang828.ktmyrwidget.data.sampleSnapshot
import io.github.jaeseongyang828.ktmyrwidget.ui.main.HomeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 이용 기간 날짜 칸은 그달 날짜 수만큼 그린다: 2월(28·29일), 31일 달, 달의 첫날·마지막 날 */
class UsagePeriodTest {

    private val zone = ZoneId.of("Asia/Seoul")
    private fun sampleOn(date: LocalDate) = sampleSnapshot(date.atStartOfDay(zone).plusHours(12).toInstant(), zone)

    private fun periodOn(date: LocalDate) = HomeText.period(sampleOn(date), date)

    @Test
    fun `달마다 날짜 수가 맞다`() {
        assertEquals(28, periodOn(LocalDate.of(2027, 2, 10))!!.totalDays)
        assertEquals(29, periodOn(LocalDate.of(2028, 2, 10))!!.totalDays)
        assertEquals(31, periodOn(LocalDate.of(2026, 12, 10))!!.totalDays)
    }

    @Test
    fun `달의 첫날과 마지막 날`() {
        val first = periodOn(LocalDate.of(2026, 11, 1))!!
        assertEquals(1, first.dayNumber)
        assertEquals(29, first.daysLeft)
        val last = periodOn(LocalDate.of(2026, 11, 30))!!
        assertEquals(30, last.dayNumber)
        assertEquals(0, last.daysLeft)
        assertEquals("오늘까지", HomeText.daysLeft(last))
    }

    @Test
    fun `기간 값이 깨졌으면 보여 주지 않는다`() {
        val broken = sampleOn(LocalDate.of(2026, 11, 10)).copy(periodEnd = "말일")
        assertNull(HomeText.period(broken, LocalDate.of(2026, 11, 10)))
    }
}
