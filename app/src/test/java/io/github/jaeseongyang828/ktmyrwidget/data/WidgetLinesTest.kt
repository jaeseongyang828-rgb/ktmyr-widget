package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 위젯별 회선 지정 (v1.2.0): appWidgetId → 회선 번호 매핑과, 그 위젯이 그릴 스냅샷 고르기.
 * 번호는 저장 키로 쓰이므로 공백을 뗀 값으로 비교한다.
 */
class WidgetLinesTest {

    private fun snapshot(
        phone: String?,
        partner: String? = null,
        plan: String? = "요금제",
        used: Long = 1_000,
    ) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = partner,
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
        UsageLine(seq = "1", phoneMasked = "010-11**-11**", planName = "요금제 A", partnerName = "핀다이렉트", primary = true),
        UsageLine(seq = "2", phoneMasked = "010-22**-22**", planName = "요금제 B", partnerName = "쉐이크모바일"),
        UsageLine(seq = "3", phoneMasked = "010-33**-33**", planName = "요금제 C", partnerName = "프리티"),
    )

    @Test
    fun `마스킹 번호는 공백을 떼고 키로 쓴다`() {
        assertEquals("010-11**-11**", normalizePhoneMasked(" 010-11**-11** "))
        assertEquals("010-11**-11**", normalizePhoneMasked("010 - 11** - 11**"))
        assertNull(normalizePhoneMasked("   "))
        assertNull(normalizePhoneMasked(null))
    }

    @Test
    fun `지정이 없는 위젯은 앱에서 고른 회선을 따른다`() {
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val state = UsageState(snapshot = appSnapshot, status = SyncStatus.OK, lines = lines, selectedSeq = "1")
        assertNull(state.pinnedPhone(7))
        assertEquals(appSnapshot, state.snapshotForWidget(7))
        assertNull(state.widgetLineInfo(7))
        assertEquals(appSnapshot, state.snapshotForWidget(null))
    }

    @Test
    fun `지정된 위젯은 그 회선의 스냅샷을 그린다`() {
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val other = snapshot("010-22**-22**", "쉐이크모바일", used = 7_000)
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            lineSnapshots = mapOf("010-22**-22**" to other),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        assertEquals("010-22**-22**", state.pinnedPhone(7))
        assertEquals(other, state.snapshotForWidget(7))
        // 앱 화면은 그대로 앱에서 고른 회선이다
        assertEquals(appSnapshot, state.snapshotForWidget(8))
        assertEquals(appSnapshot, state.snapshot)
    }

    @Test
    fun `아직 그 회선의 사용량을 받지 않았으면 null이라 안내 화면을 그린다`() {
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "핀다이렉트"),
            status = SyncStatus.OK,
            lines = lines,
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        assertNull(state.snapshotForWidget(7))
        val info = state.widgetLineInfo(7)
        assertEquals("쉐이크모바일", info?.name)
        assertEquals("010-22**-22**", info?.detail)
    }

    @Test
    fun `지정한 회선이 앱에서 고른 회선과 같으면 앱 스냅샷을 바로 쓴다`() {
        // 앱에서 그 회선을 보고 있으면 lineSnapshots에 따로 저장돼 있지 않아도 값이 있다
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            widgetLines = mapOf(7 to "010-11**-11**"),
        )
        assertEquals(appSnapshot, state.snapshotForWidget(7))
    }

    @Test
    fun `저장된 번호에 공백이 있어도 같은 회선으로 찾는다`() {
        val other = snapshot("010-22**-22**", "쉐이크모바일")
        val state = UsageState(
            lines = lines,
            lineSnapshots = mapOf("010 - 22** - 22**" to other),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        assertEquals(other, state.snapshotForWidget(7))
    }

    @Test
    fun `위젯 이름은 통신사 요금제 번호 순서로 고른다`() {
        val state = UsageState(
            lines = listOf(lines[1].copy(partnerName = null)),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        // 통신사를 모르면 요금제 이름
        assertEquals("요금제 B", state.widgetLineInfo(7)?.name)

        val noPlan = UsageState(
            lines = listOf(lines[1].copy(partnerName = null, planName = null)),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        // 그것도 없으면 번호
        assertEquals("010-22**-22**", noPlan.widgetLineInfo(7)?.name)
        assertNull(noPlan.widgetLineInfo(7)?.detail)
    }

    @Test
    fun `처음 놓는 위젯은 다른 위젯이 쓰지 않는 첫 회선을 골라 둔다`() {
        // 7번 위젯이 1번 회선을 쓰고 있다면, 새 위젯(8)은 2번 회선이 기본
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-11**-11**"))
        assertEquals("010-22**-22**", state.defaultWidgetLine(8))
        // 아무 위젯도 회선을 쓰지 않으면 첫 회선
        assertEquals("010-11**-11**", UsageState(lines = lines).defaultWidgetLine(8))
    }

    @Test
    fun `모든 회선을 다른 위젯이 쓰고 있으면 첫 회선을 골라 둔다`() {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "010-11**-11**", 8 to "010 - 22** - 22**", 9 to "010-33**-33**"),
        )
        // 공백이 남은 저장값도 같은 회선으로 본다
        assertEquals("010-11**-11**", state.defaultWidgetLine(10))
    }

    @Test
    fun `이미 지정한 위젯은 그 회선이 그대로 선택된다`() {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-22**-22**"))
        assertEquals("010-22**-22**", state.defaultWidgetLine(7))
    }

    @Test
    fun `지정한 회선이 목록에서 사라졌으면 다른 회선을 골라 둔다`() {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-99**-99**", 8 to "010-11**-11**"))
        assertEquals("010-22**-22**", state.defaultWidgetLine(7))
    }

    @Test
    fun `로그인 전이라 고를 회선이 없으면 앱 회선 따라가기로 둔다`() {
        val empty = UsageState()
        assertNull(empty.defaultWidgetLine(7))
        // 번호를 읽지 못한 회선만 있으면 고를 수 없다
        assertNull(UsageState(lines = listOf(UsageLine(seq = "1", phoneMasked = null))).defaultWidgetLine(7))
    }

    @Test
    fun `두 위젯이 서로 다른 회선을 지정했으면 한 위젯을 눌러도 다른 위젯은 그대로다`() {
        val lineA = snapshot("010-11**-11**", "핀다이렉트", used = 1_000)
        val lineB = snapshot("010-22**-22**", "쉐이크모바일", used = 7_000)
        val state = UsageState(
            snapshot = lineA,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            lineSnapshots = mapOf("010-11**-11**" to lineA, "010-22**-22**" to lineB),
            widgetLines = mapOf(7 to "010-11**-11**", 8 to "010-22**-22**"),
        )
        // 8번 위젯을 눌러 앱 화면이 2번 회선으로 바뀐 상태
        val opened = state.showingLine("010-22**-22**")!!
        assertEquals("2", opened.selectedSeq)
        // 7번 위젯과 8번 위젯은 각자 지정한 회선의 값을 그대로 그린다
        assertEquals(lineA, opened.snapshotForWidget(7))
        assertEquals(lineB, opened.snapshotForWidget(8))
        assertEquals(mapOf(7 to "010-11**-11**", 8 to "010-22**-22**"), opened.widgetLines)
        assertEquals("010-11**-11**", opened.pinnedPhone(7))
        assertEquals("010-22**-22**", opened.pinnedPhone(8))
    }

    @Test
    fun `회선 선택지에는 번호를 아는 회선만 넣는다`() {
        val state = UsageState(lines = lines + UsageLine(seq = "9", phoneMasked = null, planName = "번호 없음"))
        assertEquals(3, pinnableLines(state).size)
        assertTrue(pinnableLines(state).none { it.planName == "번호 없음" })
    }

    @Test
    fun `회선 줄 제목과 아래 줄`() {
        assertEquals("핀다이렉트", lines[0].displayName())
        assertEquals("요금제 A · 010-11**-11** · 대표번호", lines[0].displayDetail())
        assertEquals("쉐이크모바일", lines[1].displayName())
        assertEquals("요금제 B · 010-22**-22**", lines[1].displayDetail())
    }

    @Test
    fun `예전에 지정한 위젯이 가리키던 회선이 사라지면 앱 회선으로 돌아간다`() {
        // 회선 목록에서 빠진 번호가 widgetLines에 남아 있어도, 그 번호의 스냅샷이 없으면 안내 화면을 그린다
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "핀다이렉트"),
            status = SyncStatus.OK,
            lines = lines,
            widgetLines = mapOf(7 to "010-99**-99**"),
        )
        assertNull(state.snapshotForWidget(7))
        assertEquals("010-99**-99**", state.widgetLineInfo(7)?.name)
    }

    // ---- v1.3.0: 위젯별 ↻ 새로고침 회선 선택 ----

    @Test
    fun `새로고침 대상은 체크한 회선들, 없으면 표시 회선 하나, 둘 다 없으면 전체`() {
        val configured = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "010-22**-22**", 8 to "010-33**-33**"),
            // 체크 값에 공백이 남아 있어도 정리해서 쓴다
            widgetRefreshLines = mapOf(7 to setOf("010-11**-11**", " 010-33**-33** ")),
        )
        assertEquals(setOf("010-11**-11**", "010-33**-33**"), configured.refreshTargetsForWidget(7))

        // 체크가 없으면 그 위젯이 표시하는 회선 하나
        val pinnedOnly = UsageState(lines = lines, widgetLines = mapOf(7 to "010-22**-22**"))
        assertEquals(setOf("010-22**-22**"), pinnedOnly.refreshTargetsForWidget(7))
        // 7번 위젯의 체크는 8번 위젯의 대상에 섮이지 않는다
        assertEquals(setOf("010-33**-33**"), configured.refreshTargetsForWidget(8))

        // 표시 회선도 없으면 전체(null): 앱에서 고른 회선까지 새로고침한다
        assertNull(pinnedOnly.refreshTargetsForWidget(8))
        assertNull(pinnedOnly.refreshTargetsForWidget(null))
        assertNull(UsageState(lines = lines).refreshTargetsForWidget(7))
    }

    @Test
    fun `갱신 중 표시는 그 회선을 보여 주는 위젯에만 한다`() {
        val now = 1_793_000_100_000
        val state = UsageState(
            lines = lines,
            refreshingSince = now - 5_000,
            refreshingLines = setOf("010-22**-22**"),
            widgetLines = mapOf(7 to "010-22**-22**", 8 to "010-33**-33**"),
        )
        assertTrue(state.isWidgetRefreshing(7, now))
        // B 회선 위젯은 A만 새로고침할 때 "갱신 중"으로 바뀌지 않는다
        assertTrue(!state.isWidgetRefreshing(8, now))
        // 표시 회선이 없는 위젯(앱 회선 따라가기)도 회선이 정해졌으면 표시하지 않는다
        assertTrue(!state.isWidgetRefreshing(9, now))

        // 전체를 새로고침할 때(회선 제한 없음)는 모든 위젯이 표시한다
        val all = state.copy(refreshingLines = emptySet())
        assertTrue(all.isWidgetRefreshing(7, now))
        assertTrue(all.isWidgetRefreshing(8, now))
        assertTrue(all.isWidgetRefreshing(null, now))

        // 표시가 없거나 2분 안전 시간이 지났으면 표시하지 않는다
        assertTrue(!state.copy(refreshingSince = null).isWidgetRefreshing(7, now))
        assertTrue(!state.copy(refreshingSince = now - 121_000).isWidgetRefreshing(7, now))
    }

    @Test
    fun `위젯 새로고침으로 받은 값은 회선별로 남고 앱에서 보던 회선이면 화면 값도 바뀐다`() {
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val refreshedB = snapshot("010-22**-22**", "쉐이크모바일", used = 9_000)
        // 앱에서 2번 회선을 보고 있고, 이전 조회는 실패해 오류가 남아 있는 상태
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.ERROR,
            errorMessage = "timeout",
            lines = lines,
            selectedSeq = "2",
        )
        // 저장 키에 공백이 남아 있어도 같은 회선으로 본다
        val updated = state.withRefreshedLines(mapOf("010 - 22** - 22**" to refreshedB))
        assertEquals(refreshedB, updated.lineSnapshot("010-22**-22**"))
        assertEquals(refreshedB, updated.snapshot)
        assertEquals(SyncStatus.OK, updated.status)
        assertNull(updated.errorMessage)
    }

    @Test
    fun `앱에서 보지 않는 회선만 받았으면 화면 값과 상태는 그대로 둔다`() {
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val refreshedC = snapshot("010-33**-33**", "프리티", used = 5_000)
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            // 8번 위젯이 3번 회선을 보여 주고 있다
            widgetLines = mapOf(8 to "010-33**-33**"),
            widgetRefreshLines = mapOf(8 to setOf("010-33**-33**")),
        )
        val updated = state.withRefreshedLines(mapOf("010-33**-33**" to refreshedC))
        assertEquals(appSnapshot, updated.snapshot)
        assertEquals(refreshedC, updated.lineSnapshot("010-33**-33**"))
        // 그 회선을 보여 주는 위젯은 새 값을 그린다
        assertEquals(refreshedC, updated.snapshotForWidget(8))
    }

    @Test
    fun `사이트가 다른 회선을 보여 준 값은 그 회선 것으로 저장하지 않는다`() {
        val state = UsageState(snapshot = snapshot("010-11**-11**", "핀다이렉트"), status = SyncStatus.OK, lines = lines)
        val wrong = state.withRefreshedLines(mapOf("010-22**-22**" to snapshot("010-33**-33**", "프리티")))
        assertTrue(wrong.lineSnapshots.isEmpty())
        assertEquals(state, wrong)
    }

    // ---- v1.3.2: 통신사 이름(partnerName) 유지 ----

    @Test
    fun `통신사 이름이 빈 응답으로 갱신해도 알고 있던 이름을 지킨다`() {
        // 위젯이 그 회선을 보여 주고 있고, 지난 조회에서 이름을 알아 둔 상태
        val appSnapshot = snapshot("010-11**-11**", "핀다이렉트")
        val before = snapshot("010-22**-22**", "쉐이크모바일", used = 1_000)
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
            lineSnapshots = mapOf("010-22**-22**" to before),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        // 이번 응답에는 사업자 로고가 없어 이름이 비어 왔다
        val refreshed = snapshot("010-22**-22**", partner = null, used = 9_000)
        val updated = state.withRefreshedLines(mapOf("010-22**-22**" to refreshed))

        // 값은 새로 받은 것을 쓰되 이름은 잃지 않는다
        assertEquals(9_000L, updated.lineSnapshot("010-22**-22**")?.data?.used)
        assertEquals("쉐이크모바일", updated.lineSnapshot("010-22**-22**")?.partnerName)
        // 그래서 위젯 제목도 요금제 이름이 아니라 통신사 이름 그대로다
        assertEquals("쉐이크모바일", updated.widgetLineInfo(7)?.name)
    }

    @Test
    fun `앱에서 보는 회선의 스냅숏도 이름이 빈 응답에 밀리지 않는다`() {
        // refreshState가 snapshot을 저장할 때 쓰는 규칙
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "핀다이렉트"),
            status = SyncStatus.OK,
            lines = lines,
            selectedSeq = "1",
        )
        assertEquals("핀다이렉트", state.knownPartnerName("010-11**-11**"))
        val fetched = snapshot("010-11**-11**", partner = " ", plan = "L.POINT 스마트", used = 2_000)
        val saved = fetched.keepingPartnerName(state.knownPartnerName(fetched.phoneMasked))
        assertEquals("핀다이렉트", saved.partnerName)
        assertEquals("L.POINT 스마트", saved.planName)
        // 새 응답에 이름이 있으면 그 이름을 쓴다 (통신사를 바꿨을 수 있으므로)
        assertEquals("프리티", fetched.copy(partnerName = "프리티").keepingPartnerName("핀다이렉트").partnerName)
    }

    @Test
    fun `회선 목록을 다시 읽어 이름이 비어 와도 이전 목록의 이름을 채운다`() {
        val fresh = listOf(
            // 번호로 같은 회선을 찾는다
            UsageLine(seq = "0", phoneMasked = "010-11**-11**", planName = "요금제 A"),
            // 번호가 없는 줄은 seq로 찾는다
            UsageLine(seq = "3", phoneMasked = null, planName = "요금제 C"),
            // 이전에 없던 회선은 이름을 모르는 채로 둔다
            UsageLine(seq = "9", phoneMasked = "010-99**-99**", planName = "요금제 D"),
        )
        val merged = fresh.keepingPartnerNames(lines)
        assertEquals("핀다이렉트", merged[0].partnerName)
        assertEquals("프리티", merged[1].partnerName)
        assertNull(merged[2].partnerName)
        // 요금제·번호는 이번 응답 그대로다
        assertEquals("요금제 A", merged[0].planName)
        assertEquals("010-11**-11**", merged[0].phoneMasked)
        // 이번 응답에 이름이 있으면 덮어쓰지 않는다
        val renamed = fresh.map { it.copy(partnerName = "새 통신사") }.keepingPartnerNames(lines)
        assertTrue(renamed.all { it.partnerName == "새 통신사" })
    }

    @Test
    fun `이름을 모르는 회선은 비워 두어 요금제 이름으로 보인다`() {
        val state = UsageState(
            lines = listOf(UsageLine(seq = "1", phoneMasked = "010-11**-11**", planName = "요금제 A")),
            widgetLines = mapOf(7 to "010-11**-11**"),
        )
        assertNull(state.knownPartnerName("010-11**-11**"))
        val refreshed = snapshot("010-11**-11**", partner = null)
        assertNull(state.withRefreshedLines(mapOf("010-11**-11**" to refreshed)).lineSnapshot("010-11**-11**")?.partnerName)
        assertEquals("요금제 A", state.widgetLineInfo(7)?.name)
    }

    // ---- v1.4.5: 통신사 이름 영구 기억·직접 적은 위젯 이름 ----

    @Test
    fun `한 번 확인한 통신사 이름을 knownPartnerNames에 쌓는다`() {
        val saved = UsageState(lines = lines).withKnownPartnerNamesFrom(lines)
        assertEquals("핀다이렉트", saved.knownPartnerNames["010-11**-11**"])
        assertEquals("프리티", saved.knownPartnerNames["010-33**-33**"])
        // 빈 이름은 쌓지 않는다
        val blank = UsageState().withKnownPartnerNamesFrom(
            listOf(UsageLine(seq = "9", phoneMasked = "010-99**-99**", partnerName = " ")),
        )
        assertTrue(blank.knownPartnerNames.isEmpty())
        // 새 이름이 오면 그 이름으로 갱신한다 (통신사를 바꿨을 수 있으므로)
        val renamed = saved.withKnownPartnerNames(mapOf("010 - 11** - 11**" to "KT M&S"))
        assertEquals("KT M&S", renamed.knownPartnerNames["010-11**-11**"])
    }

    @Test
    fun `이후 응답에 통신사가 비어 와도 쌓아 둔 이름을 위젯 제목으로 쓴다`() {
        // 회선 목록에도 스냅숏에도 이름이 없고, 한 번 알아낸 이름만 knownPartnerNames에 남아 있는 상태
        val state = UsageState(
            status = SyncStatus.OK,
            lines = listOf(UsageLine(seq = "2", phoneMasked = "010-22**-22**", planName = "요금제 B")),
            knownPartnerNames = mapOf("010-22**-22**" to "PINDIRECT"),
            widgetLines = mapOf(7 to "010-22**-22**"),
        )
        assertEquals("PINDIRECT", state.knownPartnerName("010-22**-22**"))
        assertEquals("PINDIRECT", state.widgetLineInfo(7)?.name)

        // 이번 응답에는 사업자 로고가 없어 이름이 비어 왔다
        val refreshed = snapshot("010-22**-22**", partner = null, plan = "L.POINT 스마트", used = 5_000)
        val updated = state.withRefreshedLines(mapOf("010-22**-22**" to refreshed))

        // 값은 새로 받은 것을 쓰고 이름은 쌓아 둔 값으로 채운다
        assertEquals(5_000L, updated.lineSnapshot("010-22**-22**")?.data?.used)
        assertEquals("PINDIRECT", updated.lineSnapshot("010-22**-22**")?.partnerName)
        assertEquals("PINDIRECT", updated.widgetLineInfo(7)?.name)
        assertEquals("PINDIRECT", updated.knownPartnerNames["010-22**-22**"])
    }

    @Test
    fun `위젯에 직접 적은 이름이 자동으로 알아낸 이름보다 먼저다`() {
        val state = UsageState(
            status = SyncStatus.OK,
            lines = lines,
            lineSnapshots = mapOf("010-22**-22**" to snapshot("010-22**-22**", "쉐이크모바일")),
            knownPartnerNames = mapOf("010-22**-22**" to "쉐이크모바일"),
            widgetLines = mapOf(7 to "010-22**-22**"),
            widgetCustomNames = mapOf(7 to "내 회선"),
        )
        assertEquals("내 회선", state.widgetCustomName(7))
        // 위젯 이름은 직접 적은 이름 → 통신사 → 요금제 → 번호 순서다
        assertEquals("내 회선", state.widgetLineInfo(7)?.name)
        assertEquals("내 회선", state.lineName("010-22**-22**", 7))
        // 직접 적지 않은 위젯은 자동으로 알아낸 이름을 그대로 쓴다
        assertEquals("쉐이크모바일", state.lineName("010-22**-22**", 8))
        assertNull(state.widgetCustomName(8))
        // 공백만 적은 이름은 없는 것으로 본다
        assertNull(UsageState(widgetCustomNames = mapOf(7 to "   ")).widgetCustomName(7))
    }
}
