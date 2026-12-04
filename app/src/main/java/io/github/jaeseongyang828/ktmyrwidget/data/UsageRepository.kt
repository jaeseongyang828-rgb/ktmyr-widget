package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import java.time.Instant

/** 한 번 조회한 결과: 지금 보고 있는 회선의 사용량과, 고를 수 있는 전체 회선 목록 */
data class UsageFetch(
    val snapshot: UsageSnapshot,
    /** 이 계정의 모든 회선. 화면의 회선 선택 목록에 쓴다 */
    val lines: List<UsageLine>,
    /** 이 사용량을 가져온 회선의 seq. 다음 조회부터 이 회선을 먼저 본다 */
    val seq: String,
)

/**
 * 지금 볼 회선을 고른다. 저장된 선택이 아직 목록에 있고 인증된 회선이면 그것,
 * 처음이거나 고른 회선이 사라졌으면 인증된 첫 번째 회선.
 */
fun pickLine(items: List<LineItem>, selectedSeq: String?): LineItem? =
    items.firstOrNull { it.line.seq == selectedSeq && it.line.authenticated }
        ?: items.firstOrNull { it.line.authenticated }

/**
 * 화면(ViewModel)과 위젯·백그라운드 작업이 공통으로 쓰는 데이터 진입점.
 *
 * 사이트에는 사용량 JSON API가 없어서 순서가 정해져 있다.
 * 1) 마이페이지 홈 HTML → 회선 목록
 * 2) 고른 회선이 지금 세션의 회선이 아니면 회선 변경 (curcuitChange.json)
 * 3) 사용량 조각 HTML → 사용량
 */
class UsageRepository(private val api: KtmyrApi) {

    suspend fun fetchUsage(selectedSeq: String? = null): UsageFetch {
        val items = KtmyrParser.parseLines(api.mainPage())
        if (items.isEmpty()) throw KtmyrException.Server(200, null, "회선 목록을 읽지 못했어요")
        val chosen = pickLine(items, selectedSeq) ?: throw KtmyrException.NoLine()
        if (!chosen.selected) api.selectCircuit(chosen.line.seq)
        val used = KtmyrParser.parseUsed(api.usageHtml())
            ?: throw KtmyrException.Server(200, null, "사용량을 읽지 못했어요")
        return UsageFetch(
            snapshot = used.toSnapshot(chosen.line, Instant.now()),
            lines = items.map { it.line },
            seq = chosen.line.seq,
        )
    }

    /** 로그인된 상태인지 가볍게 확인한다 (로그인 확인 JSON). */
    suspend fun isLoggedIn(): Boolean = try {
        api.isLoggedIn()
    } catch (e: KtmyrException.NeedLogin) {
        false
    }
}
