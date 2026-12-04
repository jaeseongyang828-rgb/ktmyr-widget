package io.github.jaeseongyang828.ktmyrwidget.data

import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 로그인 상태를 끝내는 일을 맡는다.
 *
 * 마이알뜰폰은 사이트가 로그아웃 주소를 공개된 JS에 두지 않아서, 기기의 쿠키와 사이트 저장소를 지우는 것으로 끝낸다
 * (세션 쿠키가 사라지면 이 기기에서는 더 이상 로그인 상태가 아니다). 버튼이 항상 동작해야 하므로 실패해도 진행한다.
 */
class SessionManager {

    suspend fun logout() {
        clearLocal()
        Log.i(TAG, "local session cleared")
    }

    /** 쿠키(세션)와 사이트의 localStorage를 함께 지워야 다음 로그인 화면이 깨끗하게 뜬다. */
    private suspend fun clearLocal() {
        WebStorage.getInstance().deleteAllData()
        val cookies = CookieManager.getInstance()
        suspendCancellableCoroutine { cont ->
            cookies.removeAllCookies { cont.resume(Unit) }
        }
        cookies.flush()
    }

    private companion object {
        const val TAG = "KtmyrSession"
    }
}
