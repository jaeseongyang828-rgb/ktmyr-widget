package io.github.jaeseongyang828.ktmyrwidget.data.api

import java.io.IOException

/**
 * 마이알뜰폰 조회 오류. IOException을 상속해서 OkHttp의 네트워크 오류와 같은 catch로 받을 수 있게 한다.
 */
sealed class KtmyrException(message: String) : IOException(message) {
    /** 세션이 끝나서 다시 로그인해야 하는 상태 (로그인 화면이 내려왔거나 401/403) */
    class NeedLogin(message: String = "다시 로그인해야 해요") : KtmyrException(message)

    /** 로그인은 됐지만 조회할 회선이 없음 */
    class NoLine : KtmyrException("조회할 회선이 없어요")

    /** 회선 인증(본인 확인)이 끝나지 않은 회선이라 사이트가 정보를 주지 않는다 */
    class LineNotAuthenticated : KtmyrException("회선 인증이 필요해요")

    /** 그 밖의 서버 오류 (HTTP 오류 또는 예상과 다른 응답) */
    class Server(val httpCode: Int, val resultCode: String?, message: String?) :
        KtmyrException(message ?: "서버 오류 (HTTP $httpCode, $resultCode)")
}
