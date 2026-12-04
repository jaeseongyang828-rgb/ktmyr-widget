package io.github.jaeseongyang828.ktmyrwidget.data.api

import kotlinx.serialization.Serializable

// ktmyr.com 응답 형식. 필요한 필드만 선언하고 나머지는 무시한다 (KtmyrJson.ignoreUnknownKeys).
// 서버가 필드를 빼거나 null로 보내도 죽지 않도록 전부 nullable + 기본값으로 둔다.

/** `POST /fe/mypage/mypage/main/mypageMainCheck.json` 응답. 로그인돼 있으면 checkLogin = "Y" */
@Serializable
data class LoginCheckResponse(
    val checkLogin: String? = null,
)

/**
 * `POST /fe/mypage/circuit/curcuitChange.json` 응답.
 * 성공하면 resultMsg = "회선이 변경 되었습니다." 가 온다.
 */
@Serializable
data class CircuitChangeResponse(
    val resultCode: String? = null,
    val resultMsg: String? = null,
)

/** `POST /fe/mypage/mypage/getCircuitProductInfo.json` 응답의 항목. seq는 회선 번호, prodNm은 요금제 이름 */
@Serializable
data class CircuitProductResponse(
    val seq: String? = null,
    val prodNm: String? = null,
)
