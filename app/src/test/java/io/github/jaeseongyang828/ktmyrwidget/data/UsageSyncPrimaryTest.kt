package io.github.jaeseongyang828.ktmyrwidget.data

import android.app.Application
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshScheduler
import io.github.jaeseongyang828.ktmyrwidget.work.SessionKeepAlive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 회선 관리 화면(`circuitAthnList.do`)에서 바뀐 대표번호를 [UsageSync]가 감지해 새 대표회선으로
 * 자동 전환하는지 확인한다 (v1.4.4).
 *
 * 마이페이지 홈은 로그인 세션이 바뀔 때까지 옛 대표번호를 그리므로, 앱은 회선 관리 화면에서 읽은
 * 실시간 대표번호로 회선 목록의 대표 표시를 바로잡고(v1.4.2의 대표회선 따라가기) 새 대표회선의
 * 사용량을 이어서 받는다. 여기서는 가짜 서버로 그 두 번의 조회를 그대로 재현하고, 저장된 상태
 * (고른 회선·대표회선 키·화면에 보이는 번호)가 새 대표회선으로 바뀌었는지 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class UsageSyncPrimaryTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun html(body: String) =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html;charset=UTF-8").setBody(body)

    /** 마이페이지 홈. 세션의 회선(selectedSeq)과 홈이 그리는 대표번호(primarySeq)를 따로 그린다 */
    private fun mainPage(selectedSeq: String, primarySeq: String) = """
        <html><body><header>
        <span class="my-menu-plan-info">
          <div class="company-logo-wrap"><img class="my-menu-plan-logo" src="/logo.png" alt="핀다이렉트"></div>
        </span>
        <ul class="my-menu-line-list">
        ${line("4", "010-23**-*933", "L.POINT 스마트", selectedSeq == "4", primarySeq == "4")}
        ${line("1", "010-77**-*800", "[K] 5G 25GB_M", selectedSeq == "1", primarySeq == "1")}
        </ul><p>${"마이페이지 안내 문구입니다. ".repeat(40)}</p></header></body></html>
    """.trimIndent()

    private fun line(seq: String, number: String, plan: String, selected: Boolean, primary: Boolean) = """
        <li role="option" class="my-menu-line-option${if (selected) " is-selected" else ""}${if (primary) " is-primary" else ""}" data-number="$number" onclick="changeCircuit('$seq', 'Y')">
          <span class="my-menu-line-option-info">
            <span class="my-menu-line-option-plan">$plan</span>
            <span class="my-menu-line-option-number">$number</span>
          </span>
        </li>
    """.trimIndent()

    /** 회선 관리 화면. 대표번호인 줄에만 라벨 글자가 있다 */
    private fun circuitPage(primaryNumber: String) = """
        <html><body>
        <div class="lineMyPhone">
          <strong class="phone">010-23**-*933</strong>
          <span class="colorLabel">${if (primaryNumber == "010-23**-*933") "대표번호" else ""}</span>
        </div>
        <div class="lineMyPhone">
          <strong class="phone">010-77**-*800</strong>
          <span class="colorLabel">${if (primaryNumber == "010-77**-*800") "대표번호" else ""}</span>
        </div>
        </body></html>
    """.trimIndent()

    private val used = """
        <div id="myusedArea">
          <span class="range">2026.12.01 ~ 2026.12.31</span>
          <path id="usageArc" data-free-min-cur-p="25.00" data-free-min-use-p="0.03"></path>
          <div class="progress_item">
            <strong class="progress_label">음성</strong>
            <span class="progress_remaining">기본제공</span>
            <span class="info_used">기본제공</span><span class="info_total">기본제공</span>
          </div>
        </div>
    """.trimIndent()

    @Test
    fun `회선 관리 화면에서 바뀐 대표번호를 감지해 새 대표회선으로 자동 전환한다`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = UsageStore(context)
        // 지난 조회: 앱은 010-23**-*933(seq 4)을 보고 있었고, 그때의 대표회선도 그 번호였다
        store.update {
            UsageState(status = SyncStatus.OK, selectedSeq = "4", lastPrimaryKey = "010-23**-*933")
        }
        val settings = SettingsStore(context)
        // 세션 선연장 요청이 끼어들지 않게 마지막 연장을 방금으로 둔다
        settings.setSessionExtendedAt(System.currentTimeMillis())
        val repository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/")))
        val sync = UsageSync(
            context = context,
            repository = repository,
            store = store,
            settings = settings,
            scheduler = RefreshScheduler(context, settings),
            keepAlive = SessionKeepAlive(context),
            notifier = Notifier(context),
            refreshLog = RefreshLog(context),
        )

        // 1) 새로고침: 홈은 아직 옛 대표번호(seq 4), 회선 관리 화면에는 바뀐 대표번호(010-77**-*800)
        server.enqueue(html(mainPage(selectedSeq = "4", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(html(circuitPage("010-77**-*800")))
        // 2) 새 대표회선의 사용량을 이어서 받는다 (그 회선이 세션의 회선으로 그려진 화면)
        server.enqueue(html(mainPage(selectedSeq = "1", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(html(circuitPage("010-77**-*800")))

        val status = sync.refresh(fromBackground = true)

        assertEquals(SyncStatus.OK, status)
        val state = store.state.first()
        // 앱이 보던 회선이 새 대표회선으로 바뀌고, 그 회선의 사용량이 화면 값이 된다
        assertEquals("1", state.selectedSeq)
        assertEquals("010-77**-*800", state.activeLine?.phoneMasked)
        assertEquals("010-77**-*800", state.snapshot?.phoneMasked)
        // 다음 조회에서 같은 전환을 또 따라가지 않도록 대표회선 키도 새 대표회선으로 남는다
        assertEquals("010-77**-*800", state.lastPrimaryKey)
        // 회선 목록의 대표 표시도 회선 관리 화면의 번호 하나만 남는다
        assertEquals(listOf("010-77**-*800"), state.lines.filter { it.primary }.mapNotNull { it.phoneMasked })
        // 회선을 바꾸는 요청까지 나가지 않았다 (이미 그 회선을 보여 주는 화면을 받았다)
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `회선 관리 화면을 읽지 못하면 보던 회선을 그대로 둔다`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = UsageStore(context)
        store.update {
            UsageState(status = SyncStatus.OK, selectedSeq = "4", lastPrimaryKey = "010-23**-*933")
        }
        val settings = SettingsStore(context)
        settings.setSessionExtendedAt(System.currentTimeMillis())
        val repository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/")))
        val sync = UsageSync(
            context = context,
            repository = repository,
            store = store,
            settings = settings,
            scheduler = RefreshScheduler(context, settings),
            keepAlive = SessionKeepAlive(context),
            notifier = Notifier(context),
            refreshLog = RefreshLog(context),
        )

        server.enqueue(html(mainPage(selectedSeq = "4", primarySeq = "4")))
        server.enqueue(html(used))
        // 회선 관리 화면이 일시적으로 실패해도 새로고침 전체가 깨지지 않는다
        server.enqueue(MockResponse().setResponseCode(500))

        val status = sync.refresh(fromBackground = true)

        assertEquals(SyncStatus.OK, status)
        val state = store.state.first()
        assertEquals("4", state.selectedSeq)
        assertEquals("010-23**-*933", state.snapshot?.phoneMasked)
        // 홈이 그린 옛 대표번호 표시를 그대로 둔다
        assertEquals("010-23**-*933", state.lastPrimaryKey)
        assertEquals(3, server.requestCount)
    }
}
