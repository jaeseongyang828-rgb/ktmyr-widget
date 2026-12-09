package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrHeaders
import io.github.jaeseongyang828.ktmyrwidget.data.api.WebViewPageData
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * 가짜 서버로 "회선 목록 → (필요하면) 회선 변경 → 사용량" 순서와 실패 갈래를 확인한다.
 * 응답 본문은 ktmyr.com이 실제로 준 HTML 조각의 개인정보만 지운 것이다.
 */
class UsageRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var repository: UsageRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/")))
    }

    @After
    fun tearDown() = server.shutdown()

    private companion object {
        /** 앱이 WebView에서 받아 쓰는 모바일 머리글 대신 시험에서 쓰는 값 */
        const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Mobile) TestWebView"
    }

    private fun html(body: String) =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html;charset=UTF-8").setBody(body)

    /** WebView가 읽은 DOM의 회선 줄 (번호·seq·요금제·지금 세션의 회선) */
    private fun domLine(seq: String, number: String, plan: String, selected: Boolean = false) =
        LineItem(
            line = UsageLine(seq = seq, phoneMasked = number, planName = plan, primary = false, authenticated = true),
            selected = selected,
        )

    private fun json(body: String) =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json;charset=UTF-8").setBody(body)

    private fun line(
        seq: String,
        number: String,
        plan: String,
        selected: Boolean = false,
        auth: String = "Y",
        primary: Boolean = false,
    ) = """
        <li role="option" class="my-menu-line-option${if (selected) " is-selected" else ""}${if (primary) " is-primary" else ""}" data-number="$number" onclick="changeCircuit('$seq', '$auth')">
          <span class="my-menu-line-option-info">
            <span class="my-menu-line-option-plan">$plan</span>
            <span class="my-menu-line-option-number">$number</span>
          </span>
        </li>
    """.trimIndent()

    /**
     * 세션이 바뀌면 같은 번호라도 seq가 달라진다 (2026-12-05 실측: 010-23**-*933이 어떤 세션은 4, 어떤 세션은 0).
     * 지난 세션에 010-59**-*662를 seq 2로 보고 있었어도, 이번 세션에서는 번호로 찾아 seq 3으로 바꾼다.
     */
    private fun rotatedMainPage(selectedNumber: String) = """
        <html><body><header><ul class="my-menu-line-list">
        ${line("0", "010-23**-*933", "L.POINT 스마트", selected = selectedNumber == "010-23**-*933")}
        ${line("1", "010-57**-*717", "L.POINT 스마트", selected = selectedNumber == "010-57**-*717")}
        ${line("2", "010-77**-*800", "[K] 5G 25GB_M", selected = selectedNumber == "010-77**-*800")}
        ${line("3", "010-59**-*662", "쉐이크 5G 200GB+_밀리의서재", selected = selectedNumber == "010-59**-*662")}
        ${line("4", "010-83**-*300", "5G든든한200분10G", selected = selectedNumber == "010-83**-*300")}
        </ul></header></body></html>
    """.trimIndent()

    /** 5회선 계정의 마이페이지 홈. 세션의 회선(selectedSeq)만 is-selected로, primarySeq만 is-primary로 그려진다 */
    private fun mainPageFor(selectedSeq: String, partner: String? = null, primarySeq: String? = null) = """
        <html><body><header>
        ${partner?.let { lineCard(it) } ?: ""}
        <ul class="my-menu-line-list">
        ${line("4", "010-23**-*933", "L.POINT 스마트", selected = selectedSeq == "4", primary = primarySeq == "4")}
        ${line("0", "010-57**-*717", "L.POINT 스마트", selected = selectedSeq == "0", primary = primarySeq == "0")}
        ${line("1", "010-77**-*800", "[K] 5G 25GB_M", selected = selectedSeq == "1", primary = primarySeq == "1")}
        ${line("2", "010-59**-*662", "쉐이크 5G 200GB+_밀리의서재", selected = selectedSeq == "2", primary = primarySeq == "2")}
        ${line("3", "010-83**-*300", "5G든든한200분10G", selected = selectedSeq == "3", primary = primarySeq == "3")}
        </ul></header></body></html>
    """.trimIndent()

    /** 홈의 "지금 회선" 카드. 사업자 로고의 alt가 통신사 이름이다 (2026-12-05 실측) */
    private fun lineCard(partner: String) = """
        <div class="my-menu-line-select">
          <button type="button" class="my-menu-line-btn"><img src="/web/logo.png" alt="$partner"><span class="my-menu-line-number">010-23**-*933</span></button>
        </div>
    """.trimIndent()

    /** "내 회선 정보" 화면. 회선마다 사업자 로고가 그려져 이름이 alt에 들어 있다 (v1.1.4) */
    private val contPageWithPartner = """
        <html><body>
        <div onclick="changeCircuit('4', 'Y')">
          <button type="button" class="phoneLine"><img src="/a.png" alt="핀다이렉트"><strong class="phone">010-23**-*933</strong><span class="product prd4">L.POINT 스마트</span></button>
        </div>
        <div onclick="changeCircuit('1', 'Y')">
          <button type="button" class="phoneLine"><img src="/b.png" alt="쉐이크모바일"><strong class="phone">010-77**-*800</strong><span class="product prd1">[K] 5G 25GB_M</span></button>
        </div>
        </body></html>
    """.trimIndent()

    /** 헤더 줄에 회선 구분값이 다 있는 "내 회선 정보" 화면. 회선 목록에는 이름이 없고 본문 버튼에만 로고가 있다 */
    private val contPageWithHeaderAndPartner = """
        <html><body>
        <header><ul class="my-menu-line-list">
          <li class="my-menu-line-option is-selected" data-number="010-23**-*933" onclick="changeCircuit('4', 'Y')">
            <span class="my-menu-line-option-plan">L.POINT 스마트</span>
          </li>
          <li class="my-menu-line-option" data-number="010-77**-*800" onclick="changeCircuit('1', 'Y')">
            <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
          </li>
        </ul></header>
        <div onclick="changeCircuit('4', 'Y')">
          <button type="button" class="phoneLine"><img src="/a.png" alt="핀다이렉트"><strong class="phone">010-23**-*933</strong></button>
        </div>
        <div onclick="changeCircuit('1', 'Y')">
          <button type="button" class="phoneLine"><img src="/b.png" alt="쉐이크모바일"><strong class="phone">010-77**-*800</strong></button>
        </div>
        </body></html>
    """.trimIndent()

    /** 지금 세션은 seq 4(010-23**-*933)를 보고 있는 5회선 계정 */
    private val mainPage = mainPageFor("4")

    private val used = """
        <div id="myusedArea">
          <span class="range">2026.12.01 ~ 2026.12.31</span>
          <path id="usageArc" data-free-min-cur-p="25.00" data-free-min-use-p="0.03"></path>
          <div class="progress_item">
            <strong class="progress_label">음성</strong>
            <span class="progress_remaining">기본제공</span>
            <span class="info_used">기본제공</span><span class="info_total">기본제공</span>
          </div>
          <div class="progress_item">
            <strong class="progress_label">영상</strong>
            <span class="progress_remaining">1시간40분0초 남음</span>
            <span class="info_used">0초 사용</span><span class="info_total">1시간40분0초 제공</span>
          </div>
          <div class="progress_item">
            <strong class="progress_label">문자</strong>
            <span class="progress_remaining">100건 남음</span>
            <span class="info_used">0건 사용</span><span class="info_total">100건 제공</span>
          </div>
        </div>
    """.trimIndent()

    /** 회선이 하나뿐인 계정의 마이페이지 홈 (그 회선이 세션의 회선으로 표시되지 않았다) */
    private val oneLinePage = """
        <html><body><header><ul class="my-menu-line-list">
        ${line("1", "010-77**-*800", "[K] 5G 25GB_M")}
        </ul>
        <p>${"마이페이지 안내 문구입니다. ".repeat(40)}</p>
        </header></body></html>
    """.trimIndent()

    /** 로그인은 됐지만 홈에 회선 목록이 없는 응답 (길이는 충분하지만 changeCircuit도 회선 목록도 없다) */
    private val noLinesPage = """
        <html><body><div class="my-menu">${"회선 정보를 준비하고 있습니다. ".repeat(40)}</div></body></html>
    """.trimIndent()

    /** 사이트의 "내 회선 정보" 화면. 홈에 회선 목록이 없을 때 회선을 찾는 대체 경로 */
    private val contPage = """
        <html><body>
        <div class="line_row is-selected" data-number="010-23**-*933">
          <button class="phoneLine" onclick="changeCircuit('4', 'Y')"><strong class="phone">010-23**-*933</strong><span class="product prd4">L.POINT 스마트</span></button>
        </div>
        <div class="line_row" data-number="010-77**-*800">
          <button class="phoneLine" onclick="changeCircuit('1', 'Y')"><strong class="phone">010-77**-*800</strong><span class="product prd4">[K] 5G 25GB_M</span></button>
        </div>
        </body></html>
    """.trimIndent()

    /** 실제 "내 회선 정보" 화면처럼, seq 없는 리뉴얼 헤더와 changeCircuit 본문 목록이 한 페이지에 함께 온다 */
    private val contPageWithHeader = """
        <html><body>
        <header><ul class="my-menu-line-list">
          <li class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              <span class="my-menu-line-option-number">010-23**-*933</span>
            </span>
          </li>
          <li class="my-menu-line-option" data-number="010-77**-*800">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
              <span class="my-menu-line-option-number">010-77**-*800</span>
            </span>
          </li>
        </ul></header>
        <div onclick="changeCircuit('4', 'Y')">
          <button type="button" class="phoneLine" aria-selected="true">
            <span class="colorLabel">대표번호</span>
            <span class="labelGroup">
              <span class="product prd4">L.POINT 스마트</span>
              <strong class="phone">010-23**-*933</strong>
            </span>
          </button>
        </div>
        <div onclick="changeCircuit('1', 'Y')">
          <button type="button" class="phoneLine" aria-selected="false">
            <span class="labelGroup">
              <span class="product prd1">[K] 5G 25GB_M</span>
              <strong class="phone">010-77**-*800</strong>
            </span>
          </button>
        </div>
        </body></html>
    """.trimIndent()

    /** 세션이 끝났을 때 getUsed.thym이 HTTP 200으로 주는 조각 (사이트의 실제 응답) */
    private val sessionProblem = """
        <html lang="ko"> <div class="loadingBarFail"> <div class="imgWrap">
        <img src="https://ktmyr.com/web/kmvno/assets/images/common/img_fail.svg" alt="fail"> </div>
        <p>로그인 세션에 문제가 발생하였습니다.</p> </div> </html>
    """.trimIndent()

    @Test
    fun `이미 보고 있는 회선이면 회선 변경 없이 사용량만 조회한다`() = runBlocking {
        server.enqueue(html(mainPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("4", fetch.seq)
        assertEquals("[K] 5G 25GB_M", fetch.lines[2].planName)
        assertEquals(5, fetch.lines.size)
        assertEquals("010-23**-*933", fetch.snapshot.phoneMasked)
        assertEquals(true, fetch.snapshot.voice!!.unlimited)
        assertEquals(Quota(6000, 0), fetch.snapshot.video)
    }

    @Test
    fun `홈 카드의 사업자 로고에서 통신사 이름을 채운다`() = runBlocking {
        // 2026-12-05 실측: mypageMain.do의 지금 회선 카드에 `<img alt="핀다이렉트">`가 있다 (v1.1.4)
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트")))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals("핀다이렉트", fetch.snapshot.partnerName)
        // 로고를 홈에서 읽었으므로 "내 회선 정보" 화면을 더 부르지 않는다
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `홈에 사업자 로고가 없으면 내 회선 정보 화면에서 통신사 이름을 찾는다`() = runBlocking {
        server.enqueue(html(mainPage))
        server.enqueue(html(used))
        server.enqueue(html(contPageWithPartner))

        val fetch = repository.fetchUsage()

        assertEquals("핀다이렉트", fetch.snapshot.partnerName)
        server.takeRequest()
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `회선 목록에 통신사 이름이 없어도 내 회선 정보 화면 본문에서 찾는다`() = runBlocking {
        // 헤더 줄에 회선 구분값이 다 있으면 parseLines는 본문 회선 버튼을 읽지 않는다.
        // 통신사 이름은 본문 버튼의 사업자 로고에서 따로 찾아야 한다 (v1.1.4)
        server.enqueue(html(mainPage))
        server.enqueue(html(used))
        server.enqueue(html(contPageWithHeaderAndPartner))

        val fetch = repository.fetchUsage()

        assertEquals("핀다이렉트", fetch.snapshot.partnerName)
    }

    @Test
    fun `회선을 바꾸면 통신사 이름도 바뀐 회선 것이라야 한다`() = runBlocking {
        // 다시 연 화면의 카드에는 바뀐 회선의 로고가 그려진다. 예전 회선(핀다이렉트) 이름을 남기지 않는다
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트")))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("1", partner = "쉐이크모바일")))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("1")

        assertEquals("1", fetch.seq)
        assertEquals("쉐이크모바일", fetch.snapshot.partnerName)
        assertEquals("010-77**-*800", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `회선 줄에 사업자 이름이 있으면 그 회선 것을 쓴다`() = runBlocking {
        // "내 회선 정보" 화면을 읽어 회선마다 이름이 있으면, 홈 카드의 이름보다 그 줄의 이름이 정확하다
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPageWithPartner))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(listOf("핀다이렉트", "쉐이크모바일"), fetch.lines.map { it.partnerName })
        assertEquals("핀다이렉트", fetch.snapshot.partnerName)
    }

    @Test
    fun `세션이 바뀌어 seq가 달라져도 번호로 같은 회선을 찾는다`() = runBlocking {
        // 지난 세션에는 010-59**-*662를 seq 2로 보고 있었다. 이번 세션 목록은 같은 번호가 seq 3이다
        server.enqueue(html(rotatedMainPage("010-77**-*800")))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(rotatedMainPage("010-59**-*662")))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage(selectedSeq = "2", selectedPhone = "010-59**-*662")

        server.takeRequest()
        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        // 지난번 seq(2)가 아니라, 번호로 찾은 이번 세션의 seq(3)을 보낸다
        assertEquals("selectCtn=3", change.body.readUtf8())
        assertEquals("3", fetch.seq)
        assertEquals("쉐이크 5G 200GB+_밀리의서재", fetch.snapshot.planName)
        assertEquals("010-59**-*662", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `다른 회선을 고르면 회선을 바꾸고 마이페이지를 다시 연 뒤 그 회선 사용량을 조회한다`() = runBlocking {
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        // 회선 변경 뒤 사이트(location.reload)처럼 마이페이지를 한 번 더 연다
        server.enqueue(html(mainPageFor("2")))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("2")

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        assertEquals("selectCtn=2", change.body.readUtf8())
        val reload = server.takeRequest()
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, reload.requestUrl!!.encodedPath)
        // 다시 여는 화면은 회선 구분값·is-selected가 모두 그려지는 데스크톱 머리글로 받는다 (v1.1.0)
        assertEquals(KtmyrApi.DESKTOP_USER_AGENT, reload.getHeader("User-Agent"))
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("2", fetch.seq)
        assertEquals("쉐이크 5G 200GB+_밀리의서재", fetch.snapshot.planName)
        assertEquals("010-59**-*662", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `회선을 바꿨는데 화면이 다른 회선을 계속 보여 주면 사용량을 읽지 않고 이유를 남긴다`() {
        // 회선 변경은 성공했다고 답했지만, 다시 연 마이페이지가 아직 대표번호(seq 4)를 세션의 회선으로 보여 준다.
        // 그 사용량을 바꾼 회선 것(seq 2)으로 저장하지 않는다
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("4")))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage("2") } }
        assertTrue(error.detail!!.contains("010-23**-*933"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `다시 연 화면을 읽지 못해도 회선 변경 뒤 사용량은 그대로 읽는다`() = runBlocking {
        // 새로고침 요청 자체는 보냈으므로, 응답을 읽지 못했다고 조회를 멈추지 않는다
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("2")

        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("2", fetch.seq)
        assertEquals("010-59**-*662", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `고른 회선이 목록에 없으면 첫 회선으로 돌아간다`() = runBlocking {
        // 목록의 첫 회선(seq 4)이 이미 보고 있는 회선이라 회선 변경 요청은 나가지 않는다
        server.enqueue(html(mainPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("GONE")

        server.takeRequest()
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("4", fetch.seq)
    }

    @Test
    fun `회선 변경이 실패하면 사용량을 읽지 않고 서버 오류`() {
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"resultMsg":"회선 인증이 필요합니다."}"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage("2") } }
        assertEquals("회선 인증이 필요합니다.", error.message)
        // 사용량 조회로 넘어가지 않았다 (다른 회선 값을 이 회선 것으로 잘못 저장하지 않는다)
        assertEquals(2, server.requestCount)
    }

    // ------------------------------------------------- 위젯 회선 빠른 조회 (v1.2.1)

    @Test
    fun `위젯 회선은 마이페이지를 다시 읽지 않고 회선 변경과 사용량만 조회한다`() = runBlocking {
        // v1.2.1: 5회선 새로고침이 1분을 넘겨 "갱신 중"에 머물던 원인은 회선마다 마이페이지와 WebView를
        // 처음부터 다시 열던 것이었다. 위젯 회선은 이미 아는 줄(seq·번호·요금제)로 두 요청만 보낸다
        var webCalled = false
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            webCalled = true
            WebViewPageData()
        }
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(used))

        val snapshot = webRepository.fetchUsageFast(
            UsageLine(
                seq = "2",
                phoneMasked = "010-59**-*662",
                planName = "쉐이크 5G 200GB+_밀리의서재",
                partnerName = "프리티",
            ),
        )

        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        assertEquals("selectCtn=2", change.body.readUtf8())
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        // 마이페이지(모바일·데스크톱)도 WebView도 부르지 않는다
        assertEquals(2, server.requestCount)
        assertFalse(webCalled)
        assertEquals("010-59**-*662", snapshot.phoneMasked)
        assertEquals("프리티", snapshot.partnerName)
        assertEquals("쉐이크 5G 200GB+_밀리의서재", snapshot.planName)
        assertEquals(25L * 1024 * 1024, snapshot.data!!.total)
        assertEquals(Quota(6000, 0), snapshot.video)
    }

    @Test
    fun `빠른 조회도 줄에 사업자 이름이 없으면 넘겨받은 이름을 쓴다`() = runBlocking {
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(used))

        val snapshot = repository.fetchUsageFast(
            UsageLine(seq = "1", phoneMasked = "010-77**-*800", planName = "[K] 5G 25GB_M"),
            fallbackPartnerName = "쉐이크모바일",
        )

        assertEquals("쉐이크모바일", snapshot.partnerName)
        // 이름을 찾으러 "내 회선 정보" 화면을 부르지 않는다
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `빠른 조회에서 이름을 어디에도 없으면 내 회선 정보 화면을 한 번 본다`() = runBlocking {
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(used))
        server.enqueue(html(contPageWithPartner))

        val snapshot = repository.fetchUsageFast(
            UsageLine(seq = "4", phoneMasked = "010-23**-*933", planName = "L.POINT 스마트"),
        )

        assertEquals("핀다이렉트", snapshot.partnerName)
        val paths = List(3) { server.takeRequest().requestUrl!!.encodedPath }
        assertEquals(
            listOf(KtmyrApi.CIRCUIT_CHANGE_PATH, KtmyrApi.USAGE_PATH, KtmyrApi.LINE_LIST_PAGE_PATH),
            paths,
        )
    }

    @Test
    fun `회선 구분값이 없는 줄만 기존 경로로 조회한다`() = runBlocking {
        // 요금제 이름만 있는 목록의 줄은 회선을 바꿀 수 없다. 이런 예외적인 줄만 마이페이지를 읽는 경로로 간다
        server.enqueue(html(mainPage))
        server.enqueue(html(used))
        server.enqueue(html(contPageWithPartner))

        val snapshot = repository.fetchUsageFast(
            UsageLine(seq = "", phoneMasked = "010-23**-*933", planName = "L.POINT 스마트"),
        )

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("010-23**-*933", snapshot.phoneMasked)
    }

    @Test
    fun `빠른 조회에서 사용량 형식이 바뀌면 이유를 남긴다`() {
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html("""<div class="myusedArea">알 수 없는 화면</div>"""))

        val error = assertThrows(KtmyrException.Server::class.java) {
            runBlocking { repository.fetchUsageFast(UsageLine(seq = "2", phoneMasked = "010-59**-*662")) }
        }
        assertEquals("사용량 형식 불일치: 알 수 없는 화면", error.detail)
    }

    @Test
    fun `빠른 조회에서 세션이 끝났으면 다시 로그인`() {
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(sessionProblem))
        server.enqueue(json("""{"checkLogin":"N"}"""))

        assertThrows(KtmyrException.NeedLogin::class.java) {
            runBlocking { repository.fetchUsageFast(UsageLine(seq = "2", phoneMasked = "010-59**-*662")) }
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `회선 변경만으로 세션이 바뀌었는지 데스크톱 마이페이지로 확인한다`() = runBlocking {
        // 사이트의 changeCircuit()은 회선 변경 뒤 location.reload()를 부른다. 회선 변경 요청만으로 세션 회선이
        // 바뀌지 않는 경우에 대비해, 한 번 다시 열어 바뀐 회선이 세션의 회선이 되었는지 확인한다 (v1.2.1)
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("1")))
        server.enqueue(html(used))

        val snapshot = repository.fetchUsageFast(
            UsageLine(seq = "1", phoneMasked = "010-77**-*800", partnerName = "쉐이크모바일"),
            reloadAfterSelect = true,
        )

        val paths = List(3) { server.takeRequest().requestUrl!!.encodedPath }
        assertEquals(
            listOf(KtmyrApi.CIRCUIT_CHANGE_PATH, KtmyrApi.MAIN_PAGE_PATH, KtmyrApi.USAGE_PATH),
            paths,
        )
        assertEquals("010-77**-*800", snapshot.phoneMasked)
        assertEquals("쉐이크모바일", snapshot.partnerName)
    }

    @Test
    fun `다시 연 화면이 아직 다른 회선이면 그 회선 값을 저장하지 않는다`() {
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("4")))

        val error = assertThrows(KtmyrException.Server::class.java) {
            runBlocking {
                repository.fetchUsageFast(
                    UsageLine(seq = "1", phoneMasked = "010-77**-*800"),
                    reloadAfterSelect = true,
                )
            }
        }
        assertTrue(error.detail!!.contains("다른 회선"))
        // 사용량을 읽지 않았다 (대표번호 사용량을 이 회선 것으로 보여 주지 않는다)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `지금 세션의 회선을 데스크톱 마이페이지에서 읽는다`() = runBlocking {
        server.enqueue(html(mainPageFor("2")))
        assertEquals("2", repository.selectedSeqNow())
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)

        // 읽지 못하면 null (확인할 수 없을 뿐, 조회를 멈추지 않는다)
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(null, repository.selectedSeqNow())
    }

    @Test
    fun `위젯 회선 사업자 이름은 내 회선 정보 화면 한 번으로 찾는다`() = runBlocking {
        server.enqueue(html(contPageWithPartner))

        val names = repository.partnerNames(listOf("010-23**-*933", "010-77**-*800", "010-99**-*999"))

        assertEquals(mapOf("010-23**-*933" to "핀다이렉트", "010-77**-*800" to "쉐이크모바일"), names)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `이름을 찾을 회선이 없으면 화면을 부르지 않는다`() = runBlocking {
        assertEquals(emptyMap<String, String>(), repository.partnerNames(emptyList()))
        assertEquals(0, server.requestCount)
    }

    // --------------------------------------- 회선 관리 화면의 실시간 대표번호 (v1.4.4)

    /** 회선 관리 화면(circuitAthnList.do). 대표번호인 줄에만 라벨 글자가 있다 */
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
        <div class="lineMyPhone">
          <strong class="phone">010-59**-*662</strong>
          <span class="colorLabel">${if (primaryNumber == "010-59**-*662") "대표번호" else ""}</span>
        </div>
        </body></html>
    """.trimIndent()

    @Test
    fun `회선 관리 화면에서 바뀐 대표번호를 감지해 새 대표회선으로 따라간다`() = runBlocking {
        // 마이페이지 홈은 아직 옛 대표번호(seq 4)를 is-primary로 그리지만, 회선 관리 화면에는 바뀐 대표번호가 있다
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(html(circuitPage("010-77**-*800")))

        val fetch = repository.fetchUsage(livePrimary = true)

        // 회선 관리 화면은 회선을 바꾸지 않고 한 번만 읽는다 (회선 변경 요청 없음)
        val paths = List(3) { server.takeRequest().requestUrl!!.encodedPath }
        assertEquals(
            listOf(KtmyrApi.MAIN_PAGE_PATH, KtmyrApi.USAGE_PATH, KtmyrApi.CIRCUIT_AUTH_LIST_PATH),
            paths,
        )
        // 홈의 옛 표시 대신 회선 관리 화면의 대표번호(010-77**-*800)만 대표로 남는다
        assertEquals(listOf(false, false, true, false, false), fetch.lines.map { it.primary })
        assertEquals("010-77**-*800", fetch.lines.first { it.primary }.phoneMasked)
        // UsageSync가 이 목록으로 판단하는 대표회선 자동 전환: 알고 있던 키와 달라서 그 회선을 따라간다
        assertEquals("1", primaryFollowTarget("010-23**-*933", fetch.lines)?.seq)
        assertEquals("010-77**-*800", nextPrimaryKey("010-23**-*933", fetch.lines))
        // 대표번호가 그대로면 전환하지 않는다
        assertEquals(null, primaryFollowTarget("010-77**-*800", fetch.lines))
    }

    @Test
    fun `회선 관리 화면을 읽지 못해도 새로고침은 그대로 된다`() = runBlocking {
        // 덧붙여 부르는 화면이 500으로 답해도 사용량 조회는 깨지지 않고, 홈의 표시를 그대로 둔다
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(MockResponse().setResponseCode(500))

        val fetch = repository.fetchUsage(livePrimary = true)

        assertEquals("4", fetch.seq)
        assertEquals(listOf(true, false, false, false, false), fetch.lines.map { it.primary })
        assertEquals(25L * 1024 * 1024, fetch.snapshot.data!!.total)
    }

    @Test
    fun `회선 관리 화면에 대표번호 라벨이 없으면 홈의 표시를 그대로 둔다`() = runBlocking {
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(html(circuitPage("없음")))

        val fetch = repository.fetchUsage(livePrimary = true)

        assertEquals(listOf(true, false, false, false, false), fetch.lines.map { it.primary })
    }

    @Test
    fun `회선 관리 화면이 세션 만료를 알리면 다시 로그인`() {
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트", primarySeq = "4")))
        server.enqueue(html(used))
        server.enqueue(MockResponse().setResponseCode(401))

        assertThrows(KtmyrException.NeedLogin::class.java) {
            runBlocking { repository.fetchUsage(livePrimary = true) }
        }
    }

    @Test
    fun `로그인 화면이 내려오면 다시 로그인`() {
        // 화면에 로그인 입력 칸이 있고, 로그인 확인도 N이면 세션이 끝난 것이다
        server.enqueue(html("""<html><body><input type="text" id="mbrId" name="mbrId" /></body></html>"""))
        server.enqueue(json("""{"checkLogin":"N"}"""))
        assertThrows(KtmyrException.NeedLogin::class.java) { runBlocking { repository.fetchUsage() } }
    }

    @Test
    fun `로그인한 페이지에 로그인 주소가 섞여 있어도 사용량을 읽는다`() = runBlocking {
        // v1.0.5까지는 comLoginForm.do 글자를 보고 로그인 화면으로 오판해 다시 로그인으로 튕겼다
        server.enqueue(html(mainPage.replace("<html><body>", """<html><body><script>if (loginYn == "N") { location.href = "/fe/mypage/com/comLoginForm.do"; }</script>""")))
        server.enqueue(html(used))
        // 홈에 사업자 로고가 없어 통신사 이름을 "내 회선 정보" 화면에서 한 번 더 읽는다 (v1.1.4)
        server.enqueue(html(contPage))

        val fetch = repository.fetchUsage()

        assertEquals("4", fetch.seq)
        // 로그인 확인 JSON을 다시 몰지 않는다 (홈 화면·사용량·내 회선 정보 세 번)
        assertEquals(3, server.requestCount)
        server.takeRequest()
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `화면이 로그인 화면 같아도 로그인 확인이 Y면 세션 만료로 보지 않는다`() {
        // 헤더·스크립트 때문에 로그인 화면처럼 보이는 정상 페이지: 로그인 확인 JSON이 Y를 주면
        // 다시 로그인하라고 하지 않고, 회선 목록을 읽지 못한 오류로 끝낸다
        server.enqueue(html("""<html><body><input type="text" id="mbrId" name="mbrId" /></body></html>"""))
        server.enqueue(json("""{"checkLogin":"Y"}"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }
        // 짧은 응답은 화면이 아니라 오류·점검 안내 조각으로 보고, 무엇이 왔는지 같이 남긴다
        assertTrue(error.detail!!.startsWith("마이페이지 화면이 비어 있어요"))
    }

    @Test
    fun `사용량 조각이 세션 문제를 알리면 서버 오류가 아니라 다시 로그인`() {
        // v1.0.6의 폰: 로그인은 됐는데 getUsed.thym이 200과 이 조각을 줘서 "HTTP 200" 오류로 멈췄다
        server.enqueue(html(mainPage))
        server.enqueue(html(sessionProblem))
        server.enqueue(json("""{"checkLogin":"N"}"""))

        assertThrows(KtmyrException.NeedLogin::class.java) { runBlocking { repository.fetchUsage() } }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `사용량 조각이 세션 문제를 알려도 로그인 확인이 Y면 이유를 남긴다`() {
        // 세션은 살아 있는데 사용량 주소만 거절한 경우다. 다시 로그인으로 튕기지 않고 무엇이 왔는지 남긴다
        server.enqueue(html(mainPage))
        server.enqueue(html(sessionProblem))
        server.enqueue(json("""{"checkLogin":"Y"}"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }
        assertEquals("사용량 형식 불일치: 로그인 세션에 문제가 발생하였습니다.", error.detail)
    }

    @Test
    fun `사용량 형식이 바뀌면 무엇이 왔는지 이유를 남긴다`() {
        server.enqueue(html(mainPage))
        server.enqueue(html("""<div class="myusedArea">알 수 없는 화면</div>"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }
        assertEquals("사용량 형식 불일치: 알 수 없는 화면", error.detail)
        assertEquals(200, error.httpCode)
    }

    @Test
    fun `회선 변경이 세션 만료를 알리면 서버 오류가 아니라 다시 로그인`() {
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"RES":{"returnCode":"02"},"returnCode":"02","resultMsg":"로그인 세션에 문제가 발생하였습니다."}"""))
        server.enqueue(json("""{"checkLogin":"N"}"""))

        assertThrows(KtmyrException.NeedLogin::class.java) { runBlocking { repository.fetchUsage("2") } }
        // 세션이 끝났으니 사용량을 읽으러 가지 않는다 (다른 회선 값을 이 회선 것으로 잘못 저장하지 않는다)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `회선 변경이 로그인 안내를 해도 로그인 확인이 Y면 이유를 남긴다`() {
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"returnCode":"02","resultMsg":"로그인 세션에 문제가 발생하였습니다."}"""))
        server.enqueue(json("""{"checkLogin":"Y"}"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage("2") } }
        assertEquals("로그인 세션에 문제가 발생하였습니다.", error.detail)
        assertEquals(200, error.httpCode)
    }

    @Test
    fun `회선이 하나뿐이면 회선 변경 실패로 조회를 멈추지 않는다`() = runBlocking {
        // 사이트가 "바꿀 회선 없음"으로 답해도, 그 회선의 사용량은 그대로 볼 수 있어야 한다
        server.enqueue(html(oneLinePage))
        server.enqueue(json("""{"resultMsg":"회선을 변경할 수 없습니다."}"""))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("1")

        server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("1", fetch.seq)
        assertEquals("010-77**-*800", fetch.snapshot.phoneMasked)
    }

    /** 회선 목록(요금제)만 주고 번호는 주지 않는 JSON */
    private val products = """[{"seq":"4","prodNm":"L.POINT 스마트"},{"seq":"1","prodNm":"[K] 5G 25GB_M"}]"""

    /**
     * 모바일 화면에서 온 회선 목록: 번호와 요금제는 있지만 회선 구분값(seq)이 없다.
     * v1.0.8의 폰에서 이 모양이라 모든 줄의 seq가 ""가 되었고, 다른 회선을 눌러도 바뀌지 않았다.
     */
    private val mobileNoSeqPage = """
        <html><body><header><ul class="my-menu-line-list">
        <li class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933">
          <span class="my-menu-line-option-info">
            <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            <span class="my-menu-line-option-number">010-23**-*933</span>
          </span>
        </li>
        <li class="my-menu-line-option" data-number="010-77**-*800">
          <span class="my-menu-line-option-info">
            <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
            <span class="my-menu-line-option-number">010-77**-*800</span>
          </span>
        </li>
        </ul>
        <p>${"마이페이지 안내 문구입니다. ".repeat(40)}</p>
        </header></body></html>
    """.trimIndent()

    @Test
    fun `회선 목록에 회선 구분값이 없으면 데스크톱 헤더로 다시 읽는다`() = runBlocking {
        // 모바일 화면에는 seq가 없어서 회선을 바꿀 수 없다. 같은 주소를 데스크톱 머리글로 받으면
        // 회선마다 seq·번호·요금제가 모두 그려져 내려온다 (v1.0.9)
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(mainPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        val desktop = server.takeRequest()
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, desktop.requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.DESKTOP_USER_AGENT, desktop.getHeader("User-Agent"))
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(listOf("4", "0", "1", "2", "3"), fetch.lines.map { it.seq })
        assertEquals("4", fetch.seq)
        assertEquals("L.POINT 스마트", fetch.snapshot.planName)
        assertEquals("010-23**-*933", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `회선 구분값이 없으면 웹뷰 디엠에서 읽은 seq를 헤더 줄에 채운다`() = runBlocking {
        // 실기기에서 OkHttp 응답(m·d·c)에는 seq가 없고 브라우저 DOM에만 changeCircuit 호출이 있었다 (v1.1.2).
        // 로그인과 같은 쿠키로 실제 화면을 연 WebView에서 번호·seq를 읽어 헤더 줄과 합친다
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            WebViewPageData(
                lines = listOf(
                    domLine("0", "010-23**-*933", "L.POINT 스마트", selected = true),
                    domLine("1", "010-77**-*800", "[K] 5G 25GB_M"),
                ),
            )
        }
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(used))
        // 홈 응답에도 DOM에도 사업자 로고가 없어서, 통신사 이름은 "내 회선 정보" 화면에서 한 번 더 읽는다 (v1.1.4)
        server.enqueue(html(contPage))

        val fetch = webRepository.fetchUsage()

        // WebView에서 seq를 얻었으므로 데스크톱 요청은 보내지 않는다. 사업자 이름을 위해 "내 회선 정보"만 한 번 더 본다
        assertEquals(3, server.requestCount)
        assertEquals(listOf("0", "1"), fetch.lines.map { it.seq })
        // 헤더에서 읽은 번호·요금제는 그대로 남는다
        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        assertEquals(listOf("010-23**-*933", "010-77**-*800"), fetch.lines.map { it.phoneMasked })
        // DOM에서 지금 세션의 회선으로 표시된 줄을 그대로 쓴다 (회선 변경 요청 없음)
        assertEquals("0", fetch.seq)
        assertEquals("010-23**-*933", fetch.snapshot.phoneMasked)
        assertEquals("m:0/2, d:-, c:-, w:2/2, p:-", fetch.lineDiagnostics)
    }

    @Test
    fun `웹뷰에서 고른 회선으로 바꾸면 그 회선 사용량을 보여 준다`() = runBlocking {
        // 화면에서 다른 회선을 눌렀을 때도, WebView에서 읽은 seq로 회선을 바꿀 수 있다
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            WebViewPageData(
                lines = listOf(
                    domLine("0", "010-23**-*933", "L.POINT 스마트", selected = true),
                    domLine("1", "010-77**-*800", "[K] 5G 25GB_M"),
                ),
            )
        }
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("1")))
        server.enqueue(html(used))

        val fetch = webRepository.fetchUsage("1")

        server.takeRequest()
        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        assertEquals("selectCtn=1", change.body.readUtf8())
        assertEquals("1", fetch.seq)
        assertEquals("[K] 5G 25GB_M", fetch.snapshot.planName)
    }

    @Test
    fun `마이페이지 응답에 회선 구분값이 있으면 웹뷰를 부르지 않는다`() = runBlocking {
        var called = false
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            called = true
            WebViewPageData()
        }
        server.enqueue(html(mainPage))
        server.enqueue(html(used))

        val fetch = webRepository.fetchUsage()

        assertFalse(called)
        assertEquals("4", fetch.seq)
        assertEquals("m:5/5, d:-, c:-, w:-, p:-", fetch.lineDiagnostics)
    }

    @Test
    fun `홈 원시 HTML에 로고가 없어도 웹뷰 디엠에서 통신사 이름을 읽는다`() = runBlocking {
        // v1.1.5: mypageMain.do의 지금 회선 카드(my-menu-plan-info)는 JS가 그려서 OkHttp 응답에는 빠져 있다.
        // 같은 쿠키로 연 WebView DOM에서 회선과 함께 이름을 읽어 오면 "내 회선 정보" 화면을 더 부르지 않는다
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            WebViewPageData(
                lines = listOf(
                    domLine("0", "010-23**-*933", "L.POINT 스마트", selected = true),
                    domLine("1", "010-77**-*800", "[K] 5G 25GB_M"),
                ),
                currentPartnerName = "핀다이렉트",
            )
        }
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(used))

        val fetch = webRepository.fetchUsage()

        assertEquals("핀다이렉트", fetch.snapshot.partnerName)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `회선을 바꾼 뒤 새 화면에 로고가 없으면 웹뷰에서 그 회선의 통신사 이름을 읽는다`() = runBlocking {
        // 새로 연 마이페이지 HTML에 사업자 로고가 없으면(JS가 그리는 화면), 실제 DOM에서 새 회선의 이름을 확인한다.
        // 예전 회선(핀다이렉트) 이름을 바뀐 회선(쉐이크모바일)에 남기지 않는다 (v1.1.5)
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            WebViewPageData(currentPartnerName = "쉐이크모바일")
        }
        server.enqueue(html(mainPageFor("4", partner = "핀다이렉트")))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("1")))
        server.enqueue(html(used))

        val fetch = webRepository.fetchUsage("1")

        assertEquals("1", fetch.seq)
        assertEquals("쉐이크모바일", fetch.snapshot.partnerName)
        assertEquals("010-77**-*800", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `웹뷰를 읽지 못하면 데스크톱·내 회선 정보로 계속 찾는다`() = runBlocking {
        val webRepository = UsageRepository(KtmyrApi(OkHttpClient(), server.url("/"))) {
            throw IOException("webview unavailable")
        }
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPage))
        server.enqueue(html(used))

        val fetch = webRepository.fetchUsage()

        assertEquals(listOf("4", "1"), fetch.lines.map { it.seq })
        assertEquals("m:0/2, d:0/0, c:2/2, w:x, p:-", fetch.lineDiagnostics)
    }

    @Test
    fun `회선 구분값을 끝내 못 얻으면 요금제 이름만 남고 회선은 바꾸지 않는다`() = runBlocking {
        // 2026년 리뉴얼 마이메뉴: 모바일 목록에는 번호·요금제만 있고 seq가 없다.
        // 회선별 요금제 JSON의 seq는 상품 ID라서 회선 구분값으로 쓸 수 없다 (v1.1.2)
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        // 줄에 seq만 비어 있고 번호·요금제는 그대로 보인다
        assertEquals(listOf("", ""), fetch.lines.map { it.seq })
        assertEquals(listOf("010-23**-*933", "010-77**-*800"), fetch.lines.map { it.phoneMasked })
        assertEquals("", fetch.seq)
        assertEquals(25L * 1024 * 1024, fetch.snapshot.data!!.total)
    }

    @Test
    fun `데스크톱 화면에도 회선 구분값이 없으면 내 회선 정보 화면에서도 찾는다`() = runBlocking {
        // 회선 목록은 있는데 seq만 빈 상태에서는 v1.0.8이 "내 회선 정보" 화면을 건너뛰었다
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        server.takeRequest()
        server.takeRequest()
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        server.takeRequest()
        assertEquals(4, server.requestCount)
        assertEquals(listOf("4", "1"), fetch.lines.map { it.seq })
        assertEquals("4", fetch.seq)
    }

    @Test
    fun `데스크톱 화면을 받지 못해도 회선 목록을 계속 찾는다`() = runBlocking {
        // 대체 경로가 실패해도 조회를 끝내지 않는다 (다음 대체 경로인 "내 회선 정보" 화면으로 넘어간다)
        server.enqueue(html(noLinesPage))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(html(contPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(4, server.requestCount)
        assertEquals("4", fetch.seq)
        assertEquals("010-23**-*933", fetch.snapshot.phoneMasked)
    }

    @Test
    fun `회선별 요금제 JSON의 다른 이름 값도 회선 구분값으로 쓰지 않는다`() = runBlocking {
        // ctnSeq·lineSeq로 와도 상품 쪽 식별자일 수 있다. 잘못 보내면 다른 회선으로 바뀌므로 요금제 이름만 쓴다 (v1.1.2)
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("""[{"ctnSeq":"4","prodNm":"L.POINT 스마트"},{"lineSeq":"1","prodNm":"[K] 5G 25GB_M"}]"""))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("1")

        // 회선 변경 요청 없이 사용량만 읽었다
        repeat(4) { server.takeRequest() }
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(5, server.requestCount)
        assertTrue(fetch.lines.all { it.seq.isBlank() })
        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        assertEquals("", fetch.seq)
    }

    @Test
    fun `마이페이지 홈에 회선 목록이 없으면 내 회선 정보 화면에서 찾는다`() = runBlocking {
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPage))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("4", fetch.seq)
        assertEquals("L.POINT 스마트", fetch.snapshot.planName)
    }

    @Test
    fun `리뉴얼 헤더와 본문이 함께 온 내 회선 정보 화면으로 회선을 바꾼다`() = runBlocking {
        // v1.1.0의 폰: 헤더(.my-menu-line-option)에는 seq가 없고 본문 회선 버튼에만 changeCircuit이 있다.
        // 파서가 헤더만 읽고 돌아가 본문 목록을 못 봤고, 결국 "회선 정보를 읽지 못해..."가 떴다 (v1.1.1)
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPageWithHeader))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(mainPageFor("1")))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("1")

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        assertEquals("selectCtn=1", change.body.readUtf8())
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        // 회선 변경 뒤에는 다시 연 마이페이지의 목록(5줄)을 쓴다
        assertEquals(listOf("4", "0", "1", "2", "3"), fetch.lines.map { it.seq })
        assertEquals("1", fetch.seq)
        assertEquals("[K] 5G 25GB_M", fetch.snapshot.planName)
        assertEquals("010-77**-*800", fetch.snapshot.phoneMasked)
        // 어느 화면에서 seq를 얻었는지 진단에 남는다
        assertEquals("m:0/2, d:0/0, c:2/2, w:-, p:-", fetch.lineDiagnostics)
    }

    @Test
    fun `내 회선 정보 화면의 회선 목록을 헤더와 합쳐 번호·요금제·대표번호를 잃지 않는다`() = runBlocking {
        // 헤더 줄에는 번호·요금제·대표번호 표시가, 본문 줄에는 seq가 있다. 둘을 합쳐 목록을 만든다 (v1.1.1)
        server.enqueue(html(mobileNoSeqPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(contPageWithHeader))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(listOf("4", "1"), fetch.lines.map { it.seq })
        assertEquals(listOf("010-23**-*933", "010-77**-*800"), fetch.lines.map { it.phoneMasked })
        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        assertTrue(fetch.lines.first().primary)
        // 지금 세션의 회선(헤더의 is-selected)이 그대로 남아 회선을 함부로 바꾸지 않는다
        assertEquals("4", fetch.seq)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `회선별 요금제 목록이 껍데기에 싸여 와도 읽는다`() = runBlocking {
        // {"list":[...]}·{"data":[...]}·{"result":[...]} 처럼 감싸 보내는 응답 (v1.1.1)
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("""{"result":"success","list":[{"seq":"4","prodNm":"L.POINT 스마트"},{"seq":"1","prodNm":"[K] 5G 25GB_M"}]}"""))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        // 세 값은 상품 ID라서 회선 구분값으로 쓰지 않는다 (v1.1.2)
        assertTrue(fetch.lines.all { it.seq.isBlank() })
    }

    @Test
    fun `회선별 요금제 목록이 한 겹 더 싸여 와도 읽는다`() = runBlocking {
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("""{"data":{"list":[{"seq":"4","prodNm":"L.POINT 스마트"}]}}"""))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(listOf("L.POINT 스마트"), fetch.lines.map { it.planName })
        assertEquals("", fetch.lines.single().seq)
    }

    @Test
    fun `회선별 요금제 GET이 빈 목록이면 POST로 한 번 더 묻는다`() = runBlocking {
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("[]"))
        server.enqueue(json(products))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        val get = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_PRODUCT_PATH, get.requestUrl!!.encodedPath)
        assertEquals("GET", get.method)
        val post = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_PRODUCT_PATH, post.requestUrl!!.encodedPath)
        assertEquals("POST", post.method)
        assertEquals("XMLHttpRequest", post.getHeader("X-Requested-With"))
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        assertTrue(fetch.lines.all { it.seq.isBlank() })
    }

    @Test
    fun `회선 목록을 끝내 못 찾아도 사용량을 그대로 보여 준다`() = runBlocking {
        // v1.0.7의 폰: 로그인은 됐고 마이페이지 홈도 정상으로 받았는데 홈에 회선 목록 마크업만 없어서
        // "회선 목록 없음"으로 막혔다. 사용량 조각은 회선 목록 없이도 지금 세션 회선 기준으로 내려온다
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("[]"))
        // GET이 빈 목록이면 사이트 화면처럼 POST로 한 번 더 묻는다 (v1.1.1)
        server.enqueue(json("[]"))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.CIRCUIT_PRODUCT_PATH, server.takeRequest().requestUrl!!.encodedPath)
        // GET이 빈 목록이면 사이트 화면처럼 POST로 한 번 더 묻는다 (v1.1.1)
        val productPost = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_PRODUCT_PATH, productPost.requestUrl!!.encodedPath)
        assertEquals("POST", productPost.method)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        // 회선을 모르니 회선은 바꾸지 않고, 사용량만 보여 준다
        assertTrue(fetch.lines.isEmpty())
        assertEquals("", fetch.seq)
        // 진단 표시에도 요금제 JSON까지 빈 목록이었다는 사실이 남는다
        assertEquals("m:0/0, d:0/0, c:0/0, w:-, p:0/0", fetch.lineDiagnostics)
        assertEquals(25L * 1024 * 1024, fetch.snapshot.data!!.total)
        assertEquals(31457L, fetch.snapshot.data!!.used)
    }

    @Test
    fun `회선별 요금제 JSON은 요금제 이름만 채우고 회선을 바꾸지는 않는다`() = runBlocking {
        // 요금제 JSON의 seq는 상품 ID(예: 585210)다. 지금 보고 있는 회선도 알 수 없어서
        // 회선을 함부로 바꾸지 않고(회선 변경 요청 없이) 세션 회선의 사용량을 보여 준다 (v1.1.2)
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json(products))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage()

        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.LINE_LIST_PAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.CIRCUIT_PRODUCT_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(listOf("L.POINT 스마트", "[K] 5G 25GB_M"), fetch.lines.map { it.planName })
        assertTrue(fetch.lines.all { it.seq.isBlank() })
        assertEquals("", fetch.seq)
        assertEquals(25L * 1024 * 1024, fetch.snapshot.data!!.total)
    }

    @Test
    fun `회선 구분값을 모르면 화면에서 고른 회선으로 바꾸려 하지 않는다`() = runBlocking {
        // 목록에 seq가 없는데 상품 ID 같은 값을 회선 변경에 보내면 다른 회선으로 바뀔 수 있다
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json(products))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("1")

        // 회선 변경 요청이 나가지 않았다 (마지막은 사용량 조회)
        repeat(4) { server.takeRequest() }
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(5, server.requestCount)
        assertEquals("", fetch.seq)
        assertEquals(25L * 1024 * 1024, fetch.snapshot.data!!.total)
    }

    @Test
    fun `사용량까지 읽지 못하면 회선 목록도 비었었다는 사실을 함께 남긴다`() {
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(html(noLinesPage))
        server.enqueue(json("[]"))
        server.enqueue(json("[]"))
        server.enqueue(html("""<div class="myusedArea">알 수 없는 화면</div>"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }
        assertEquals(200, error.httpCode)
        assertTrue(error.detail!!.startsWith("사용량 형식 불일치: 알 수 없는 화면"))
        assertTrue(error.detail!!.contains("회선 목록 없음"))
    }

    @Test
    fun `로그인만 되고 회선 인증 전이면 무엇을 먼저 해야 하는지 알려 준다`() {
        // 헤더의 마이 버튼이 checkLogin("Y", "N")을 부르는 상태 = 로그인은 됬고 회선 인증은 안 됨.
        // 이때 사이트는 회선 목록도 사용량도 그리지 않으므로, 같은 오류를 반복하지 않게 안내한다
        val authNeededPage = """
            <html><body>
            <a href="javascript:void(0);" class="btn-my moType" onclick="checkLogin(&quot;Y&quot;, &quot;N&quot;);"><span class="ir">마이</span></a>
            <p>${"회선 인증을 먼저 해 주세요. ".repeat(30)}</p>
            </body></html>
        """.trimIndent()
        server.enqueue(html(authNeededPage))
        server.enqueue(html(authNeededPage))
        server.enqueue(html(authNeededPage))
        server.enqueue(json("[]"))
        server.enqueue(json("[]"))
        server.enqueue(html(sessionProblem))
        server.enqueue(json("""{"checkLogin":"Y"}"""))

        val error = assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }

        assertTrue(error.detail!!.startsWith("회선 인증이 필요한 상태로 보여요"))
    }

    @Test
    fun `사이트가 쓰는 AJAX 머리글을 함께 보낸다`() = runBlocking {
        val api = KtmyrApi(OkHttpClient(), server.url("/"))

        server.enqueue(json("""{"checkLogin":"Y"}"""))
        api.isLoggedIn()
        val check = server.takeRequest()
        assertEquals("XMLHttpRequest", check.getHeader("X-Requested-With"))
        assertEquals(KtmyrHeaders.SITE_ORIGIN, check.getHeader("Origin"))

        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        api.selectCircuit("2")
        val change = server.takeRequest()
        assertEquals("XMLHttpRequest", change.getHeader("X-Requested-With"))
        assertEquals(KtmyrHeaders.SITE_ORIGIN, change.getHeader("Origin"))

        server.enqueue(html(used))
        api.usageHtml()
        val usage = server.takeRequest()
        assertEquals("XMLHttpRequest", usage.getHeader("X-Requested-With"))
        assertEquals(KtmyrHeaders.SITE_ORIGIN, usage.getHeader("Origin"))
    }

    @Test
    fun `데스크톱 머리글로 마이페이지 홈을 받는다`() = runBlocking {
        // 앱과 같은 머리글 인터셉터를 단 클라이언트로 확인한다.
        // v1.0.9는 인터셉터가 요청의 User-Agent를 무조건 WebView 값으로 덮어써서, 데스크톱 머리글로 부른
        // 마이페이지도 모바일 화면이 왔다 (그래서 회선 구분값을 못 받았다)
        val api = KtmyrApi(
            OkHttpClient.Builder().addInterceptor(KtmyrHeaders.interceptor { MOBILE_UA }).build(),
            server.url("/"),
        )

        server.enqueue(html(mainPage))
        api.mainPageDesktop()
        val desktop = server.takeRequest()
        assertEquals(KtmyrApi.MAIN_PAGE_PATH, desktop.requestUrl!!.encodedPath)
        assertEquals(KtmyrApi.DESKTOP_USER_AGENT, desktop.getHeader("User-Agent"))

        // 기본(모바일 화면) 요청에는 WebView 머리글과 사이트 머리글을 붙인다
        server.enqueue(html(mainPage))
        api.mainPage()
        val mobile = server.takeRequest()
        assertEquals(MOBILE_UA, mobile.getHeader("User-Agent"))
        assertEquals(KtmyrHeaders.SITE_ORIGIN + KtmyrHeaders.REFERER_PATH, mobile.getHeader("Referer"))
    }

    @Test
    fun `회선 변경 응답의 성공 문구를 실패 안내와 구분한다`() {
        // "변경"이라는 글자만 보고 성공으로 읽으면 "변경할 수 없습니다"도 성공이 되어,
        // 바뀌지 않은 대표번호 사용량을 고른 회선 것으로 보여 주게 된다
        assertTrue(KtmyrApi.isCircuitChanged("회선이 변경 되었습니다."))
        assertTrue(KtmyrApi.isCircuitChanged("회선이 변경되었습니다"))
        assertTrue(KtmyrApi.isCircuitChanged("선택한 회선으로 변경 완료"))
        assertFalse(KtmyrApi.isCircuitChanged("회선을 변경할 수 없습니다."))
        assertFalse(KtmyrApi.isCircuitChanged("회선 인증이 필요합니다."))
        assertFalse(KtmyrApi.isCircuitChanged("로그인 세션에 문제가 발생하였습니다."))
        assertFalse(KtmyrApi.isCircuitChanged(null))
    }

    @Test
    fun `로그인 확인은 checkLogin이 Y인지로 본다`() = runBlocking {
        server.enqueue(json("""{"checkLogin":"Y"}"""))
        assertTrue(repository.isLoggedIn())
        server.enqueue(json("""{"checkLogin":"N"}"""))
        assertFalse(repository.isLoggedIn())
        server.enqueue(MockResponse().setResponseCode(401))
        assertFalse(repository.isLoggedIn())
    }
}
