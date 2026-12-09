package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshPolicyTest {

    private val second = 1_000L
    private val now = 1_800_000_000_000L

    @Test
    fun `새로고침은 3초에 한 번만 받는다`() {
        assertTrue(RefreshPolicy.canRequest(null, now))
        assertFalse(RefreshPolicy.canRequest(now - 1 * second, now))
        assertFalse(RefreshPolicy.canRequest(now - 2 * second, now))
        assertTrue(RefreshPolicy.canRequest(now - 3 * second, now))
        assertTrue(RefreshPolicy.canRequest(now - 60 * second, now))
    }

    @Test
    fun `시계가 뒤로 돌아가도 새로고침을 막지 않는다`() {
        assertTrue(RefreshPolicy.canRequest(now + 30 * second, now))
    }

    @Test
    fun `갱신 중 표시는 2분이 지나면 끝난 것으로 본다`() {
        assertFalse(RefreshPolicy.isRefreshing(null, now))
        assertTrue(RefreshPolicy.isRefreshing(now - 119 * second, now))
        assertFalse(RefreshPolicy.isRefreshing(now - 120 * second, now))
        assertFalse(RefreshPolicy.isRefreshing(now + 10 * second, now))
    }

    @Test
    fun `갱신을 마칠 때는 내가 건 갱신 중 표시만 지운다`() {
        val started = now - 5 * second
        val newer = now
        // 내가 건 표시 → 지운다
        assertNull(RefreshPolicy.clearRefreshing(started, started))
        // 그 사이 사용자가 다시 눌러 새로 건 표시 → 그 요청이 지우도록 남긴다
        assertEquals(newer, RefreshPolicy.clearRefreshing(newer, started))
        // 이미 지워져 있으면 그대로 둔다
        assertNull(RefreshPolicy.clearRefreshing(null, started))
        // 내가 건 표시가 아니었으면(조회만 하고 화면 표시는 없던 경우) 새 표시를 지우지 않는다
        assertEquals(newer, RefreshPolicy.clearRefreshing(newer, null))
    }

    @Test
    fun `갱신 중 표시가 안전 시간을 넘기면 위젯이 스스로 벗어난다`() {
        // 한 번의 갱신 최대 시간(조회 25초 + 위젯 회선 45초)보다 넉넉하고, 무한정 남지 않는다
        val longAgo = now - 121 * second
        assertFalse(RefreshPolicy.isRefreshing(longAgo, now))
        assertTrue(RefreshPolicy.isRefreshing(now - 70 * second, now))
    }

    @Test
    fun `새 항목이 없던 예전 저장 형식도 읽는다`() {
        val state = UsageStateJson.decode("""{"status":"OK","errorMessage":null}""")
        assertEquals(SyncStatus.OK, state.status)
        assertNull(state.refreshingSince)
        assertNull(state.lastRequestedAt)
    }
}
