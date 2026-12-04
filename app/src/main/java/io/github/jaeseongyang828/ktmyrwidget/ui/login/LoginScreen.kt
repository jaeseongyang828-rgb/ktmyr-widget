package io.github.jaeseongyang828.ktmyrwidget.ui.login

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.jaeseongyang828.ktmyrwidget.R
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.LoginStepHeader
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.StepPosition
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import kotlinx.coroutines.launch
import java.net.URISyntaxException

private const val LOGIN_URL = "https://ktmyr.com/fe/mypage/com/comLoginForm.do"
private const val SITE_HOST = "ktmyr.com"

/** 로그인 화면의 주소. 이 아래에 있는 동안은 아직 로그인 전이다 (comLoginProc.do 같은 중간 주소 포함) */
private const val LOGIN_PATH = "/fe/mypage/com/comLogin"

/**
 * 실제 마이알뜰폰 로그인 페이지를 WebView로 띄운다. 아이디·비밀번호는 사이트에 직접 입력되고, 앱은 보지 않는다.
 *
 * 로그인이 끝났는지는 페이지 주소가 로그인 화면을 벗어날 때마다 API로 확인한다.
 * (로그인 성공 후 사이트가 다른 페이지로 이동하므로 그 시점에 쿠키가 생겨 있다.)
 */
@SuppressLint("SetJavaScriptEnabled") // 사이트가 jQuery로 화면 조각을 불러와서 JS 없이는 로그인이 안 된다
@Composable
fun LoginScreen(
    checkLoggedIn: suspend () -> Boolean,
    onLoggedIn: () -> Unit,
    modifier: Modifier = Modifier,
    /** 첫 실행이면 단계 표시("1 / 4")와 뒤로 가기(환영 화면으로). 로그인이 풀려 다시 로그인할 때는 없다 */
    firstRun: Pair<StepPosition, () -> Unit>? = null,
) {
    val colors = KtmyrTheme.colors
    val scope = rememberCoroutineScope()
    val currentCheck by rememberUpdatedState(checkLoggedIn)
    val currentOnLoggedIn by rememberUpdatedState(onLoggedIn)

    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    // 로그인 화면이 실제로 그려졌는지. 그 전까지는 빈 흰 화면 대신 로딩 안내를 덮어 보여 준다
    var siteVisible by remember { mutableStateOf(false) }
    // 사이트가 페이지 로드 완료를 여러 번 알려 와서, 그려졌는지 확인하는 작업은 한 번만 돌린다
    var waitingForSite by remember { mutableStateOf(false) }
    val openedAt = remember { SystemClock.elapsedRealtime() }

    // 시스템 뒤로 가기를 누르면 앱을 닫는 대신 WebView 안에서 뒤로 간다
    BackHandler(enabled = canGoBack) { webView?.goBack() }

    fun checkIfLoggedIn(url: String?) {
        if (checking || !isPastLoginPage(url)) return
        checking = true
        scope.launch {
            val loggedIn = runCatching { currentCheck() }.getOrDefault(false)
            checking = false
            if (loggedIn) currentOnLoggedIn()
        }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) {
            if (firstRun != null) {
                LoginStepHeader(firstRun.first, onBack = firstRun.second, modifier = Modifier.padding(bottom = 16.dp))
            }
            Text(
                "마이알뜰폰 계정으로 로그인해 주세요", fontSize = 24.sp, lineHeight = 34.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, color = colors.text,
                modifier = Modifier.padding(top = if (firstRun != null) 8.dp else 16.dp),
            )
            // 비밀번호를 앱이 보는지 걱정하는 사람이 많아서, 입력 칸 바로 위에서 먼저 답한다
            Row(
                Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(colors.segment).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_lock), contentDescription = null, tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    // 문장마다 한 줄. 이어 쓰면 마지막 줄에 "않아요."만 남는다
                    "아래는 마이알뜰폰 사이트예요.\n비밀번호는 이 앱에 저장되지 않아요.",
                    fontSize = 13.sp, lineHeight = 20.sp, color = colors.sub, modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
        // 화면이 뜬 뒤 다른 페이지로 넘어가거나(카카오 등) 로그인 여부를 확인하는 동안 얇은 진행 표시
        Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(2.dp)) {
            if (siteVisible && (loading || checking)) {
                LinearProgressIndicator(Modifier.fillMaxSize(), color = colors.accent, trackColor = colors.line)
            } else {
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }
        // 불러오는 동안 WebView가 자기 칸 밖(위쪽 제목)까지 흰색으로 칠해서, 칸 안으로 자른다
        // 사이트가 그려지기 전에는 WebView를 숨기지 않고 위에 로딩 안내를 덮어 가린다.
        // (INVISIBLE로 시작했다가 VISIBLE로 바꾸면 갤럭시(One UI)에서 터치·입력 포커스가 WebView로 가지 않는 문제가 있다)
        Box(Modifier.fillMaxSize().clipToBounds()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true // 사이트가 localStorage에 로그인 표시를 저장한다
                        // 모바일 사이트의 화면 폭을 그대로 쓰고, 페이지에 적힌 viewport를 따른다
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(false) // 새 창 요청은 같은 WebView에서 연다
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        // 로그인 실패 안내 같은 JS alert/confirm이 아무 표시 없이 멈추지 않게 기본 처리를 쓴다
                        webChromeClient = WebChromeClient()

                        // Compose 안의 WebView가 터치와 입력 포커스를 직접 받도록
                        isFocusable = true
                        isFocusableInTouchMode = true
                        isClickable = true
                        setOnTouchListener { view, event ->
                            if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP) {
                                if (!view.hasFocus()) view.requestFocus()
                                // 위아래 스크롤 컨테이너가 터치를 가로채지 않게 한다 (입력 칸 누름이 취소되는 것 방지)
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            false // 이벤트는 그대로 WebView가 처리한다 (입력 칸 포커스·버튼 누름)
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                view.openNonWebLink(request.url)

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                Log.d(TAG, "page finished +${SystemClock.elapsedRealtime() - openedAt}ms")
                                if (!siteVisible && !waitingForSite) {
                                    waitingForSite = true
                                    view.whenContentDrawn {
                                        Log.d(TAG, "login form visible +${SystemClock.elapsedRealtime() - openedAt}ms")
                                        siteVisible = true
                                    }
                                }
                                checkIfLoggedIn(url)
                            }

                            // SPA라 페이지를 새로 불러오지 않고 주소만 바꾸는 경우(history.pushState)도 여기로 온다
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                canGoBack = view.canGoBack()
                                checkIfLoggedIn(url)
                            }
                        }
                        // 터치를 받으려면 화면에 보이는 상태여야 한다. 숨기지 않고 늘 보이게 두고 위에 안내를 덮는다
                        visibility = View.VISIBLE
                        Log.d(TAG, "load start +${SystemClock.elapsedRealtime() - openedAt}ms")
                        loadUrl(LOGIN_URL)
                        webView = this
                    }
                },
                // 사이트가 그려지면 WebView가 포커스를 갖게 해서, 입력 칸을 누를 때 키보드가 바로 올라오게 한다
                update = { view ->
                    view.visibility = View.VISIBLE
                    if (siteVisible && !view.hasFocus()) view.requestFocus()
                },
                onRelease = { it.destroy() },
            )
            if (!siteVisible) {
                Column(
                    Modifier.fillMaxSize().background(colors.bg)
                        // 불러오는 동안의 터치가 아래 WebView로 내려가지 않게 막는다
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(32.dp), color = colors.accent, strokeWidth = 3.dp)
                    Text(
                        "마이알뜰폰 로그인 화면을 불러오고 있어요", fontSize = 14.sp, color = colors.sub,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
    }
}

private const val TAG = "KtmyrLogin"

/**
 * 사이트는 JS로 화면을 그려서, 페이지 로드가 끝난(onPageFinished) 뒤에도 잠시 흰 화면이다.
 * 입력 칸이나 버튼이 생길 때까지 0.15초마다 확인하고, 3초가 지나면 그냥 보여 준다.
 */
private fun WebView.whenContentDrawn(attempt: Int = 0, onDrawn: () -> Unit) {
    evaluateJavascript("document.querySelector('input, button') !== null") { result ->
        if (result == "true" || attempt >= 20) {
            onDrawn()
        } else {
            postDelayed({ whenContentDrawn(attempt + 1, onDrawn) }, 150)
        }
    }
}

/** 마이알뜰폰 사이트 안이면서 로그인 화면(/fe/mypage/com/comLogin…)이 아닌 곳 */
private fun isPastLoginPage(url: String?): Boolean {
    val uri = url?.let(Uri::parse) ?: return false
    return uri.host == SITE_HOST && !(uri.path ?: "").startsWith(LOGIN_PATH)
}

/**
 * http(s)가 아닌 링크(예: 카카오톡 앱을 여는 intent://)는 WebView가 열 수 없으니 다른 앱으로 넘긴다.
 * 웹 페이지가 임의의 앱 화면을 열지 못하도록 브라우저용 링크로만 제한한다 (BROWSABLE, component 제거).
 */
private fun WebView.openNonWebLink(uri: Uri): Boolean {
    if (uri.scheme == "http" || uri.scheme == "https") return false
    val intent = try {
        if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
        else Intent(Intent.ACTION_VIEW, uri)
    } catch (e: URISyntaxException) {
        return true
    }
    intent.addCategory(Intent.CATEGORY_BROWSABLE)
    intent.component = null
    intent.selector = null
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // 해당 앱이 없으면 페이지가 지정한 웹 대체 주소로 이동
        intent.getStringExtra("browser_fallback_url")?.let(::loadUrl)
    }
    return true
}
