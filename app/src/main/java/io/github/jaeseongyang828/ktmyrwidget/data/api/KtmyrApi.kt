package io.github.jaeseongyang828.ktmyrwidget.data.api

import io.github.jaeseongyang828.ktmyrwidget.data.KtmyrParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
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
        val body = send(post(baseUrl.resolve(LOGIN_CHECK_PATH)!!, "", ajax = true))
        return KtmyrJson.decodeFromString<LoginCheckResponse>(body).checkLogin == "Y"
    }

    /**
     * 로그인 세션을 가볍게 확인하고 한 번 더 붙여 둔다 (v1.4.0).
     *
     * 마이페이지가 화면을 열 때 부르는 로그인 확인 JSON(mypageMainCheck.json)을 한 번 호출한다.
     * 화면 HTML을 받지 않아 가볍고, 서버 입장에서는 마이페이지를 연 것과 같은 활동이 남는다
     * (안전망 알람이 20~25분마다 이 요청 하나로 세션을 이어 간다).
     * 세션이 끝났으면(확인 결과가 Y가 아님) KtmyrException.NeedLogin을 던진다.
     */
    suspend fun refreshSession() {
        val body = send(post(baseUrl.resolve(LOGIN_CHECK_PATH)!!, "", ajax = true))
        val result = runCatching { KtmyrJson.decodeFromString<LoginCheckResponse>(body) }.getOrNull()
            ?: throw KtmyrException.Server(200, null, "로그인 확인 응답을 읽지 못했어요: ${KtmyrParser.preview(body)}")
        if (result.checkLogin != "Y") throw KtmyrException.NeedLogin()
    }

    /**
     * 마이페이지 홈 HTML. 회선 목록(`my-menu-line-option`)이 서버에서 그려져 내려온다.
     * 세션이 끝났으면 로그인 화면으로 넘어가므로 KtmyrException.NeedLogin을 던진다.
     */
    suspend fun mainPage(): String = mainPageRequest(userAgent = null)

    /**
     * 같은 마이페이지 홈을 데스크톱 브라우저로 받은 HTML.
     *
     * v1.0.9: 휴대폰(모바일) 화면 응답에는 헤더의 회선 목록이 없거나 있어도 회선 구분값(seq)이 비어 있는
     * 경우가 있다. 데스크톱 헤더로 같은 주소를 부르면 회선마다 `data-number`·`changeCircuit('4', 'Y')`·
     * `is-selected`·`is-primary`가 모두 그려져 내려와서, 회선을 고를 수 있고 실제로 바꿀 수도 있다.
     */
    suspend fun mainPageDesktop(): String = mainPageRequest(userAgent = DESKTOP_USER_AGENT)

    /** 마이페이지 홈 요청. userAgent가 null이면 클라이언트 기본값(모바일 화면)을 쓴다. */
    private suspend fun mainPageRequest(userAgent: String?): String {
        val builder = Request.Builder().url(baseUrl.resolve(MAIN_PAGE_PATH)!!).get()
        if (userAgent != null) builder.header(HEADER_USER_AGENT, userAgent)
        val html = send(builder.build())
        // 화면 글자만 보고 세션이 끝났다고 정하지 않는다. 로그인 확인 JSON이 Y를 주면 세션은 살아 있으므로,
        // v1.0.5처럼 정상 페이지를 로그인 화면으로 잘못 읽어 다시 로그인으로 되돌리는 일을 막는다
        if (KtmyrParser.looksLikeLoginPage(html) && !isLoggedIn()) throw KtmyrException.NeedLogin()
        // 200인데 알맹이가 없는 응답(점검 안내·오류 조각)은 회선 목록을 읽을 수 없다.
        // 무엇이 왔는지 화면에 남겨서 다음에 같은 일이 생기면 바로 알 수 있게 한다
        if (html.length < MIN_PAGE_LENGTH) {
            throw KtmyrException.Server(200, null, "마이페이지 화면이 비어 있어요 (${html.length}자): ${KtmyrParser.preview(html)}")
        }
        return html
    }

    /**
     * 사이트의 "내 회선 정보" 화면 HTML. 마이페이지 홈에서 회선 목록을 찾지 못했을 때
     * 회선 목록을 찾는 대체 경로다 (같은 회선 정보를 button.phoneLine 목록으로도 보여 준다).
     */
    suspend fun lineListPage(): String {
        val html = send(
            Request.Builder().url(baseUrl.resolve(LINE_LIST_PAGE_PATH)!!).get().build()
        )
        if (KtmyrParser.looksLikeLoginPage(html) && !isLoggedIn()) throw KtmyrException.NeedLogin()
        return html
    }

    /**
     * 회선 관리 화면 HTML (v1.4.4).
     *
     * 마이페이지 홈(mypageMain.do)의 대표번호 표시(is-primary)는 로그인 세션이 바뀔 때까지 옛 번호로
     * 남아 있지만, 이 화면에는 로그아웃하지 않아도 바뀐 대표번호가 바로 내려온다 (실측 확인).
     * 지금 대표번호를 읽는 데만 쓰고, 이 요청으로 세션이 보는 회선이 바뀌지는 않는다.
     */
    suspend fun circuitAthnList(): String {
        val html = send(Request.Builder().url(baseUrl.resolve(CIRCUIT_AUTH_LIST_PATH)!!).get().build())
        // 다른 화면과 같은 규칙: 로그인 화면처럼 보여도 로그인 확인 JSON이 Y면 세션은 살아 있다
        if (KtmyrParser.looksLikeLoginPage(html) && !isLoggedIn()) throw KtmyrException.NeedLogin()
        return html
    }

    /**
     * 조회할 회선을 세션에서 바꾼다. 계정의 대표번호 설정은 바뀌지 않고, 이 로그인 세션이 보는 회선만 바뀐다.
     * 사이트의 회선 선택 드롭다운과 같은 요청이다.
     */
    suspend fun selectCircuit(seq: String) {
        val body = send(post(baseUrl.resolve(CIRCUIT_CHANGE_PATH)!!, "selectCtn=$seq", ajax = true))
        val result = runCatching { KtmyrJson.decodeFromString<CircuitChangeResponse>(body) }.getOrNull()
            ?: throw KtmyrException.Server(200, null, "회선 변경 응답을 읽지 못했어요: ${KtmyrParser.preview(body)}")
        // "회선을 변경할 수 없습니다."처럼 "변경"이 들어간 실패 안내를 성공으로 읽으면,
        // 바뀌지 않은 회선(대표번호)의 사용량을 바꾼 회선 것으로 보여 주게 된다 (v1.1.0)
        if (isCircuitChanged(result.resultMsg)) return
        // 로그인 세션이 끝났다고 사이트가 알리는 응답(HTTP 200)은, 실제로 로그인이 끝났는지 한 번 더 보고 정한다.
        // 로그인 확인이 Y인데 이 주소만 거절한다면 세션 만료가 아니라 다른 문제이므로 이유를 화면에 남긴다
        if (result.returnCode == "02" || result.resultMsg?.contains("로그인") == true) {
            if (!isLoggedIn()) throw KtmyrException.NeedLogin()
            throw KtmyrException.Server(200, result.returnCode, result.resultMsg ?: "회선을 바꾸지 못했어요")
        }
        throw KtmyrException.Server(
            200,
            result.resultCode ?: result.returnCode,
            result.resultMsg ?: "회선을 바꾸지 못했어요",
        )
    }

    /** 지금 세션이 보고 있는 회선의 사용량 HTML 조각 (getUsed.thym). */
    suspend fun usageHtml(): String {
        val html = send(post(baseUrl.resolve(USAGE_PATH)!!, "", ajax = true))
        // 홈 화면과 같은 이유로, 로그인 확인 JSON까지 보고 세션 만료를 정한다
        if (KtmyrParser.looksLikeLoginPage(html) && !isLoggedIn()) throw KtmyrException.NeedLogin()
        return html
    }

    /**
     * 회선별 요금제 이름. 회선 목록 HTML에 요금제가 비어 있을 때 채우는 용도다.
     *
     * v1.1.1: 이 주소가 GET에는 빈 목록(`[]`)이나 오류로 답하고 사이트 화면이 부르는 POST에는 목록을 주는 경우가 있어,
     * GET이 비면 같은 POST(AJAX)로 한 번 더 묻는다. 또 목록이 배열 그대로가 아니라
     * `{"list":[...]}`·`{"data":[...]}`·`{"result":[...]}` 같은 껍데기에 싸여 오는 응답도 읽는다.
     */
    suspend fun circuitProducts(): List<CircuitProductResponse> {
        val url = baseUrl.resolve(CIRCUIT_PRODUCT_PATH)!!
        val fromGet = try {
            parseCircuitProducts(send(Request.Builder().url(url).get().build()))
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (fromGet.isNotEmpty()) return fromGet
        return try {
            parseCircuitProducts(send(post(url, "", ajax = true)))
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 회선별 요금제 응답 → 목록. 배열이거나 껍데기에 싸인 배열을 읽고, 읽지 못하면 빈 목록 */
    private fun parseCircuitProducts(body: String): List<CircuitProductResponse> {
        val element = runCatching { KtmyrJson.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array = productArray(element) ?: return emptyList()
        return runCatching {
            KtmyrJson.decodeFromJsonElement<List<CircuitProductResponse>>(array)
        }.getOrDefault(emptyList())
    }

    /**
     * 응답에서 회선 목록 배열을 찾는다. 배열 그대로, `list`·`data`·`result` 이름의 껍데기,
     * 그 껍데기가 한 겹 더 싸인 모양(`{"data":{"list":[...]}}`)까지 본다. 없으면 null.
     */
    private fun productArray(element: JsonElement, depth: Int = 0): JsonArray? = when (element) {
        is JsonArray -> element
        is JsonObject -> if (depth >= 3) {
            null
        } else {
            PRODUCT_LIST_KEYS.firstNotNullOfOrNull { key -> element[key]?.let { productArray(it, depth + 1) } }
                ?: element.values.firstNotNullOfOrNull { value -> productArray(value, depth + 1) }
        }
        else -> null
    }

    /**
     * 사이트 안에서 부르는 AJAX 요청처럼 보이게 하는 머리글.
     * 사이트의 jQuery 호출은 같은 주소 요청에 이 머리글을 붙이고, Thymeleaf 조각(.thym)을
     * 돌려주는 쪽이 AJAX 요청인지 보는 경우가 있어 함께 보낸다.
     *
     * v1.1.0: POST에도 Origin을 붙인다. 회선 변경(curcuitChange.json)·사용량(getUsed.thym)은
     * 사이트 페이지에서 부르는 요청이라, 브라우저가 붙이는 Origin이 없으면 서버가 다른 세션
     * 문맥(대표번호)으로 처리할 수 있다.
     */
    private fun post(url: HttpUrl, form: String, ajax: Boolean = false): Request =
        Request.Builder()
            .url(url)
            .post(form.toRequestBody(FORM_MEDIA_TYPE))
            .header(HEADER_ORIGIN, KtmyrHeaders.SITE_ORIGIN)
            .apply { if (ajax) header(HEADER_REQUESTED_WITH, "XMLHttpRequest") }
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
        const val LINE_LIST_PAGE_PATH = "/fe/mypage/cont/mypageContView.do"
        const val CIRCUIT_CHANGE_PATH = "/fe/mypage/circuit/curcuitChange.json"

        /** 회선 관리 화면. 계정의 지금 대표번호가 실시간으로 그려져 내려온다 (v1.4.4) */
        const val CIRCUIT_AUTH_LIST_PATH = "/fe/mypage/mypage/circuitAthnList.do"
        const val CIRCUIT_PRODUCT_PATH = "/fe/mypage/mypage/getCircuitProductInfo.json"
        const val USAGE_PATH = "/fe/mypage/mypage/main/getUsed.thym"
        const val HEADER_REQUESTED_WITH = "X-Requested-With"
        const val HEADER_ORIGIN = "Origin"
        const val HEADER_USER_AGENT = KtmyrHeaders.HEADER_USER_AGENT

        /** 데스크톱 크롬으로 보이는 머리글. 이 값으로 마이페이지 홈을 받으면 회선 목록이 전부 그려져 온다 */
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** 이보다 짧은 마이페이지 응답은 화면이 아니라 오류·점검 안내 조각으로 본다 */
        const val MIN_PAGE_LENGTH = 500

        /** 회선 변경 성공 안내("회선이 변경 되었습니다.") */
        private val CHANGED_MESSAGE = Regex("""변경\s*(?:이\s*)?(?:되었|됐|하였|완료|됨)""")

        /** 실패를 뜻하는 말. "변경"이 들어 있어도 이 말이 있으면 성공으로 읽지 않는다 */
        private val CHANGE_FAILURE_WORDS = listOf("없", "실패", "인증", "오류", "문제", "불가")

        /** 회선 변경 응답이 성공인지. 문구가 조금 달라도 "변경"과 실패 표시로 판단한다 */
        fun isCircuitChanged(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            if (CHANGE_FAILURE_WORDS.any { message.contains(it) }) return false
            return CHANGED_MESSAGE.containsMatchIn(message) || message.contains("변경")
        }

        /** 회선별 요금제 응답이 목록을 넣어 주는 껍데기 이름 (v1.1.1) */
        private val PRODUCT_LIST_KEYS = listOf("list", "data", "result")

        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    }
}
