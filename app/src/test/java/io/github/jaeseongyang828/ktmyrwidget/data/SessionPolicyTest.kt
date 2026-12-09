package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 로그인 유지 규칙 (v1.4.0): 조회 전 선연장 간격, 안전망 알람 간격, 오프라인 재시도 한도.
 */
class SessionPolicyTest {

    private val minute = 60_000L

    @Test
    fun `마지막 연장에서 15분이 지나야 조회 전에 미리 연장한다`() {
        val now = 1_000_000_000_000L
        assertFalse(SessionPolicy.shouldExtend(now, now))
        assertFalse(SessionPolicy.shouldExtend(now, now + 14 * minute))
        assertTrue(SessionPolicy.shouldExtend(now, now + 15 * minute))
        assertTrue(SessionPolicy.shouldExtend(now, now + 40 * minute))
    }

    @Test
    fun `시계가 뒤로 돌아가도 안전하게 연장한다`() {
        val now = 1_000_000_000_000L
        assertTrue(SessionPolicy.shouldExtend(now, now - 5 * minute))
    }

    @Test
    fun `안전망 알람은 20분에서 25분 사이로 맞춘다`() {
        val random = Random(7)
        repeat(1_000) {
            val delay = SessionPolicy.nextAlarmDelayMillis(random)
            assertTrue("20분 이상: $delay", delay >= 20 * minute)
            assertTrue("25분 이하: $delay", delay <= 25 * minute)
        }
    }

    @Test
    fun `네트워크 실패 재시도는 연장한 지 한 시간까지`() {
        val now = 1_000_000_000_000L
        assertTrue(SessionPolicy.shouldRetryAlarm(now, now + 5 * minute))
        assertTrue(SessionPolicy.shouldRetryAlarm(now, now + 59 * minute))
        assertFalse(SessionPolicy.shouldRetryAlarm(now, now + 60 * minute))
        assertFalse(SessionPolicy.shouldRetryAlarm(now, now + 3 * 60 * minute))
    }

    @Test
    fun `알람 재시도 간격은 5분`() {
        assertEquals(5 * minute, SessionPolicy.ALARM_RETRY_MILLIS)
    }
}
