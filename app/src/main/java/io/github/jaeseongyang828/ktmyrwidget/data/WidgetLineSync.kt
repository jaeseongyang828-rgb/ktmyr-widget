package io.github.jaeseongyang828.ktmyrwidget.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 위젯에 지정된 다른 회선들의 사용량을 차례로 받아 오는 일 (v1.2.0, v1.2.1).
 *
 * 위젯 버튼·자동 갱신·앱 화면의 새로고침이 모두 [UsageSync.refreshLocked]를 거치는데, 그 조회는
 * 회선을 하나씩 바꿔 가며 사이트에 묻는다. 그래서 앱에서 고른 회선을 먼저 받은 뒤, 위젯에 지정된
 * 나머지 회선을 순서대로 이어서 받는다. 회선 수만큼 느려지므로 전체 시간에 한도를 두고,
 * 한 회선이 늦거나 실패해도 나머지는 계속 받는다.
 *
 * v1.2.1: 조회가 [UsageRepository.fetchUsageFast]로 바뀌어 회선 하나에 1~2초면 끝난다. 한도도
 * 그에 맞춰 회선당 10초·전체 45초로 줄여, 5회선을 한 번에 받아도 "갱신 중"에 머물지 않게 했다.
 *
 * 사이트 조회 자체는 [fetch]로 받는다. 그래서 안드로이드 없이 가짜 조회로도 시험할 수 있다.
 *
 * @param perLineTimeoutMillis 회선 한 개에 걸리는 최대 시간 (넘으면 그 회선만 건너뛴다)
 * @param totalBudgetMillis 이 일에 쓸 수 있는 전체 시간. 남은 시간이 없으면 나머지 회선은 다음 갱신으로 미룬다
 * @param now 현재 시각(밀리초). 시험에서 시간을 마음대로 흘려보내려고 넣어 둔다
 */
class WidgetLineSync(
    private val perLineTimeoutMillis: Long = PER_LINE_TIMEOUT_MILLIS,
    private val totalBudgetMillis: Long = TOTAL_BUDGET_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /**
     * 위젯에 지정된 회선 중 [mainPhone](앱에서 고른 회선)을 뺀 나머지를 순서대로 받아 [onSnapshot]에 넘긴다.
     * 성공한 회선은 그 자리에서 바로 넘기므로, 중간에 실패하거나 취소돼도 이미 받은 회선은 남는다.
     *
     * @param fetch 회선 하나(그 회선의 줄과 번호)를 조회한다. [UsageLine]은 회선 목록에서 번호로 찾은 줄이며,
     *   목록에 없는 번호(계정에서 사라졌거나 목록을 아직 못 받은 경우)면 null이다
     * @return 이번에 채운 회선 수
     */
    suspend fun sync(
        state: UsageState,
        mainPhone: String?,
        fetch: suspend (line: UsageLine?, phone: String) -> UsageFetch,
        onSnapshot: suspend (phone: String, snapshot: UsageSnapshot) -> Unit,
    ): Int {
        val phones = pendingPhones(state, mainPhone)
        if (phones.isEmpty()) return 0
        val started = now()
        var refreshed = 0
        for (phone in phones) {
            val left = totalBudgetMillis - (now() - started)
            if (left <= 0) break
            // 회선 구분값(seq)은 세션마다 달라서, 조회 직전에 아는 목록에서 번호로 다시 찾는다.
            // 줄을 못 찾아도 번호로 찾는 경로가 있어서 null로 넘긴다
            val line = state.lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == phone }
            val result = try {
                withTimeoutOrNull(minOf(perLineTimeoutMillis, left)) { fetch(line, phone) }
            } catch (e: CancellationException) {
                // 화면이 닫히는 등 진짜 취소는 그대로 알린다 (이 회선만의 시간 초과는 withTimeoutOrNull이 null로 준다)
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            // 사이트가 다른 회선을 보여 줬다면(회선 인증 전 등) 그 값을 이 회선 것으로 저장하지 않는다
            if (normalizePhoneMasked(result.snapshot.phoneMasked) != phone) continue
            onSnapshot(phone, result.snapshot)
            refreshed++
        }
        return refreshed
    }

    companion object {
        /**
         * 회선 한 개 조회에 걸리는 최대 시간 (v1.2.1). 빠른 경로는 회선 변경과 사용량 두 요청뿐이라
         * 1~2초면 끝난다. 10초가 지나도 응답이 없으면 그 회선만 건너뛴다
         */
        const val PER_LINE_TIMEOUT_MILLIS = 10_000L

        /**
         * 회선을 여러 개 돌아도 전체 갱신이 이 시간을 넘지 않게 한다 (v1.2.1: 60초 → 45초).
         * 앱 화면이 기다리는 한도(95초)와 조회 한도(25초) 안에서, 5회선도 여유 있게 끝난다
         */
        const val TOTAL_BUDGET_MILLIS = 45_000L
    }
}

/**
 * 이번 갱신에서 채워야 할 회선 번호들: 위젯에 지정된 회선 중 앱에서 고른 회선([mainPhone])을 뺀 값.
 * 같은 회선을 여러 위젯이 지정했어도 한 번만 받는다.
 */
fun pendingPhones(state: UsageState, mainPhone: String?): List<String> {
    val main = normalizePhoneMasked(mainPhone)
    return state.widgetLines.entries
        // 위젯 번호(appWidgetId) 순서로 돌아서 결과도 늘 같은 순서다 (시험·로그를 단순하게)
        .sortedBy { it.key }
        .mapNotNull { normalizePhoneMasked(it.value) }
        .distinct()
        .filter { it != main }
}
