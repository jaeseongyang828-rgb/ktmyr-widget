package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import kotlinx.serialization.SerializationException

/**
 * 화면에 보일 오류 문장 (해요체, 홈 안내 카드에 들어가게 짧게).
 * 통신 라이브러리나 서버의 원래 메시지("timeout", "Unable to resolve host…")는 개발자용이라 로그에만 남긴다.
 */
object ErrorText {
    const val OFFLINE = "인터넷에 연결되어 있지 않아요"
    const val UNREACHABLE = "마이알뜰폰에 연결하지 못했어요"
    const val NO_LINE = "조회할 회선이 없어요"
    const val NEED_CIRCUIT_AUTH = "회선 인증이 끝난 회선이 없어요. 마이알뜰폰에서 회선 인증을 먼저 해 주세요"
    /** 조회가 정해진 시간(25초) 안에 끝나지 않았을 때 */
    const val TIMEOUT = "마이알뜰폰이 제때 답하지 않았어요. 잠시 뒤 다시 시도해 주세요"
    /** 서버가 보낸 JSON이 예상과 달라 읽지 못했을 때 */
    const val BAD_RESPONSE = "마이알뜰폰 응답을 읽지 못했어요"

    /** 다른 회선을 눌렀는데 회선 구분값을 끝내 알아내지 못해 바꾸지 못했을 때 */
    const val SWITCH_UNKNOWN_LINE = "회선 정보를 읽지 못해 다른 회선으로 바꾸지 못했어요. 잠시 뒤 다시 시도해 주세요"

    /**
     * 위 안내 뒤에 붙이는 진단 표시. 어느 화면에서 몇 줄 중 몇 줄에 회선 구분값이 있었는지를 한눈에 보여 준다.
     * 예: (m:1/5, d:-, c:-, w:-, p:-) → 마이페이지 홈 5줄 중 1줄만 seq가 있었고, 데스크톱·내 회선 정보·
     * WebView·요금제 JSON은 부르지 않았다. 다음에 또 실패하면 어느 응답을 봐야 하는지 알 수 있다 (v1.1.2에서 w 추가)
     */
    fun switchUnknownLine(diagnostics: String?): String =
        if (diagnostics.isNullOrBlank()) SWITCH_UNKNOWN_LINE else "$SWITCH_UNKNOWN_LINE ($diagnostics)"

    /** 다른 회선을 눌렀는데 조회 결과가 그 회선이 아닐 때 (목록에서 사라졌거나 회선 인증 전) */
    const val SWITCH_NOT_APPLIED = "고른 회선으로 바뀌지 않았어요. 회선 목록을 다시 확인한 뒤 다시 시도해 주세요"

    /**
     * @param e 실패 원인. IOException뿐 아니라 서버·형식 오류 등 어떤 예외든 받는다
     *   (UsageSync가 IOException이 아닌 오류도 상태로 남기기 때문)
     * @param online 실패한 순간 인터넷이 연결돼 있었는지. 꺼져 있으면 서버 탓이 아니라고 알려 준다
     */
    fun of(e: Throwable, online: Boolean): String = when {
        e is KtmyrException.NoLine -> NO_LINE
        e is KtmyrException.LineNotAuthenticated -> NEED_CIRCUIT_AUTH
        // 서버 오류는 문의하거나 제보할 때 쓰도록 결과 코드를 작게 붙인다.
        // 어느 요청이 왜 실패했는지 화면에서 바로 보이도록 우리가 남긴 이유(detail)를 먼저 쓴다
        e is KtmyrException.Server -> "마이알뜰폰에 문제가 있어요 (${e.detail ?: e.resultCode ?: "HTTP ${e.httpCode}"})"
        e is SerializationException -> BAD_RESPONSE
        !online -> OFFLINE
        else -> UNREACHABLE
    }
}
