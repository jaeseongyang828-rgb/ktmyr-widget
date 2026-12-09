package io.github.jaeseongyang828.ktmyrwidget.ui

import io.github.jaeseongyang828.ktmyrwidget.data.Quota
import io.github.jaeseongyang828.ktmyrwidget.data.SyncStatus
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.data.UsageSnapshot
import io.github.jaeseongyang828.ktmyrwidget.data.UsageState
import io.github.jaeseongyang828.ktmyrwidget.data.UsageStateJson
import io.github.jaeseongyang828.ktmyrwidget.data.snapshotForWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UiStateTest {

    private val snapshot = UsageSnapshot(
        phoneMasked = "010-12**-34**", partnerName = "티플러스", planName = "요금제",
        periodStart = "2026.10.01", periodEnd = "2026.10.28", remainDays = 3,
        data = Quota(3044253, 2192504), voice = Quota(3484, 297), sms = Quota(59, 0),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    @Test
    fun `로그인 직후 첫 조회 중이면 로딩`() {
        assertEquals(MainUiState.Loading, toUiState(UsageState(), refreshing = true))
    }

    @Test
    fun `한 번도 조회한 적이 없으면 바로 로그인(첫 실행) 화면`() {
        assertEquals(MainUiState.NeedLogin, toUiState(UsageState(), refreshing = false))
    }

    @Test
    fun `저장된 값이 있으면 새로고침 중에도 바로 보여 준다`() {
        val ui = toUiState(UsageState(snapshot, SyncStatus.OK), refreshing = true)
        assertEquals(MainUiState.Ready(snapshot, refreshing = true), ui)
    }

    @Test
    fun `갱신이 실패해도 이전 값과 오류를 함께 보여 준다`() {
        val ui = toUiState(UsageState(snapshot, SyncStatus.ERROR, "timeout"), refreshing = false)
        assertEquals(MainUiState.Ready(snapshot, error = "timeout"), ui)
    }

    @Test
    fun `저장된 값 없이 실패하면 오류 화면`() {
        val ui = toUiState(UsageState(status = SyncStatus.ERROR, errorMessage = "timeout"), refreshing = false)
        assertEquals(MainUiState.Failed("timeout"), ui)
    }

    @Test
    fun `로그인이 필요하면 로그인 화면, 로그인 직후 조회 중이면 로딩`() {
        val needLogin = UsageState(snapshot, SyncStatus.NEED_LOGIN)
        assertEquals(MainUiState.NeedLogin, toUiState(needLogin, refreshing = false))
        assertEquals(MainUiState.Loading, toUiState(needLogin, refreshing = true))
    }

    @Test
    fun `저장 형식(JSON)으로 바꿨다가 되돌려도 같은 값`() {
        val state = UsageState(snapshot, SyncStatus.ERROR, "timeout")
        val json = UsageStateJson.encode(state)
        assertTrue(json.contains("\"fetchedAt\":1793000000000"))
        assertEquals(state, UsageStateJson.decode(json))
    }

    private val lines = listOf(
        UsageLine(seq = "1", phoneMasked = "010-11**-11**", planName = "요금제 A", primary = true),
        UsageLine(seq = "2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
    )

    @Test
    fun `회선 목록과 고른 회선을 화면 상태로 넘긴다`() {
        val stored = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedSeq = "2")
        val ui = toUiState(stored, refreshing = false)
        assertEquals(MainUiState.Ready(snapshot, lines = lines, selectedSeq = "2"), ui)
        assertEquals("2", (ui as MainUiState.Ready).selectedSeq)
    }

    @Test
    fun `고른 회선이 목록에서 사라졌으면 첫 회선을 보여 준다`() {
        val stored = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedSeq = "GONE")
        val ui = toUiState(stored, refreshing = false) as MainUiState.Ready
        assertEquals("1", ui.selectedSeq)
        assertEquals("1", stored.activeLine?.seq)
    }

    @Test
    fun `회선 목록도 저장 형식으로 바꿨다가 되돌려도 같은 값`() {
        val state = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedSeq = "2")
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `회선 목록이 없던 예전 저장값도 읽는다`() {
        val json = UsageStateJson.encode(UsageState(snapshot, SyncStatus.OK))
        val state = UsageStateJson.decode(json)
        assertEquals(emptyList<UsageLine>(), state.lines)
        assertNull(state.selectedSeq)
    }

    @Test
    fun `사업자 이름이 없던 예전 회선 목록도 읽는다`() {
        // v1.1.3까지 저장한 JSON에는 partnerName이 없다. 기본값(null)으로 읽어야 저장값이 지워지지 않는다
        val old = """{"snapshot":null,"status":"OK","lines":[{"seq":"1","phoneMasked":"010-11**-11**","planName":"요금제 A","primary":true,"authenticated":true}],"selectedSeq":"1"}"""
        val state = UsageStateJson.decode(old)
        assertEquals(1, state.lines.size)
        assertNull(state.lines.single().partnerName)
        assertEquals("요금제 A", state.lines.single().planName)
    }

    @Test
    fun `회선의 사업자 이름도 저장 형식으로 바꿨다가 되돌려도 남는다`() {
        val withPartner = lines.mapIndexed { index, line -> line.copy(partnerName = if (index == 0) "핀다이렉트" else "쉐이크모바일") }
        val state = UsageState(snapshot, SyncStatus.OK, lines = withPartner, selectedSeq = "2")
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `위젯별 회선과 회선별 사용량도 저장 형식으로 바꿨다가 되돌려도 남는다`() {
        // v1.2.0: 위젯 번호(Int) → 회선 번호, 회선 번호 → 그 회선의 스냅샷
        val other = snapshot.copy(phoneMasked = "010-22**-22**", partnerName = "쉐이크모바일")
        val state = UsageState(
            snapshot = snapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            lineSnapshots = mapOf("010-22**-22**" to other),
            widgetLines = mapOf(7 to "010-22**-22**", 12 to "010-11**-11**"),
        )
        val restored = UsageStateJson.decode(UsageStateJson.encode(state))
        assertEquals(state, restored)
        assertEquals(other, restored.snapshotForWidget(7))
    }

    @Test
    fun `위젯별 회선이 없던 예전 저장값도 읽는다`() {
        // v1.1.x가 저장한 JSON에는 lineSnapshots·widgetLines가 없다. 기본값(빈 map)으로 읽어야 저장값이 지워지지 않는다
        val old = """{"snapshot":null,"status":"OK","lines":[],"selectedSeq":null}"""
        val state = UsageStateJson.decode(old)
        assertEquals(emptyMap<String, UsageSnapshot>(), state.lineSnapshots)
        assertEquals(emptyMap<Int, String>(), state.widgetLines)
        // v1.3.0에서 더한 값도 기본값(빈 값)으로 읽어야 한다
        assertEquals(emptyMap<Int, Set<String>>(), state.widgetRefreshLines)
        assertEquals(emptySet<String>(), state.refreshingLines)
    }

    @Test
    fun `위젯별 새로고침 회선과 갱신 중 회선도 저장 형식으로 바꿨다가 되돌려도 남는다`() {
        // v1.3.0: 위젯 번호(Int) → 새로고침할 회선 번호들, 갱신 중 표시할 회선 번호
        val state = UsageState(
            snapshot = snapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            widgetLines = mapOf(7 to "010-22**-22**"),
            widgetRefreshLines = mapOf(7 to setOf("010-22**-22**", "010-11**-11**"), 12 to setOf("010-11**-11**")),
            refreshingLines = setOf("010-22**-22**"),
        )
        val restored = UsageStateJson.decode(UsageStateJson.encode(state))
        assertEquals(state, restored)
        assertEquals(setOf("010-22**-22**", "010-11**-11**"), restored.widgetRefreshLines[7])
    }
}
