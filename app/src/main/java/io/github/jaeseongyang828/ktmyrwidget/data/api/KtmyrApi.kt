package io.github.jaeseongyang828.ktmyrwidget.data.api

import io.github.jaeseongyang828.ktmyrwidget.data.KtmyrParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync

val KtmyrJson = Json {
    ignoreUnknownKeys = true
    // null이 와도 기본값이 있는 필드면 기본값으로 채운다
    coerceInputValues = true
}

/**
 * 마이알뜰폰(ktmyr.com) 마이페이지 클라이언트.
 *
 * 사이트가 공개한 JSON 두 개(로그인 확인, 회선 변경)와, 화면 조각 HTML 두 개(회선 목록, 사용량)를 쓴다.
 * 엔드포인트와 형식은 docs/ktmyr-api.md 참고.
 * 인증은 WebView에서 로그인해서 CookieManager에 들어 있는 세션 쿠키다 (WebViewCookieJar가 실어 보낸다).
 */
class KtmyrApi(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL,
) {

    /** 로그인 상태를 가볍게 확인한다. 세션 쿠키가 살아 있으면 true. */
    suspend fun isLoggedIn(): Boolean {
        val body = send(post(baseUrl.resolve(LOGIN_CHECK_PATH)!!, ""))
        return KtmyrJson.decodeFromString<LoginCheckResponse>(body).checkLogin == "Y"
    }

    /**
     * 마이페이지 홈 HTML. 회선 목록(`my-menu-line-option`)이 서버에서 그려져 내려온다.
     * 세션이 끝났으면 로그인 화면으로 넘어가므로 KtmyrException.NeedLogin을 던진다.
     */
    suspend fun mainPage(): String {
        val html = send(
            Request.Builder().url(baseUrl.resolve(MAIN_PAGE_PATH)!!).get().build()
        )
        if (KtmyrParser.looksLikeLoginPage(html)) throw KtmyrException.NeedLogin()
        return html
    }

    /**
     * 조회할 회선을 세션에서 바꾼다. 계정의 대표번호 설정은 바뀌지 않고, 이 로그인 세션이 보는 회선만 바뀐다.
     * 사이트의 회선 선택 드롭다운과 같은 요청이다.
     */
    suspend fun selectCircuit(seq: String) {
        val body = send(post(baseUrl.resolve(CIRCUIT_CHANGE_PATH)!!, "selectCtn=$seq"))
        val result = KtmyrJson.decodeFromString<CircuitChangeResponse>(body)
        if (result.resultMsg?.contains("변경") != true) {
            throw KtmyrException.Server(200, result.resultCode, result.resultMsg ?: "회선을 바꾸지 못했어요")
        }
    }

    /** 지금 세션이 보고 있는 회선의 사용량 HTML 조각 (getUsed.thym). */
    suspend fun usageHtml(): String {
        val html = send(post(baseUrl.resolve(USAGE_PATH)!!, ""))
        if (KtmyrParser.looksLikeLoginPage(html)) throw KtmyrException.NeedLogin()
        return html
    }

    /** 회선별 요금제 이름. 회선 목록 HTML에 요금제가 비어 있을 때 채우는 용도다. */
    suspend fun circuitProducts(): List<CircuitProductResponse> {
        val body = send(Request.Builder().url(baseUrl.resolve(CIRCUIT_PRODUCT_PATH)!!).get().build())
        return runCatching { KtmyrJson.decodeFromString<List<CircuitProductResponse>>(body) }.getOrDefault(emptyList())
    }

    private fun post(url: HttpUrl, form: String): Request = Request.Builder()
        .url(url)
        .post(form.toRequestBody(FORM_MEDIA_TYPE))
        .build()

    /**
     * 요청을 보내고 오류를 KtmyrException으로 바꾼 뒤, 정상이면 응답 본문을 돌려준다.
     * 세션이 끝나면 사이트가 로그인 화면으로 보내므로, 최종 주소가 로그인 화면이면 NeedLogin이다.
     */
    private suspend fun send(request: Request): String {
        // executeAsync는 코루틴이 취소되면 HTTP 요청도 취소한다 (블로킹 execute()는 취소되지 않음)
        val response = client.newCall(request).executeAsync()
        // 본문 읽기는 여전히 블로킹이라 IO 스레드에서 한다
        val body = withContext(Dispatchers.IO) { response.use { it.body.string() } }
        val finalPath = response.request.url.encodedPath
        when {
            response.code == 401 || response.code == 403 || finalPath.contains(LOGIN_FORM) ->
                throw KtmyrException.NeedLogin()
            !response.isSuccessful -> throw KtmyrException.Server(response.code, null, null)
        }
        return body
    }

    companion object {
        val DEFAULT_BASE_URL = "https://ktmyr.com/".toHttpUrl()
        const val LOGIN_FORM = "comLoginForm"
        const val LOGIN_CHECK_PATH = "/fe/mypage/mypage/main/mypageMainCheck.json"
        const val MAIN_PAGE_PATH = "/fe/mypage/mypage/main/mypageMain.do"
        const val CIRCUIT_CHANGE_PATH = "/fe/mypage/circuit/curcuitChange.json"
        const val CIRCUIT_PRODUCT_PATH = "/fe/mypage/mypage/getCircuitProductInfo.json"
        const val USAGE_PATH = "/fe/mypage/mypage/main/getUsed.thym"

        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    }
}
