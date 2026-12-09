package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/**
 * 위젯을 눌러 앱을 열 때 그 위젯의 회선으로 화면을 바꾸는 규칙 (v1.2.2).
 * 이미 받아 둔 사용량이 있으면 네트워크를 기다리지 않고 그 값으로 바꾼다.
 */
class WidgetOpenLineTest {

    private fun snapshot(phone: String?, plan: String = "요금제", used: Long = 1_000) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = "핀다이렉트",
        planName = plan,
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 26,
        data = Quota(total = 10_000, used = used),
        voice = Quota(total = 100, used = 1),
        sms = Quota(total = 100, used = 1),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private val lines = listOf(
        UsageLine(seq = "1", phoneMasked = "010-11**-11**", planName = "요금제 A", primary = true),
        UsageLine(seq = "2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine(seq = "3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    private val mainSnapshot = snapshot("010-11**-11**")
    private val otherSnapshot = snapshot("010-22**-22**", plan = "요금제 B", used = 5_000)

    /** 앱은 1번 회선을 보고 있고, 위젯이 지정한 2번 회선의 사용량도 받아 둔 상태 */
    private val state = UsageState(
        snapshot = mainSnapshot,
        status = SyncStatus.OK,
        lines = lines,
        selectedSeq = "1",
        lineSnapshots = mapOf("010-22**-22**" to otherSnapshot),
    )

    @Test
    fun `받아 둔 값이 있으면 그 회선과 사용량으로 바로 바꾼다`() {
        val opened = state.showingLine("010-22**-22**")!!
        assertEquals("2", opened.selectedSeq)
        assertEquals(otherSnapshot, opened.snapshot)
        // 조회 결과가 아니므로 받은 시각은 그대로다
        assertEquals(otherSnapshot.fetchedAt, opened.snapshot?.fetchedAt)
    }

    @Test
    fun `번호의 공백이 달라도 같은 회선으로 찾는다`() {
        val opened = state.showingLine(" 010-22**-22** ")!!
        assertEquals("2", opened.selectedSeq)
        assertEquals(otherSnapshot, opened.snapshot)
    }

    @Test
    fun `앱에서 고른 회선이면 따로 받아 둔 값이 없어도 그 값으로 바꾼다`() {
        val opened = state.showingLine("010-11**-11**")!!
        assertEquals("1", opened.selectedSeq)
        assertEquals(mainSnapshot, opened.snapshot)
    }

    @Test
    fun `지금 보여 주는 값이 그 회선 것이면 그것을 먼저 쓴다`() {
        // 위젯이 그릴 값을 고르는 순서(snapshotForWidget)와 같다: 화면 값이 그 회선이면 그 값이 가장 새롭다
        val fresher = mainSnapshot.copy(fetchedAt = Instant.ofEpochMilli(1_794_000_000_000))
        val opened = state.copy(snapshot = fresher, lineSnapshots = mapOf("010-11**-11**" to mainSnapshot))
            .showingLine("010-11**-11**")!!
        assertEquals(fresher, opened.snapshot)
    }

    @Test
    fun `회선 구분값이 비어 있는 줄이면 고른 회선은 그대로 둔다`() {
        val blankSeq = state.copy(
            lines = listOf(UsageLine(seq = "", phoneMasked = "010-22**-22**")),
        )
        val opened = blankSeq.showingLine("010-22**-22**")!!
        assertEquals("1", opened.selectedSeq)
        assertEquals(otherSnapshot, opened.snapshot)
    }

    @Test
    fun `받아 둔 값이 없는 회선은 바꾸지 않는다`() {
        assertNull(state.showingLine("010-33**-33**"))
    }

    @Test
    fun `번호가 없으면 아무것도 바꾸지 않는다`() {
        assertNull(state.showingLine(null))
        assertNull(state.showingLine("   "))
    }

    @Test
    fun `회선 목록에 없는 번호라도 받아 둔 값이 있으면 그 값을 보여 준다`() {
        // 목록에서 사라졌으면 고른 seq는 바뀔 수 없으니 그대로 두고, 사용량만 그 회선 값으로 바꾼다
        val cached = state.copy(lines = emptyList())
        val opened = cached.showingLine("010-22**-22**")!!
        assertEquals(otherSnapshot, opened.snapshot)
        assertEquals("1", opened.selectedSeq)
    }

    @Test
    fun `다른 상태는 그대로 두고 고른 회선과 사용량만 바꾼다`() {
        val opened = state.copy(status = SyncStatus.ERROR, errorMessage = "timeout")
            .showingLine("010-22**-22**")!!
        assertEquals(SyncStatus.ERROR, opened.status)
        assertEquals("timeout", opened.errorMessage)
        assertEquals(lines, opened.lines)
        // 바꾸기 전에 보여 주던 회선의 값은 그 회선을 지정한 위젯이 계속 그릴 수 있게 남는다 (v1.2.3)
        assertEquals(mainSnapshot, opened.lineSnapshots["010-11**-11**"])
        assertEquals(otherSnapshot, opened.lineSnapshots["010-22**-22**"])
    }

    @Test
    fun `앱이 보던 회선을 위젯이 지정해 두었으면 그 값도 남겨 그 위젯이 그대로 보여 준다`() {
        // 7번 위젯은 1번 회선을 지정했는데, 그 값은 앱이 보고 있던 snapshot에만 있던 상태
        val before = state.copy(widgetLines = mapOf(7 to "010-11**-11**", 8 to "010-22**-22**"))
        assertNull(before.lineSnapshot("010-11**-11**"))
        val opened = before.showingLine("010-22**-22**")!!
        // 앱은 2번 회선으로 바뀌었지만 7번 위젯은 1번 회선 값을 잃지 않는다
        assertEquals("2", opened.selectedSeq)
        assertEquals(mainSnapshot, opened.snapshotForWidget(7))
        assertEquals(otherSnapshot, opened.snapshotForWidget(8))
    }

    @Test
    fun `이미 받아 둔 회선 값은 덮어쓰지 않는다`() {
        // lineSnapshots에 더 새 값이 있으면 그것을 그대로 둔다
        val fresher = otherSnapshot.copy(fetchedAt = Instant.ofEpochMilli(1_795_000_000_000))
        val before = state.copy(lineSnapshots = state.lineSnapshots + ("010-11**-11**" to fresher))
        val opened = before.showingLine("010-22**-22**")!!
        assertEquals(fresher, opened.lineSnapshots["010-11**-11**"])
    }
}
