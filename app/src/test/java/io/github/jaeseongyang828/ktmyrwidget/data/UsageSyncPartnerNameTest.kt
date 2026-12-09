package io.github.jaeseongyang828.ktmyrwidget.data

import android.app.Application
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshScheduler
import io.github.jaeseongyang828.ktmyrwidget.work.SessionKeepAlive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 통신사 이름을 한 번 알아내면 앱이 계속 기억하는지 확인한다 (v1.4.5).
 *
 * 사이트는 마이페이지 카드의 사업자 로고(alt 글자)를 어떤 응답에서는 빼고 준다. 그때마다 저장된 이름을
 * 새 응답의 빈 값으로 덮어쓰면 위젯 제목이 통신사("핀다이렉트")에서 요금제("L.POINT 스마트")로 바뀌었다.
 * 여기서는 가짜 서버로 두 번 새로고침하면서, 두 번째 응답에 로고가 없어도 이름이 남는지 본다.
 * 사용자가 위젯에 직접 적은 이름이 있으면 응답과 상관없이 그 이름이 보이는지도 함께 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class UsageSyncPartnerNameTest {

    private lateinit var server: MockWebServer

    /** 마이페이지 홈이 사업자 로고(alt 글자)를 그리는지. 두 번째 조회에서 false로 바꾼다 */
    private var showLogo = true

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = when {
                    path.contains("mypageMain.do") -> mainPage(showLogo)
                    path.contains("getUsed.thym") -> used
                    path.contains("circuitAthnList.do") -> circuitPage()
                    // "내 회선 정보" 화면에도 이번에는 사업자 로고가 없다
                    path.contains("mypageContView.do") -> mainPage(withLogo = false)
                    path.contains("mypageMainCheck.json") -> """{"checkLogin":"Y"}"""
                    else -> ""
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/html;charset=UTF-8")
                    .setBody(body)
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun mainPage(withLogo: Boolean) = """
        <html><body><header>
        <span class="my-menu-plan-info">
          <div class="company-logo-wrap"><img class="my-menu-plan-logo" src="/logo.png"${if (withLogo) " alt=\"핀다이렉트\"" else ""}></div>
        </span>
        <ul class="my-menu-line-list">
          <li role="option" class="my-menu-line-option is-selected is-primary" data-number="$MAIN_PHONE" onclick="changeCircuit('4', 'Y')">
            <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            <span class="my-menu-line-option-number">$MAIN_PHONE</span>
          </li>
          <li role="option" class="my-menu-line-option" data-number="$OTHER_PHONE" onclick="changeCircuit('1', 'Y')">
            <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
            <span class="my-menu-line-option-number">$OTHER_PHONE</span>
          </li>
        </ul><p>${"마이페이지 안내 문구입니다. ".repeat(40)}</p></header></body></html>
    """.trimIndent()

    /** 회선 관리 화면. 대표번호인 줄에만 라벨 글자가 있다 */
    private fun circuitPage() = """
        <html><body>
        <div class="lineMyPhone">
          <strong class="phone">$MAIN_PHONE</strong>
          <span class="colorLabel">대표번호</span>
        </div>
        <div class="lineMyPhone">
          <strong class="phone">$OTHER_PHONE</strong>
          <span class="colorLabel"></span>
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

    private suspend fun newSync(context: Application, store: UsageStore): UsageSync {
        val settings = SettingsStore(context)
        // 세션 선연장 요청이 끼어들지 않게 마지막 연장을 방금으로 둔다
        settings.setSessionExtendedAt(System.currentTimeMillis())
        return UsageSync(
            context = context,
            repository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))),
            store = store,
            settings = settings,
            scheduler = RefreshScheduler(context, settings),
            keepAlive = SessionKeepAlive(context),
            notifier = Notifier(context),
            refreshLog = RefreshLog(context),
        )
    }

    @Test
    fun `한 번 알아낸 통신사 이름은 이후 응답에 이름이 없어도 유지된다`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = UsageStore(context)
        val sync = newSync(context, store)

        // 1) 사업자 로고(alt)가 있는 응답: 이름을 알아낸다
        showLogo = true
        assertEquals(SyncStatus.OK, sync.refresh(fromBackground = true))
        val first = store.state.first()
        assertEquals("핀다이렉트", first.snapshot?.partnerName)
        assertEquals("핀다이렉트", first.knownPartnerNames[MAIN_PHONE])
        // 앱에서 보는 회선의 값도 lineSnapshots에 남아 이름이 보존된다
        assertEquals("핀다이렉트", first.lineSnapshot(MAIN_PHONE)?.partnerName)

        // 2) 사업자 로고가 빠진 응답: 이름이 비어 와도 알고 있던 이름을 쓴다
        showLogo = false
        assertEquals(SyncStatus.OK, sync.refresh(fromBackground = true))
        val second = store.state.first()
        assertEquals("핀다이렉트", second.snapshot?.partnerName)
        assertEquals("핀다이렉트", second.knownPartnerNames[MAIN_PHONE])
        assertEquals("핀다이렉트", second.lineSnapshot(MAIN_PHONE)?.partnerName)
        // 위젯·화면 제목도 요금제 이름으로 바뀌지 않는다
        assertEquals("핀다이렉트", second.lineName(MAIN_PHONE))
    }

    @Test
    fun `위젯에 직접 적은 이름은 사이트 응답과 상관없이 그대로 보인다`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = UsageStore(context)
        val sync = newSync(context, store)
        // 이 위젯(7번)은 대표번호 회선을 보여 주고, 사용자가 이름을 직접 적어 두었다
        store.update {
            UsageState(
                status = SyncStatus.OK,
                widgetLines = mapOf(7 to MAIN_PHONE),
                widgetCustomNames = mapOf(7 to "핀다이렉트"),
            )
        }

        // 사이트는 이번에도 사업자 이름을 주지 않는다
        showLogo = false
        assertEquals(SyncStatus.OK, sync.refresh(fromBackground = true))

        val state = store.state.first()
        // 자동으로 알아낸 이름은 없지만, 직접 적은 이름은 그대로 위젯 제목이 된다
        assertNull(state.snapshot?.partnerName)
        assertEquals("핀다이렉트", state.widgetLineInfo(7)?.name)
    }

    private companion object {
        const val MAIN_PHONE = "010-23**-*933"
        const val OTHER_PHONE = "010-77**-*800"
    }
}
