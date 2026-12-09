package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant

/**
 * 회선 목록 순서(v1.4.2)와 대표회선 따라가기(v1.4.2) 확인.
 * 안드로이드 없이 도는 순수 함수만 시험한다: 정렬, 새 회선 보존, 저장 형식(JSON) 왕복, 대표회선 변경 감지.
 */
class LineOrderTest {

    private fun line(
        seq: String,
        phone: String? = null,
        primary: Boolean = false,
        plan: String? = null,
        authenticated: Boolean = true,
    ) = UsageLine(seq = seq, phoneMasked = phone, planName = plan, primary = primary, authenticated = authenticated)

    private fun snapshotFor(line: UsageLine) = UsageSnapshot(
        phoneMasked = line.phoneMasked, partnerName = null, planName = line.planName,
        periodStart = "2026.11.01", periodEnd = "2026.11.30", remainDays = 3,
        data = Quota(10_000_000, 1_000_000), voice = Quota(100, 10), sms = Quota(100, 0),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private val first = line("1", "010-12**-34**", primary = true, plan = "5G 데이터 15GB+")
    private val second = line("2", "010-56**-78**", plan = "LTE 7GB+")
    private val third = line("3", "010-90**-11**", plan = "3GB")

    // ---- 회선 순서 ----

    @Test
    fun `저장한 순서대로 늘어놓는다`() {
        val order = listOf("010-90**-11**", "010-12**-34**")
        assertEquals(listOf(third, first, second), orderedLines(listOf(first, second, third), order))
    }

    @Test
    fun `순서에 없는 새 회선은 원래 순서대로 뒤에 붙는다`() {
        val added = line("4", "010-77**-22**", plan = "1GB")
        val order = listOf("010-90**-11**", "010-12**-34**")
        assertEquals(
            listOf(third, first, second, added),
            orderedLines(listOf(first, second, third, added), order),
        )
    }

    @Test
    fun `목록에서 사라진 키는 건너뛴다`() {
        val order = listOf("010-00**-00**", "010-90**-11**")
        assertEquals(listOf(third, first, second), orderedLines(listOf(first, second, third), order))
    }

    @Test
    fun `저장한 순서가 없으면 서버가 준 순서 그대로`() {
        assertEquals(listOf(first, second, third), orderedLines(listOf(first, second, third), emptyList()))
    }

    @Test
    fun `번호를 읽지 못한 줄은 seq로 가리킨다`() {
        val noPhone = line("7", phone = null)
        assertEquals("7", lineKey(noPhone))
        assertEquals(listOf(noPhone, first), orderedLines(listOf(first, noPhone), listOf("7")))
    }

    @Test
    fun `번호의 공백은 무시하고 같은 회선으로 본다`() {
        assertEquals("010-12**-34**", lineKey(line("1", " 010-12** -34** ")))
        assertEquals("010-12**-34**", lineKey(first))
    }

    // ---- 순서 저장 (v1.4.3) ----

    @Test
    fun `설정 화면에서 바꾼 순서를 저장하면 세 화면이 그 순서로 보여 준다`() {
        // 설정 화면에서 3번을 맨 위로 올린 뒤 저장되는 값
        val state = UsageState(
            snapshot = snapshotFor(first),
            status = SyncStatus.OK,
            lines = listOf(first, second, third),
            selectedSeq = first.seq,
        ).withLineOrder(listOf("010-90**-11**", "010-12**-34**", "010-56**-78**"))
        assertEquals(listOf("010-90**-11**", "010-12**-34**", "010-56**-78**"), state.lineOrder)
        // 앱 화면(설정 포함)·위젯 설정이 모두 orderedLines를 쓰므로 같은 순서가 나온다
        assertEquals(listOf(third, first, second), state.orderedLines())
        assertEquals(listOf(third, first, second), orderedLines(state.lines, state.lineOrder))
    }

    @Test
    fun `위젯 설정에서 바꾼 순서는 그 화면의 목록에도 바로 적용된다`() {
        // 위젯 설정은 번호를 읽은 회선만 보여 주고, 그 목록이 그대로 저장된다
        val noPhone = line("4", phone = null)
        val pinnable = listOf(first.copy(), second, noPhone)
        val state = UsageState(
            snapshot = snapshotFor(first),
            status = SyncStatus.OK,
            lines = pinnable,
            selectedSeq = first.seq,
        ).withLineOrder(listOf("010-56**-78**", first.phoneMasked!!))
        // 번호 없는 줄을 빼고, 저장된 순서대로
        val shown = orderedLines(pinnable.filter { it.phoneMasked != null }, state.lineOrder)
        assertEquals(listOf(second, first), shown)
        // 번호 없는 줄은 목록에서 빠져도 저장된 순서에 섞이지 않는다
        assertEquals(2, state.lineOrder.size)
    }

    @Test
    fun `같은 순서를 다시 저장하면 상태를 그대로 둔다`() {
        val state = UsageState(lines = listOf(first, second), lineOrder = listOf("010-56**-78**", "010-12**-34**"))
        assertSame(state, state.withLineOrder(listOf("010-56**-78**", "010-12**-34**")))
    }

    @Test
    fun `빈 키나 공백만 있는 목록은 저장하지 않는다`() {
        val state = UsageState(lines = listOf(first, second))
        assertSame(state, state.withLineOrder(emptyList()))
        assertSame(state, state.withLineOrder(listOf("  ", "")))
        assertNull(lineOrderKeys(emptyList()))
        // 키의 공백은 떼고 저장한다
        assertEquals(listOf("010-12**-34**"), lineOrderKeys(listOf("  010-12**-34** ")))
    }

    // ---- 대표회선 따라가기 ----

    @Test
    fun `대표회선이 다른 회선으로 바뀌면 그 회선을 따라간다`() {
        val before = listOf(first, second)
        val after = listOf(first.copy(primary = false), second.copy(primary = true))
        assertEquals("010-12**-34**", primaryLineKey(before))
        assertEquals(second.seq, primaryFollowTarget(primaryLineKey(before), after)?.seq)
        assertEquals("010-56**-78**", nextPrimaryKey(primaryLineKey(before), after))
    }

    @Test
    fun `처음 본 대표회선은 따라가지 않고 키만 기록한다`() {
        // 예전 버전에서 올라온 첫 조회(마이그레이션): 보던 회선을 그대로 두고 대표회선 키만 남긴다
        assertNull(primaryFollowTarget(null, listOf(first, second)))
        assertEquals("010-12**-34**", nextPrimaryKey(null, listOf(first, second)))
    }

    @Test
    fun `대표회선이 그대로면 따라가지 않는다`() {
        assertNull(primaryFollowTarget("010-12**-34**", listOf(first, second)))
    }

    @Test
    fun `이번 응답에 대표회선 표시가 없으면 알고 있던 키를 남긴다`() {
        val noPrimary = listOf(first.copy(primary = false), second)
        assertNull(primaryFollowTarget("010-12**-34**", noPrimary))
        assertEquals("010-12**-34**", nextPrimaryKey("010-12**-34**", noPrimary))
    }

    @Test
    fun `대표회선이 바뀐 조회에서는 고른 회선과 키를 새 대표회선으로 바꾼다`() {
        // 앱은 1번(010-12**-34**)을 보고 있었는데, 통신사에서 대표회선을 2번으로 바꿨다
        val stored = UsageState(
            snapshot = snapshotFor(first),
            status = SyncStatus.OK,
            lines = listOf(first, second),
            selectedSeq = first.seq,
            lastPrimaryKey = "010-12**-34**",
        )
        val fetched = listOf(first.copy(primary = false), second.copy(primary = true))
        val target = primaryFollowTarget(stored.lastPrimaryKey, fetched)!!
        // UsageSync가 새 대표회선의 사용량을 받아 온 뒤 저장하는 값
        val after = stored.copy(
            snapshot = snapshotFor(target),
            lines = fetched,
            selectedSeq = target.seq,
            lastPrimaryKey = nextPrimaryKey(stored.lastPrimaryKey, fetched),
        )
        assertEquals("2", after.selectedSeq)
        assertEquals("010-56**-78**", after.lastPrimaryKey)
        assertEquals(second.phoneMasked, after.activeLine?.phoneMasked)
        // 같은 전환을 다음 조회에서 또 따라가지 않는다
        assertNull(primaryFollowTarget(after.lastPrimaryKey, fetched))
    }

    // ---- 실시간 대표번호 (v1.4.4)

    @Test
    fun `회선 관리 화면의 대표번호로 대표 표시를 바로잡는다`() {
        val stale = listOf(first, second)
        val fixed = stale.withPrimaryPhone("010-56**-78**")
        assertEquals(listOf(false, true), fixed.map { it.primary })
        // 대표 표시만 바뀌고 회선을 가리키는 값은 그대로다
        assertEquals(listOf("1", "2"), fixed.map { it.seq })
        assertEquals(first.planName, fixed[0].planName)
        assertEquals(second.planName, fixed[1].planName)
    }

    @Test
    fun `대표번호를 읽지 못했거나 목록에 없으면 표시를 그대로 둔다`() {
        val lines = listOf(first, second)
        assertSame(lines, lines.withPrimaryPhone(null))
        assertSame(lines, lines.withPrimaryPhone("010-00**-00**"))
        // 번호를 모르는 줄(요금제 목록)만 있으면 대표 표시를 모두 지우지 않는다
        val noPhone = listOf(first.copy(phoneMasked = null))
        assertSame(noPhone, noPhone.withPrimaryPhone("010-56**-78**"))
    }

    @Test
    fun `이미 맞는 표시면 같은 목록을 돌려준다`() {
        val lines = listOf(first, second)
        assertSame(lines, lines.withPrimaryPhone("010-12**-34**"))
        // 번호의 공백은 무시하고 같은 회선으로 본다
        assertSame(lines, lines.withPrimaryPhone(" 010-12** -34** "))
    }

    @Test
    fun `회선 관리 화면의 대표번호가 바뀌면 그 회선을 따라가고 다음에는 다시 따라가지 않는다`() {
        // 통신사에서 대표회선을 2번으로 바꿨고, 홈은 아직 1번을 대표로 그리고 있는 상황
        val stored = UsageState(
            snapshot = snapshotFor(first),
            status = SyncStatus.OK,
            lines = listOf(first, second),
            selectedSeq = first.seq,
            lastPrimaryKey = "010-12**-34**",
        )
        val fetched = listOf(first, second).withPrimaryPhone("010-56**-78**")
        val target = primaryFollowTarget(stored.lastPrimaryKey, fetched)!!
        assertEquals(second.seq, target.seq)
        val after = stored.copy(
            lines = fetched,
            selectedSeq = target.seq,
            lastPrimaryKey = nextPrimaryKey(stored.lastPrimaryKey, fetched),
        )
        assertEquals("010-56**-78**", after.lastPrimaryKey)
        assertNull(primaryFollowTarget(after.lastPrimaryKey, fetched))
    }

    // ---- 저장 형식 ----

    @Test
    fun `순서와 대표회선 키를 JSON에 저장하고 다시 읽는다`() {
        val state = UsageState(
            snapshot = snapshotFor(first),
            status = SyncStatus.OK,
            lines = listOf(first, second),
            selectedSeq = first.seq,
            lastPrimaryKey = "010-12**-34**",
            lineOrder = listOf("010-56**-78**", "010-12**-34**"),
        )
        val back = UsageStateJson.decode(UsageStateJson.encode(state))
        assertEquals(state, back)
        // 저장한 순서가 화면·위젯 설정 목록에도 그대로 적용된다
        assertEquals(listOf(second, first), back.orderedLines())
    }

    @Test
    fun `예전 버전이 저장한 JSON에는 순서와 대표회선 키가 비어 있다`() {
        // v1.4.1이 저장하던 형식 (lastPrimaryKey·lineOrder 없음)
        val json = """
            {"status":"OK","lines":[{"seq":"1","phoneMasked":"010-12**-34**","primary":true}],"selectedSeq":"1"}
        """.trimIndent()
        val state = UsageStateJson.decode(json)
        assertNull(state.lastPrimaryKey)
        assertEquals(emptyList<String>(), state.lineOrder)
        assertEquals(1, state.lines.size)
        assertEquals(listOf("1"), state.orderedLines().map { it.seq })
    }
}
