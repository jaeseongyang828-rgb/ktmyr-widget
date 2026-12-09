package io.github.jaeseongyang828.ktmyrwidget.data

/**
 * 사용자가 직접 누르는 새로고침 규칙.
 *
 * - 3초에 한 번만 받는다(v1.3.1). 위젯을 연타해도 ktmyr.com에 요청이 몰리지 않게 하려는 것이다.
 *   (v1.3.0까지는 1분이었다)
 * - "갱신 중" 표시는 2분이 지나면 끝난 것으로 본다. 작업이 중간에 죽어도 표시가 계속 남지 않게 하려는 것이다.
 *   이 시간은 한 번의 갱신이 걸릴 수 있는 최대 시간(조회 25초 + 위젯 회선 45초 = 70초)보다 넉넉하다.
 *   그래도 표시가 남는 일이 없도록 화면·위젯은 이 시각을 지나면 스스로 "갱신 중"을 벗어난다 (v1.2.3).
 */
object RefreshPolicy {
    const val COOLDOWN_MILLIS = 3_000L
    private const val REFRESHING_TIMEOUT_MILLIS = 2 * 60_000L

    fun canRequest(lastRequestedAt: Long?, now: Long): Boolean =
        // 시계가 뒤로 돌아간 경우(lastRequestedAt > now)도 막지 않는다
        lastRequestedAt == null || now - lastRequestedAt >= COOLDOWN_MILLIS || lastRequestedAt > now

    fun isRefreshing(refreshingSince: Long?, now: Long): Boolean =
        refreshingSince != null && now - refreshingSince in 0 until REFRESHING_TIMEOUT_MILLIS

    /**
     * 조회가 끝날 때 "갱신 중" 표시를 지울지 정한다 (v1.2.3).
     *
     * 내가 건 표시일 때만(null이 되는 방향으로) 지운다. 조회가 도는 사이에 사용자가 새로고침을 다시 눌러
     * 새 표시를 걸었다면 그것은 그 요청의 것이므로 그대로 두고, 그 요청이 끝날 때 지우게 한다.
     * (예전에는 마무리에서 무조건 지워서 남의 표시를 지우거나, 반대로 내 것인데 비교가 어긋나 남겨 두기도 했다)
     */
    fun clearRefreshing(current: Long?, started: Long?): Long? =
        if (current == started) null else current
}
