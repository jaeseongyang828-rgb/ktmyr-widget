package io.github.jaeseongyang828.ktmyrwidget.data.api

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 마이알뜰폰에 보내는 머리글. 사이트 안에서 부르는 요청처럼 보이게 하면서,
 * 요청이 직접 고른 User-Agent(데스크톱 화면용)는 덮어쓰지 않아야 한다 (v1.1.0).
 */
class KtmyrHeadersTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun client(defaultUserAgent: String) = OkHttpClient.Builder()
        .addInterceptor(KtmyrHeaders.interceptor { defaultUserAgent })
        .build()

    private fun get(client: OkHttpClient, userAgent: String? = null) = run {
        val builder = Request.Builder().url(server.url("/fe/mypage/mypage/main/mypageMain.do"))
        if (userAgent != null) builder.header(KtmyrHeaders.HEADER_USER_AGENT, userAgent)
        client.newCall(builder.build()).execute().use { it.body.string() }
        server.takeRequest()
    }

    @Test
    fun `요청이 고른 데스크톱 머리글을 덮어쓰지 않는다`() {
        server.enqueue(MockResponse().setBody("<html></html>"))

        val sent = get(client("WebView-Mobile-UA"), userAgent = "Desktop-Chrome-UA")

        assertEquals("Desktop-Chrome-UA", sent.getHeader("User-Agent"))
    }

    @Test
    fun `머리글이 없으면 기본 머리글과 사이트 머리글을 붙인다`() {
        server.enqueue(MockResponse().setBody("<html></html>"))

        val sent = get(client("WebView-Mobile-UA"))

        assertEquals("WebView-Mobile-UA", sent.getHeader("User-Agent"))
        assertEquals(KtmyrHeaders.SITE_ORIGIN + KtmyrHeaders.REFERER_PATH, sent.getHeader("Referer"))
        assertEquals("text/html,application/json,text/plain,*/*", sent.getHeader("Accept"))
        // Origin은 POST(회선 변경·사용량) 요청에만 붙인다. GET에는 붙이지 않는다
        assertNull(sent.getHeader("Origin"))
    }
}
