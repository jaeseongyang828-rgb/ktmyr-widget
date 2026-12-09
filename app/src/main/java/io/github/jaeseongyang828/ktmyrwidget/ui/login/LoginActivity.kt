package io.github.jaeseongyang828.ktmyrwidget.ui.login

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import io.github.jaeseongyang828.ktmyrwidget.KtmyrApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URISyntaxException

private const val LOGIN_URL = "https://ktmyr.com/fe/mypage/com/comLoginForm.do"
private const val SITE_HOST = "ktmyr.com"

/** 로그인 화면의 주소. 이 아래에 있는 동안은 아직 로그인 전이다 (comLoginProc.do 같은 중간 주소 포함) */
private const val LOGIN_PATH = "/fe/mypage/com/comLogin"

private const val TAG = "KtmyrLogin"

private const val COLOR_TEXT = 0xFF111111.toInt()
private const val COLOR_SUB = 0xFF555555.toInt()
private const val COLOR_WHITE = 0xFFFFFFFF.toInt()

/**
 * 로그인 화면 (v1.0.5).
 *
 * 이전 버전(v1.0.0~v1.0.4)은 Jetpack Compose의 `AndroidView` 안에 WebView를 넣어 그렸는데,
 * 갤럭시(One UI 7 / Android 15)에서 WebView가 터치·키보드·스크롤을 받지 못했다.
 * 이 화면은 Compose를 전혀 쓰지 않는 순수 안드로이드 화면이다:
 * `setContentView(LinearLayout)` 안에 표준 `android.webkit.WebView`를 그대로 넣는다.
 * (AndroidView·Compose 오버레이·enableEdgeToEdge() 없음 — 터치가 가로막힐 곳이 없다.)
 *
 * - 사이트가 window.open으로 여는 창(네이버 로그인, PASS 2차 인증)은 진짜 Dialog + WebView로 띄운다.
 *   WebViewTransport로 넘겨 주므로 window.opener가 그대로 살아 있다.
 * - 페이지 주소가 로그인 화면을 벗어나면 쿠키를 확정(flush)하고 로그인 여부를 확인해,
 *   로그인이 끝났으면 RESULT_OK로 닫힌다.
 */
@SuppressLint("SetJavaScriptEnabled") // 사이트가 jQuery로 화면 조각을 불러와서 JS 없이는 로그인이 안 된다
class LoginActivity : ComponentActivity() {

    private lateinit var webView: WebView

    /** window.open으로 뜬 창들. 사이트가 닫으라고 하면(onCloseWindow) 그 창만 닫는다. */
    private val popups = LinkedHashMap<WebView, Dialog>()

    /** 로그인 여부를 확인하는 중인지 (페이지 이동이 잦아 확인이 겹치지 않게) */
    private var checking = false

    /** 이미 로그인 완료로 닫았는지 */
    private var done = false

    private val openedAt = SystemClock.elapsedRealtime()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 키보드가 올라오면 WebView 칸이 줄어들어 입력 칸이 가려지지 않게 (매니페스트의 adjustResize와 함께)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContentView(buildRoot())
        Log.d(TAG, "login activity shown +${SystemClock.elapsedRealtime() - openedAt}ms")
        webView.loadUrl(LOGIN_URL)
    }

    override fun onPause() {
        super.onPause()
        // 로그인 도중 앱이 백그라운드로 가도 세션 쿠키가 디스크에 남게
        runCatching { CookieManager.getInstance().flush() }
    }

    override fun onDestroy() {
        popups.keys.toList().forEach { view -> runCatching { popups.remove(view)?.dismiss() } }
        popups.clear()
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            runCatching { webView.stopLoading() }
            runCatching { webView.destroy() }
        }
        super.onDestroy()
    }

    /** 화면 전체: 위쪽 48dp 막대(뒤로·제목) + 아래 남는 높이 전체를 차지하는 WebView */
    private fun buildRoot(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_WHITE)
            // 상태 표시줄·내비게이션 바·키보드에 가리지 않게 (아래 insets 처리와 함께)
            fitsSystemWindows = true
        }
        // Android 15부터 화면이 시스템 바 뒤까지 그려지므로, 시스템 바와 키보드 높이만큼 여백을 직접 준다.
        // (fitsSystemWindows만으로는 키보드가 WebView를 덮을 수 있다.)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.ime() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val topBar = FrameLayout(this).apply {
            setBackgroundColor(COLOR_WHITE)
        }
        val back = TextView(this).apply {
            text = "← 뒤로"
            textSize = 15f
            setTextColor(COLOR_SUB)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
        val title = TextView(this).apply {
            text = "마이알뜰폰 로그인"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER
        }
        topBar.addView(back, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        topBar.addView(title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        webView = createWebView()
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    /** 로그인 화면과 사이트가 여는 새 창이 함께 쓰는 WebView 설정. 쿠키 저장소는 앱 전체가 하나다. */
    private fun createWebView(): WebView = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true // 사이트가 localStorage에 로그인 표시를 저장한다
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        // 네이버·카카오 로그인은 window.open(...)으로 새 창을 연다.
        // 이걸 막으면 window.open이 null을 돌려줘 로그인 버튼이 아무 반응도 하지 않는다
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webChromeClient = chromeClient
        webViewClient = pageClient

        // 입력 칸을 눌렀을 때 바로 키보드와 포커스가 오게 (WebView가 직접 터치를 받는다)
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
    }

    /** 창(window.open) 열기와 사이트의 alert/confirm/prompt 처리 */
    private val chromeClient = object : WebChromeClient() {
        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message,
        ): Boolean {
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            // 새 창 자리에 끼울 WebView. WebViewTransport로 넘겨 주면 window.opener가 그대로 살아 있어
            // 네이버 로그인과 PASS 2차 인증이 끝난 뒤 원래 화면으로 결과를 돌려줄 수 있다.
            val popup = createWebView()
            val container = FrameLayout(this@LoginActivity).apply {
                setBackgroundColor(COLOR_WHITE)
                fitsSystemWindows = true
            }
            ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.ime() or
                        WindowInsetsCompat.Type.displayCutout()
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            container.addView(popup, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

            val dialog = Dialog(this@LoginActivity, android.R.style.Theme_DeviceDefault_Light_NoActionBar).apply {
                setContentView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                setOnDismissListener {
                    popups.remove(popup)
                    runCatching { popup.stopLoading() }
                    runCatching { popup.destroy() }
                }
            }
            popups[popup] = dialog
            dialog.show()
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            Log.d(TAG, "popup window +${SystemClock.elapsedRealtime() - openedAt}ms")

            transport.webView = popup
            resultMsg.sendToTarget()
            return true
        }

        /** 사이트가 window.close()로 새 창을 닫으라고 하면 그 창만 닫는다 */
        override fun onCloseWindow(window: WebView) {
            popups.remove(window)?.dismiss() ?: run {
                runCatching { window.destroy() }
            }
        }

        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            AlertDialog.Builder(this@LoginActivity)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            AlertDialog.Builder(this@LoginActivity)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsPrompt(
            view: WebView,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult,
        ): Boolean {
            val input = EditText(this@LoginActivity).apply {
                setText(defaultValue.orEmpty())
                setSelection(text.length)
            }
            AlertDialog.Builder(this@LoginActivity)
                .setMessage(message)
                .setView(input)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm(input.text.toString()) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }
    }

    private val pageClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            view.openNonWebLink(request.url)

        @Suppress("DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean =
            url?.let { view.openNonWebLink(Uri.parse(it)) } ?: true

        override fun onPageFinished(view: WebView, url: String?) {
            Log.d(TAG, "page finished +${SystemClock.elapsedRealtime() - openedAt}ms: ${url?.substringBefore('?')}")
            checkLogin(url)
        }

        // SPA라 페이지를 새로 불러오지 않고 주소만 바꾸는 경우(history.pushState)도 여기로 온다
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            checkLogin(url)
        }
    }

    /**
     * 로그인 화면을 벗어난 페이지(ktmyr.com의 마이페이지)에 왔으면 로그인 여부를 확인한다.
     * 로그인이 끝났으면 사이트가 준 쿠키를 디스크에 확정(flush)한 뒤 RESULT_OK로 닫는다.
     */
    private fun checkLogin(url: String?) {
        if (done || checking || isFinishing || !isPastLoginPage(url)) return
        checking = true
        val repository = (application as KtmyrApp).container.usageRepository
        lifecycleScope.launch {
            val loggedIn = withContext(Dispatchers.IO) {
                // 곧바로 하는 조회(OkHttp)가 아직 메모리에만 있는 쿠키를 놓치지 않게
                runCatching { CookieManager.getInstance().flush() }
                runCatching { repository.isLoggedIn() }.getOrDefault(false)
            }
            checking = false
            Log.d(TAG, "login check: $loggedIn")
            if (loggedIn && !done && !isFinishing) {
                done = true
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * http(s)가 아닌 링크(intent://, tauthlink://, ktauthexternalcall://, lgutauth://, pass://,
     * supertoss://, kakaotalk://, market:// …)는 WebView가 열 수 없으니 기기 앱으로 넘긴다.
     * 해당 앱이 없으면 페이지가 지정한 browser_fallback_url로, 그것도 없으면 Play 스토어로 보낸다.
     */
    private fun WebView.openNonWebLink(uri: Uri): Boolean {
        if (uri.scheme == "http" || uri.scheme == "https") return false
        val intent = try {
            if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
            else Intent(Intent.ACTION_VIEW, uri)
        } catch (e: URISyntaxException) {
            return true
        }
        // 웹 페이지가 임의의 앱 화면을 열지 못하도록 브라우저용 링크로만 연다
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val fallback = intent.getStringExtra("browser_fallback_url")
            val packageName = intent.`package`
            when {
                !fallback.isNullOrBlank() -> loadUrl(fallback)
                !packageName.isNullOrBlank() -> runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))
                }
            }
        }
        return true
    }
}

/** 마이알뜰폰 사이트 안이면서 로그인 화면(/fe/mypage/com/comLogin…)이 아닌 곳 */
internal fun isPastLoginPage(url: String?): Boolean {
    val uri = url?.let(Uri::parse) ?: return false
    return uri.host == SITE_HOST && !(uri.path ?: "").startsWith(LOGIN_PATH)
}
