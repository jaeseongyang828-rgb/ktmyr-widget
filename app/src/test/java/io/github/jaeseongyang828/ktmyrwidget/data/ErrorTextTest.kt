package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorTextTest {

    @Test
    fun `통신 라이브러리의 원래 메시지 대신 사람이 읽는 문장`() {
        assertEquals("마이알뜰폰에 연결하지 못했어요", ErrorText.of(SocketTimeoutException("timeout"), online = true))
        assertEquals("마이알뜰폰에 연결하지 못했어요", ErrorText.of(UnknownHostException("Unable to resolve host"), online = true))
    }

    @Test
    fun `인터넷이 꺼져 있으면 그렇다고 알려 준다`() {
        assertEquals("인터넷에 연결되어 있지 않아요", ErrorText.of(UnknownHostException("Unable to resolve host"), online = false))
        assertEquals("인터넷에 연결되어 있지 않아요", ErrorText.of(IOException(), online = false))
    }

    @Test
    fun `서버 오류는 우리가 남긴 이유를 먼저 보여 준다`() {
        // v1.0.6까지는 detail이 화면에서 빠져 "HTTP 200"만 보였고, 어느 요청이 왜 실패했는지 알 수 없었다
        assertEquals(
            "마이알뜰폰에 문제가 있어요 (회선 목록 없음: 점검 중입니다)",
            ErrorText.of(KtmyrException.Server(200, null, "회선 목록 없음: 점검 중입니다"), online = true),
        )
        assertEquals("마이알뜰폰에 문제가 있어요 (내부 메시지)", ErrorText.of(KtmyrException.Server(500, "N0001", "내부 메시지"), online = true))
        // 이유가 없으면 결과 코드, 그것도 없으면 HTTP 코드로 내려간다
        assertEquals("마이알뜰폰에 문제가 있어요 (N0001)", ErrorText.of(KtmyrException.Server(500, "N0001", null), online = true))
        assertEquals("마이알뜰폰에 문제가 있어요 (HTTP 502)", ErrorText.of(KtmyrException.Server(502, null, null), online = true))
    }

    @Test
    fun `회선이 없으면 인터넷 상태와 상관없이`() {
        assertEquals("조회할 회선이 없어요", ErrorText.of(KtmyrException.NoLine(), online = false))
        assertEquals(
            "회선 인증이 끝난 회선이 없어요. 마이알뜰폰에서 회선 인증을 먼저 해 주세요",
            ErrorText.of(KtmyrException.LineNotAuthenticated(), online = true),
        )
    }

    @Test
    fun `회선 정보를 읽지 못한 안내에 어느 화면이었는지 짧게 붙인다`() {
        // 다음에 또 실패했을 때 어느 응답을 봐야 하는지 화면만보 알 수 있게 한다 (v1.1.1)
        assertEquals(
            "회선 정보를 읽지 못해 다른 회선으로 바꾸지 못했어요. 잠시 뒤 다시 시도해 주세요 (m:1/5, d:-, c:-, w:-, p:-)",
            ErrorText.switchUnknownLine("m:1/5, d:-, c:-, w:-, p:-"),
        )
        assertEquals(ErrorText.SWITCH_UNKNOWN_LINE, ErrorText.switchUnknownLine(null))
        assertEquals(ErrorText.SWITCH_UNKNOWN_LINE, ErrorText.switchUnknownLine(""))
    }

    @Test
    fun `통신 오류가 아닌 예외도 사람이 읽는 문장으로 바꾼다`() {
        // UsageSync는 IOException이 아닌 오류(응답 형식, 예상 못 한 오류)도 상태로 남긴다
        assertEquals("마이알뜰폰 응답을 읽지 못했어요", ErrorText.of(SerializationException("Unexpected JSON token"), online = true))
        assertEquals("마이알뜰폰에 연결하지 못했어요", ErrorText.of(IllegalStateException("boom"), online = true))
    }
}
