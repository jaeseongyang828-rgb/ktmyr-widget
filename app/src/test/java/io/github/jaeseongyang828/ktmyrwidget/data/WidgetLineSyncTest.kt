package io.github.jaeseongyang828.ktmyrwidget.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * 위젯에 지정된 다른 회선들을 이어서 받는 일 (v1.2.0, [WidgetLineSync]).
 * 가짜 조회로 회선 순서·중복 제거·실패 건너뛰기·시간 한도를 확인한다.
 */
class WidgetLineSyncTest {

    private val lines = listOf(
        UsageLine(seq = "1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine(seq = "2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine(seq = "3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    private fun snapshot(phone: String?) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = null,
        planName = "요금제",
        periodStart = null,
        periodEnd = null,
        remainDays = null,
        data = Quota(total = 10, used = 1),
        voice = null,
        sms = null,
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private fun fetchFor(phone: String) = UsageFetch(snapshot = snapshot(phone), lines = lines, seq = "1")

    @Test
    fun `앱에서 고른 회선은 다시 받지 않고 나머지를 받는다`() = runBlocking {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-22**-22**", 9 to "010-11**-11**"))
        val requested = mutableListOf<String>()
        val stored = mutableMapOf<String, UsageSnapshot>()
        val count = WidgetLineSync().sync(
            state = state,
            mainPhone = "010-11**-11**",
            fetch = { _, phone -> requested += phone; fetchFor(phone) },
            onSnapshot = { phone, snap -> stored[phone] = snap },
        )
        assertEquals(listOf("010-22**-22**"), requested)
        assertEquals(1, count)
        assertEquals(setOf("010-22**-22**"), stored.keys)
    }

    @Test
    fun `같은 회선을 여러 위젯이 지정해도 한 번만 받는다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "010-22**-22**", 8 to "010 - 22** - 22**", 9 to "010-33**-33**"),
        )
        val requested = mutableListOf<String>()
        WidgetLineSync().sync(
            state = state,
            mainPhone = "010-11**-11**",
            fetch = { _, phone -> requested += phone; fetchFor(phone) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(listOf("010-22**-22**", "010-33**-33**"), requested)
    }

    @Test
    fun `회선 구분값은 아는 목록에서 번호로 다시 찾아 넘긴다`() = runBlocking {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-33**-33**"))
        val seqs = mutableListOf<String?>()
        WidgetLineSync().sync(
            state = state,
            mainPhone = null,
            fetch = { line, phone -> seqs += line?.seq; fetchFor(phone) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(listOf("3"), seqs)
    }

    @Test
    fun `조회할 회선 줄을 목록에서 찾아 그대로 넘긴다`() = runBlocking {
        // v1.2.1: 위젯 회선은 마이페이지를 다시 읽지 않고, 이 줄의 seq로 회선만 바꿔 조회한다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-22**-22**"))
        val passed = mutableListOf<UsageLine?>()
        WidgetLineSync().sync(
            state = state,
            mainPhone = null,
            fetch = { line, phone -> passed += line; fetchFor(phone) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(listOf("010-22**-22**"), passed.map { it?.phoneMasked })
        assertEquals(listOf("2"), passed.map { it?.seq })
        assertEquals(listOf("요금제 B"), passed.map { it?.planName })
    }

    @Test
    fun `목록에 없는 회선은 줄 없이 번호만 넘긴다`() = runBlocking {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-99**-99**"))
        val passed = mutableListOf<UsageLine?>()
        WidgetLineSync().sync(
            state = state,
            mainPhone = null,
            fetch = { line, phone -> passed += line; fetchFor(phone) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(1, passed.size)
        assertEquals(null, passed.single())
    }

    @Test
    fun `회선 한 개 한도와 전체 한도는 빠른 조회에 맞춰져 있다`() {
        // 빠른 경로는 회선 변경 + 사용량 두 요청뿐이다. 5회선을 돌아도 전체 갱신이 1분을 넘지 않아야 한다 (v1.2.1)
        assertEquals(10_000L, WidgetLineSync.PER_LINE_TIMEOUT_MILLIS)
        assertEquals(45_000L, WidgetLineSync.TOTAL_BUDGET_MILLIS)
    }

    @Test
    fun `한 회선이 실패해도 나머지는 계속 받는다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "010-22**-22**", 8 to "010-33**-33**"),
        )
        val stored = mutableMapOf<String, UsageSnapshot>()
        val count = WidgetLineSync().sync(
            state = state,
            mainPhone = null,
            fetch = { _, phone ->
                if (phone == "010-22**-22**") throw IOException("boom")
                fetchFor(phone)
            },
            onSnapshot = { phone, snap -> stored[phone] = snap },
        )
        assertEquals(1, count)
        assertEquals(setOf("010-33**-33**"), stored.keys)
    }

    @Test
    fun `사이트가 다른 회선을 보여 주면 그 값을 저장하지 않는다`() = runBlocking {
        // 회선 인증 전이거나 회선 변경이 적용되지 않은 경우. 다른 회선 값을 이 회선 것으로 보여 주면 안 된다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "010-22**-22**"))
        val stored = mutableMapOf<String, UsageSnapshot>()
        val count = WidgetLineSync().sync(
            state = state,
            mainPhone = null,
            fetch = { _, _ -> fetchFor("010-11**-11**") },
            onSnapshot = { phone, snap -> stored[phone] = snap },
        )
        assertEquals(0, count)
        assertTrue(stored.isEmpty())
    }

    @Test
    fun `전체 시간이 다 되면 남은 회선은 다음 갱신으로 미룬다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "010-22**-22**", 8 to "010-33**-33**"),
        )
        var now = 0L
        // 회선 한 개에 45초를 쓰는 것처럼 시계를 돌린다 (전체 한도 40초를 한 번에 넘긴다)
        val sync = WidgetLineSync(perLineTimeoutMillis = 20_000, totalBudgetMillis = 40_000, now = { now })
        val requested = mutableListOf<String>()
        val count = sync.sync(
            state = state,
            mainPhone = null,
            fetch = { _, phone -> now += 45_000; requested += phone; fetchFor(phone) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(1, count)
        assertEquals(listOf("010-22**-22**"), requested)
    }

    @Test
    fun `지정된 회선이 없으면 조회하지 않는다`() = runBlocking {
        var called = false
        val count = WidgetLineSync().sync(
            state = UsageState(lines = lines),
            mainPhone = null,
            fetch = { _, _ -> called = true; fetchFor("x") },
            onSnapshot = { _, _ -> },
        )
        assertEquals(0, count)
        assertTrue(!called)
    }
}
