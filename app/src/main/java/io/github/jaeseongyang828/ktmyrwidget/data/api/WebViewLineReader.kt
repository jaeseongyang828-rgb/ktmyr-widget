package io.github.jaeseongyang828.ktmyrwidget.data.api

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import io.github.jaeseongyang828.ktmyrwidget.data.KtmyrParser
import io.github.jaeseongyang828.ktmyrwidget.data.LineItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 실제 화면(WebView DOM)에서 읽은 마이페이지 한 장: 회선 목록과 지금 회선의 통신사 이름 (v1.1.5).
 * - [lines] 회선 목록(seq·번호·요금제). DOM에 회선 구분값이 없거나 읽지 못하면 빈 목록
 * - [currentPartnerName] 지금 회선 카드(`.my-menu-plan-info`)의 사업자 로고 alt. 못 읽으면 null
 */
data class WebViewPageData(
    val lines: List<LineItem> = emptyList(),
    val currentPartnerName: String? = null,
)

/**
 * 로그인과 같은 쿠키 세션으로 마이페이지를 실제로 열어, 화면에 그려진 회선 목록(seq)과
 * 지금 회선의 통신사 이름을 읽는다 (v1.1.2, v1.1.5에서 통신사 이름 추가).
 *
 * 왜 필요한가: 2026년 리뉴얼 뒤 OkHttp로 받은 마이페이지 HTML에는 `.my-menu-line-option` 줄이 있어도
 * `changeCircuit('<seq>', 'Y')`(회선 구분값)가 없다. 실제 브라우저의 DOM에는 있으므로, 사이트의 페이지를
 * 브라우저처럼 그려 주는 WebView에서 DOM을 읽으면 회선을 바꿀 수 있다. 화면에는 붙이지 않는다(오프스크린).
 *
 * v1.1.5: 사업자 로고는 버튼(`my-menu-line-btn`)이 아니라 그 옆 `span.my-menu-plan-info` 안에 있고,
 * OkHttp 원시 HTML에는 JS가 그리기 전이라 빠져 있다. 그래서 같은 DOM에서 `.my-menu-plan-info`·
 * `.company-logo-wrap`·`.my-menu-plan-logo`도 함께 읽어 통신사 이름을 돌려준다.
 *
 * - WebView는 메인 스레드에서만 만들고 다룰 수 있어 [Dispatchers.Main]으로 감싼다.
 * - 페이지 완료(onPageFinished)는 기다리지 않는다. 사이트는 광고·추적 스크립트가 늦게 끝나 완료 통지가
 *   몇 초씩 늦고, 회선 목록은 그보다 먼저 DOM에 그려진다. 250ms 간격으로 회선 줄이 그려졌는지 본다.
 * - 전체 시간은 [TIMEOUT_MILLIS]로 제한한다. 넘으면 읽은 것이 없으므로 빈 결과를 돌려준다
 *   (사용량 조회 자체는 계속되고, 회선만 바꿀 수 없는 상태로 남는다).
 */
class WebViewLineReader(context: Context) {

    private val appContext = context.applicationContext

    /** 회선 목록과 지금 회선의 통신사 이름. 읽지 못한 값은 비어 있다 */
    suspend fun readPage(): WebViewPageData {
        return try {
            withContext(Dispatchers.Main) {
                withTimeoutOrNull(TIMEOUT_MILLIS) {
                    val webView = try {
                        createWebView()
                    } catch (e: Exception) {
                        // WebView를 쓸 수 없는 기기(업데이트 꺼짐 등)에서는 회선 목록 없이 계속한다
                        Log.w(TAG, "webview unavailable", e)
                        return@withTimeoutOrNull WebViewPageData()
                    }
                    try {
                        awaitPage(webView)
                    } finally {
                        destroy(webView)
                    }
                } ?: WebViewPageData()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "read page failed", e)
            WebViewPageData()
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // 사이트 헤더가 JS로 그려질 수 있어 JS를 켠다 (로그인 화면과 같은 설정)
    private fun createWebView(): WebView = WebView(appContext).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true // 사이트가 localStorage에 로그인·메뉴 표시를 저장한다
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        // 화면에 붙이지 않는 WebView다. 사이트가 alert/confirm을 띄우면 창을 그릴 수 없으므로 바로 닫아 준다
        webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.confirm()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.confirm()
                return true
            }

            override fun onJsPrompt(
                view: WebView,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult,
            ): Boolean {
                result.cancel()
                return true
            }
        }
        // 로그인 화면(LoginActivity)과 같은 쿠키 저장소를 쓴다. 메모리에만 있던 쿠키를 디스크에 확정한 뒤 연다
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        runCatching { CookieManager.getInstance().flush() }
    }

    /**
     * 마이페이지를 열고, DOM에 회선 목록(seq가 있는 줄)이 그려질 때까지 조금씩 기다린다.
     * 회선 줄을 찾은 뒤에도 통신사 이름이 그려지기를 [PARTNER_GRACE_MILLIS]만큼 더 기다린다
     * (둘은 같은 머리글 카드에서 그려지지만, 로고가 늦게 붙는 경우가 있어 조금 여유를 둔다).
     */
    private suspend fun awaitPage(webView: WebView): WebViewPageData {
        webView.loadUrl(MYPAGE_URL)
        var lines: List<LineItem> = emptyList()
        var partnerName: String? = null
        var linesFoundAt = 0L
        while (true) {
            delay(POLL_INTERVAL_MILLIS)
            if (lines.isEmpty()) {
                val html = evaluate(webView, READ_LINES_SCRIPT)
                if (html != null) {
                    lines = runCatching { KtmyrParser.parseLines(html) }.getOrDefault(emptyList())
                    if (lines.any { it.line.seq.isNotBlank() } && linesFoundAt == 0L) {
                        linesFoundAt = System.nanoTime()
                    }
                }
            }
            if (partnerName == null) {
                val html = evaluate(webView, READ_PARTNER_SCRIPT)
                if (html != null) {
                    partnerName = runCatching { KtmyrParser.parseCurrentPartnerName(html) }.getOrNull()
                }
            }
            val foundAt = linesFoundAt
            if (foundAt != 0L &&
                (partnerName != null || System.nanoTime() - foundAt >= PARTNER_GRACE_NANOS)
            ) {
                return WebViewPageData(lines, partnerName)
            }
        }
    }

    /** 페이지 안에서 식을 실행하고 그 결과(문자열)를 읽는다. 실행할 수 없거나 결과가 없으면 null */
    private suspend fun evaluate(webView: WebView, script: String): String? =
        suspendCancellableCoroutine { continuation ->
            try {
                webView.evaluateJavascript(script) { value ->
                    if (continuation.isActive) continuation.resume(unquote(value))
                }
            } catch (e: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }

    /** evaluateJavascript는 결과를 JSON 문자열로 준다("\"…\""). 풀어서 돌려준다 */
    private fun unquote(value: String?): String? {
        if (value.isNullOrBlank() || value == "null") return null
        val parsed = runCatching { JSONTokener(value).nextValue() }.getOrNull()
        return (parsed as? String)?.takeIf { it.isNotBlank() }
    }

    private fun destroy(webView: WebView) {
        runCatching { webView.stopLoading() }
        runCatching { webView.destroy() }
    }

    private companion object {
        const val TAG = "KtmyrWeb"

        /** 마이페이지 홈. OkHttp가 부르는 주소와 같다 */
        val MYPAGE_URL = "https://ktmyr.com" + KtmyrApi.MAIN_PAGE_PATH

        /**
         * 회선 줄을 기다리는 최대 시간. 실측(2026-12-05, 데스크톱 브라우저)에서 이 페이지의 회선 목록은
         * 4~14초 사이에 DOM에 나타났다. 조회 전체 제한이 25초라, 회선 목록을 못 읽어도 사용량은
         * 보여 줄 수 있도록 12초에서 끊는다.
         */
        const val TIMEOUT_MILLIS = 12_000L

        /** DOM을 다시 보는 간격 */
        const val POLL_INTERVAL_MILLIS = 250L

        /** 회선 줄을 찾은 뒤 통신사 이름을 더 기다리는 시간 */
        const val PARTNER_GRACE_MILLIS = 2_000L
        val PARTNER_GRACE_NANOS = PARTNER_GRACE_MILLIS * 1_000_000L

        /**
         * 회선 줄을 모아 HTML로 돌려준다. `.my-menu-line-option`(헤더)과 `changeCircuit`을 부르는 요소
         * (본문 회선 버튼)를 함께 모으고, 없으면 null. 한 페이지에 PC·모바일 두 벌이 있어도 파서가 합친다.
         */
        const val READ_LINES_SCRIPT = """
            (function () {
              try {
                var nodes = document.querySelectorAll('.my-menu-line-option, [onclick*="changeCircuit"]');
                if (!nodes.length) return null;
                var out = [];
                for (var i = 0; i < nodes.length && i < 40; i++) out.push(nodes[i].outerHTML);
                return out.join('\n');
              } catch (e) {
                return null;
              }
            })()
        """

        /**
         * 지금 회선의 통신사 로고가 그려진 요소를 모아 HTML로 돌려준다 (v1.1.5).
         * 실측 구조는 `span.my-menu-plan-info > div.company-logo-wrap > img.my-menu-plan-logo[alt]`이고,
         * 화면에 따라 `button.my-menu-line-btn` 안이나 회선 목록 줄의 `.titleLabel`·`.imgWrap`에 있다.
         * 파서가 이 조각들에서 사업자 이름(alt)을 고른다.
         */
        const val READ_PARTNER_SCRIPT = """
            (function () {
              try {
                var sels = ['.my-menu-plan-info', '.company-logo-wrap', '.my-menu-plan-logo',
                            '.my-menu-line-btn', '.titleLabel', '.imgWrap'];
                var out = [];
                for (var s = 0; s < sels.length; s++) {
                  var nodes = document.querySelectorAll(sels[s]);
                  for (var i = 0; i < nodes.length && i < 10; i++) out.push(nodes[i].outerHTML);
                }
                return out.length ? out.join('\n') : null;
              } catch (e) {
                return null;
              }
            })()
        """
    }
}
