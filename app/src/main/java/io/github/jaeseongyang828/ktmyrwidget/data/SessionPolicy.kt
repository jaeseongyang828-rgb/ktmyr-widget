package io.github.jaeseongyang828.ktmyrwidget.data

import kotlin.random.Random

/**
 * 로그인 유지 규칙 (v1.4.0).
 *
 * 마이알뜰폰은 마이페이지를 오래 열어 두면 서버가 로그인 세션을 끊는다(앱에서 "로그인이 필요해요"로 바뀜).
 * 세션을 끊는 정확한 유휴 시간은 사이트가 알려 주지 않아서, 짧게 자주 활동을 남기는 쪽으로 잡았다.
 *
 * - 조회할 때: 마지막 연장 후 15분이 지났으면 사용량을 받기 전에 먼저 세션을 확인·연장한다.
 *   만료까지 기다리면 제때 실행돼도 연장이 안 되는 경우가 생긴다.
 * - 안전망 알람: 연장할 때마다 20~25분 뒤로 다시 맞춘다. 폰이 쉬는 동안(Doze) 알람은 늦게 올 수 있어
 *   여유를 두었고, 범위를 둔 것은 사용자마다 알람이 같은 시각에 몰리지 않게 하기 위해서다.
 * - 알람 때 네트워크가 안 되면 5분 뒤 한 번 더 시도한다. 다만 마지막 연장에서 한 시간이 지나면
 *   (세션이 이미 끝났을 시간) 오프라인 재시도를 멈춘다. 다음 조회·앱 실행에서 다시 로그인하면 된다.
 *
 * 위 값들은 단위 테스트(SessionPolicyTest)로 경계를 확인한다.
 */
object SessionPolicy {
    private const val MINUTE = 60_000L

    /** 조회 전에 미리 연장하는 간격 (마지막 연장에서 이만큼 지났으면) */
    private const val EXTEND_AFTER = 15 * MINUTE

    /** 안전망 알람 간격 (이 범위 안에서 무작위) */
    private const val ALARM_MIN = 20 * MINUTE
    private const val ALARM_MAX = 25 * MINUTE

    /** 세션이 살아 있다고 보는 최대 시간. 이보다 오래 지났으면 오프라인 알람 재시도를 멈춘다 */
    private const val SESSION_LIFETIME = 60 * MINUTE

    /** 알람 때 네트워크가 안 되면 이만큼 뒤에 다시 시도한다 */
    const val ALARM_RETRY_MILLIS = 5 * MINUTE

    fun shouldExtend(lastExtendedAt: Long, now: Long): Boolean =
        // 시계가 뒤로 돌아간 경우(lastExtendedAt > now)도 안전하게 연장한다
        now - lastExtendedAt >= EXTEND_AFTER || lastExtendedAt > now

    fun nextAlarmDelayMillis(random: Random = Random.Default): Long =
        random.nextLong(ALARM_MIN, ALARM_MAX + 1)

    /** 세션이 이미 끝났을 시간이 지났으면 오프라인 재시도를 멈춘다 (다음 조회 때 결과를 알게 된다) */
    fun shouldRetryAlarm(lastExtendedAt: Long, now: Long): Boolean =
        now - lastExtendedAt < SESSION_LIFETIME
}
