package io.github.jaeseongyang828.ktmyrwidget.data.api

import okhttp3.Interceptor

/**
 * 마이알뜰폰에 보내는 브라우저 머리글.
 *
 * 마이페이지 조각은 사이트 안에서 부르는 요청이라, 브라우저가 붙이는 머리글을 같이 보낸다.
 * User-Agent는 WebView와 같은 값(모바일 화면)을 쓰되, 요청이 이미 정한 값이 있으면 그대로 둔다.
 *
 * v1.1.0: v1.0.9까지는 이 인터셉터가 무조건 WebView UA로 덮어써서, 데스크톱 머리글로 부른
 * 마이페이지 홈(`mainPageDesktop`)도 실제로는 모바일 화면이 왔다. 그래서 회선 구분값(seq)이
 * 비어 있는 목록만 받았고, 회선을 바꿀 수 없었다.
 */
object KtmyrHeaders {

    const val SITE_ORIGIN = "https://ktmyr.com"
    const val REFERER_PATH = "/fe/mypage/mypage/main/mypageMain.do"
    const val HEADER_USER_AGENT = "User-Agent"

    /** @param userAgent 요청에 User-Agent가 없을 때 붙일 기본값 (WebView의 UA) */
    fun interceptor(userAgent: () -> String): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val builder = request.newBuilder()
            .header("Accept", "text/html,application/json,text/plain,*/*")
            .header("Referer", SITE_ORIGIN + REFERER_PATH)
        // 요청이 직접 고른 User-Agent(데스크톱 화면용)는 덮어쓰지 않는다
        if (request.header(HEADER_USER_AGENT) == null) builder.header(HEADER_USER_AGENT, userAgent())
        chain.proceed(builder.build())
    }
}
