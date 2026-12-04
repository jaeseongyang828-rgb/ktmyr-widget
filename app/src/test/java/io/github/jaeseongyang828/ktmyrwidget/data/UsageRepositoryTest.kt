package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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

    private fun html(body: String) =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html;charset=UTF-8").setBody(body)

    private fun json(body: String) =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json;charset=UTF-8").setBody(body)

    private fun line(seq: String, number: String, plan: String, selected: Boolean = false, auth: String = "Y") = """
        <li role="option" class="my-menu-line-option${if (selected) " is-selected" else ""}" data-number="$number" onclick="changeCircuit('$seq', '$auth')">
          <span class="my-menu-line-option-info">
            <span class="my-menu-line-option-plan">$plan</span>
            <span class="my-menu-line-option-number">$number</span>
          </span>
        </li>
    """.trimIndent()

    /** 지금 세션은 seq 4(010-23**-*933)를 보고 있는 5회선 계정 */
    private val mainPage = """
        <html><body><header><ul class="my-menu-line-list">
        ${line("4", "010-23**-*933", "L.POINT 스마트", selected = true)}
        ${line("0", "010-57**-*717", "L.POINT 스마트")}
        ${line("1", "010-77**-*800", "[K] 5G 25GB_M")}
        ${line("2", "010-59**-*662", "쉐이크 5G 200GB+_밀리의서재")}
        ${line("3", "010-83**-*300", "5G든든한200분10G")}
        </ul></header></body></html>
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
    fun `다른 회선을 고르면 회선을 바꾸고 그 회선 사용량을 조회한다`() = runBlocking {
        server.enqueue(html(mainPage))
        server.enqueue(json("""{"resultMsg":"회선이 변경 되었습니다."}"""))
        server.enqueue(html(used))

        val fetch = repository.fetchUsage("2")

        server.takeRequest()
        val change = server.takeRequest()
        assertEquals(KtmyrApi.CIRCUIT_CHANGE_PATH, change.requestUrl!!.encodedPath)
        assertEquals("selectCtn=2", change.body.readUtf8())
        assertEquals(KtmyrApi.USAGE_PATH, server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("2", fetch.seq)
        assertEquals("쉐이크 5G 200GB+_밀리의서재", fetch.snapshot.planName)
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

    @Test
    fun `로그인 화면이 내려오면 다시 로그인`() {
        server.enqueue(html("""<html><body><input type="text" id="mbrId" name="mbrId" /></body></html>"""))
        assertThrows(KtmyrException.NeedLogin::class.java) { runBlocking { repository.fetchUsage() } }
    }

    @Test
    fun `회선 목록을 읽지 못하면 서버 오류`() {
        server.enqueue(html("""<html><body>점검 중입니다</body></html>"""))
        assertThrows(KtmyrException.Server::class.java) { runBlocking { repository.fetchUsage() } }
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
