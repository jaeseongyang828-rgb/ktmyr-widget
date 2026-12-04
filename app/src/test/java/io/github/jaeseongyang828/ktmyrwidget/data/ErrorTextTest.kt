package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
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
    fun `서버 오류는 결과 코드를 작게 붙인다`() {
        assertEquals("마이알뜰폰에 문제가 있어요 (N0001)", ErrorText.of(KtmyrException.Server(500, "N0001", "내부 메시지"), online = true))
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
}
