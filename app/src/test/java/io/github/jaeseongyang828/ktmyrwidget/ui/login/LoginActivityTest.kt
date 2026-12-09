package io.github.jaeseongyang828.ktmyrwidget.ui.login

import android.app.Activity
import android.app.Application
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView

/**
 * 로그인 화면(LoginActivity)이 Compose 없이 순수 안드로이드 화면으로 만들어지는지 확인한다.
 * (실기기에서 터치가 막히던 원인이 Compose AndroidView였으므로, 그 틀 자체를 시험한다.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
class LoginActivityTest {

    @Test
    fun `login screen is a plain native layout with a WebView filling the rest`() {
        val activity = Robolectric.buildActivity(LoginActivity::class.java).setup().get()

        val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        assertTrue("root must be a plain LinearLayout", root is LinearLayout)
        root as LinearLayout
        assertEquals(LinearLayout.VERTICAL, root.orientation)
        assertEquals("top bar + WebView", 2, root.childCount)

        val topBar = root.getChildAt(0) as FrameLayout
        assertEquals((48 * activity.resources.displayMetrics.density).toInt(), topBar.layoutParams.height)

        val web = root.getChildAt(1)
        assertTrue("web view must be a plain android.webkit.WebView", web is WebView)
        val params = web.layoutParams as LinearLayout.LayoutParams
        assertEquals("WebView takes the remaining height", 1f, params.weight, 0f)

        // WebView 설정 (네이버 로그인 새 창·쿠키)
        val settings = (web as WebView).settings
        assertTrue(settings.javaScriptEnabled)
        assertTrue(settings.domStorageEnabled)
        assertTrue(settings.javaScriptCanOpenWindowsAutomatically)
        assertTrue(settings.supportMultipleWindows())

        // 사이트 로그인 화면을 불러온다
        val shadow = shadowOf(web) as ShadowWebView
        assertEquals("https://ktmyr.com/fe/mypage/com/comLoginForm.do", shadow.lastLoadedUrl)

        // 위쪽 막대: 뒤로 버튼과 제목
        val labels = (0 until topBar.childCount).map { (topBar.getChildAt(it) as TextView).text.toString() }
        assertEquals(listOf("← 뒤로", "마이알뜰폰 로그인"), labels)

        // 뒤로를 누르면 로그인하지 않은 채(RESULT_CANCELED) 닫힌다
        topBar.getChildAt(0).performClick()
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }

    @Test
    fun `login page is left only after ktmyr mypage`() {
        assertTrue(isPastLoginPage("https://ktmyr.com/fe/mypage/mypage/main/mypageMain.do"))
        assertTrue(!isPastLoginPage("https://ktmyr.com/fe/mypage/com/comLoginForm.do"))
        assertTrue(!isPastLoginPage("https://ktmyr.com/fe/mypage/com/comLoginProc.do"))
        assertTrue(!isPastLoginPage("https://nid.naver.com/nidlogin.login"))
        assertTrue(!isPastLoginPage(null))
    }
}
