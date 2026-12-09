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
 * 세션이 끝났으면 HTTP 200에 `{"returnCode":"02","resultMsg":"로그인 세션에 문제가 발생하였습니다."}`가 온다.
 */
@Serializable
data class CircuitChangeResponse(
    val resultCode: String? = null,
    val resultMsg: String? = null,
    /** 사이트 공통 응답 코드. "02"는 로그인 세션 만료다 */
    val returnCode: String? = null,
)

/**
 * `GET|POST /fe/mypage/mypage/getCircuitProductInfo.json` 응답의 항목. 회선별 요금제 이름만 쓴다.
 *
 * v1.1.2: 이 응답의 `seq`는 회선 전환 인덱스가 아니라 **상품 ID**다
 * (실제 응답 `[{"seq":585210,"prodNm":"L.POINT 스마트"}, …]`). 사이트의 changeCircuit은
 * 세션 회선 목록의 자리(0~4)를 받으므로, 이 값을 보내면 다른 회선으로 바뀌거나 거절된다.
 * 그래서 필드 자체를 받지 않는다(ignoreUnknownKeys로 무시). 요금제 이름(`prodNm`)만 회선 목록의
 * 빈 요금제 칸을 채우는 데 쓴다.
 */
@Serializable
data class CircuitProductResponse(
    val prodNm: String? = null,
)
