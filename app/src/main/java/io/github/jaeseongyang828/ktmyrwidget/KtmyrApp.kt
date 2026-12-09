package io.github.jaeseongyang828.ktmyrwidget

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import io.github.jaeseongyang828.ktmyrwidget.data.Notifier
import io.github.jaeseongyang828.ktmyrwidget.data.RefreshLog
import io.github.jaeseongyang828.ktmyrwidget.data.SessionManager
import io.github.jaeseongyang828.ktmyrwidget.data.SettingsStore
import io.github.jaeseongyang828.ktmyrwidget.data.UsageRepository
import io.github.jaeseongyang828.ktmyrwidget.data.UsageStore
import io.github.jaeseongyang828.ktmyrwidget.data.UsageSync
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrHeaders
import io.github.jaeseongyang828.ktmyrwidget.data.api.WebViewCookieJar
import io.github.jaeseongyang828.ktmyrwidget.data.api.WebViewLineReader
import io.github.jaeseongyang828.ktmyrwidget.update.UpdateChecker
import io.github.jaeseongyang828.ktmyrwidget.update.UpdateManager
import io.github.jaeseongyang828.ktmyrwidget.update.UpdateStore
import io.github.jaeseongyang828.ktmyrwidget.widget.WidgetPreviews
import io.github.jaeseongyang828.ktmyrwidget.work.RefreshScheduler
import io.github.jaeseongyang828.ktmyrwidget.work.SessionKeepAlive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 앱 프로세스가 뜰 때 가장 먼저 만들어지는 객체. 앱 전체에서 하나만 있는 의존성을 여기서 만든다.
 * (Hilt 같은 DI 라이브러리 대신 쓰는 수동 DI. 매니페스트의 android:name으로 등록한다.)
 */
class KtmyrApp : Application() {
    val container: AppContainer by lazy { AppContainer(applicationContext) }

    /** 앱 프로세스가 살아 있는 동안 쓰는 코루틴 범위 (화면과 무관한 일회성 작업용) */
    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // WebView의 기본 User-Agent를 여기(메인 스레드)서 한 번만 구해 둔다. 이 함수는 WebView를 초기화하며
        // 메인 스레드를 기다리므로, 네트워크 스레드에서 처음 부르면 그 자리에서 멈출 수 있다
        // (삼성 등 일부 기기에서 로그인 뒤 조회가 끝나지 않고 로딩 화면에 머물던 원인).
        BrowserUserAgent.capture(this)
        appScope.launch { WidgetPreviews.publishIfNeeded(this@KtmyrApp) }
        // v1.4.0: 재부팅 등으로 알람이 사라졌으면 로그인 세션 유지 알람을 다시 맞춘다
        appScope.launch { runCatching { container.usageSync.ensureKeepAliveArmed() } }
    }
}

/**
 * 사이트에 보내는 User-Agent. OkHttp 인터셉터(네트워크 스레드)가 언제 읽어도 안전하도록 값만 들고 있는다.
 * 값은 KtmyrApp.onCreate(메인 스레드)에서 정해지고, 그 전에 읽히면 표준 Android Chrome UA를 쓴다.
 */
object BrowserUserAgent {
    /** WebView를 만들 수 없는 기기·상황에서 쓰는 값. 마이알뜰폰이 모바일 화면을 돌려주는 표준 Android UA */
    const val FALLBACK =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @Volatile
    var value: String = FALLBACK
        private set

    /** 반드시 메인 스레드(Application.onCreate)에서 부른다. 구하지 못하면 표준 UA로 남긴다. */
    fun capture(context: Context) {
        value = runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrDefault(FALLBACK)
            .ifBlank { FALLBACK }
    }
}

class AppContainer(private val context: Context) {

    // WebView와 같은 User-Agent를 써서, 서버 입장에서 사이트를 쓰는 브라우저와 같은 클라이언트로 보이게 한다.
    // 값은 KtmyrApp.onCreate에서 이미 구해 두었으므로 여기서는 읽기만 한다 (WebView를 이 스레드에서 건드리지 않는다).
    private val userAgent: String get() = BrowserUserAgent.value

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(WebViewCookieJar())
        // 사이트 안에서 부르는 요청처럼 보이는 머리글. 데스크톱 화면용으로 요청이 고른 UA는 그대로 둔다 (v1.1.0)
        .addInterceptor(KtmyrHeaders.interceptor { userAgent })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val api = KtmyrApi(httpClient)
    // 회선 구분값(seq)이 OkHttp 응답에 없을 때 실제 화면(WebView)의 DOM에서 읽는 경로 (v1.1.2)
    // v1.1.5: 지금 회선 카드의 사업자 로고(`.my-menu-plan-info`)도 같은 DOM에서 읽는다
    private val webViewLineReader = WebViewLineReader(context)
    val usageRepository = UsageRepository(api, readPageFromWebView = { webViewLineReader.readPage() })
    val sessionManager = SessionManager()
    val usageStore = UsageStore(context)
    val settingsStore = SettingsStore(context)
    val refreshScheduler = RefreshScheduler(context, settingsStore)
    // v1.4.0: 절전 중에도 울리는 로그인 세션 유지 알람
    private val keepAlive = SessionKeepAlive(context)
    val notifier = Notifier(context)
    val usageSync = UsageSync(
        context = context,
        repository = usageRepository,
        store = usageStore,
        settings = settingsStore,
        scheduler = refreshScheduler,
        keepAlive = keepAlive,
        notifier = notifier,
        refreshLog = RefreshLog(context),
    )

    // 업데이트 확인·받기용. 마이알뜰폰 로그인 쿠키와 브라우저 헤더가 섞이지 않게 따로 만든다 (GitHub에만 쓴다)
    private val updateClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val updates = UpdateManager(
        context = context,
        store = UpdateStore(context),
        notifier = notifier,
        checker = UpdateChecker(updateClient, BuildConfig.UPDATE_JSON_URL.toHttpUrl()),
        client = updateClient,
    )

    companion object {
        const val SITE_ORIGIN = KtmyrHeaders.SITE_ORIGIN
        const val REFERER_PATH = KtmyrHeaders.REFERER_PATH
    }
}
