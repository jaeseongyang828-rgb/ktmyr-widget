package io.github.jaeseongyang828.ktmyrwidget.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * 미리보기(위젯 목록, Compose Preview)와 샘플 데이터 모드에 쓰는 가짜 사용량. 실제 사용자 정보는 넣지 않는다.
 * 번호는 사이트처럼 일부만 가리고, 기간은 이번 달 1일~말일.
 */
fun sampleSnapshot(fetchedAt: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): UsageSnapshot {
    val today = fetchedAt.atZone(zone).toLocalDate()
    val end = today.with(TemporalAdjusters.lastDayOfMonth())
    val apiDate = DateTimeFormatter.ofPattern("yyyy.MM.dd")
    return UsageSnapshot(
        phoneMasked = "010-12**-34**",
        // 위젯 목록 미리보기와 환영 그림에도 쓰여서, 특정 회선이 드러나지 않는 이름으로
        partnerName = "마이알뜰폰",
        planName = "5G 데이터 15GB+",
        periodStart = apiDate.format(today.withDayOfMonth(1)),
        // 사이트는 이용 기간의 마지막 날(말일)을 준다
        periodEnd = apiDate.format(end),
        remainDays = ChronoUnit.DAYS.between(today, end).toInt(),
        data = Quota(total = 15L * 1024 * 1024, used = 9L * 1024 * 1024 + 300 * 1024),
        voice = Quota(total = 300L * 60, used = 87L * 60 + 25),
        // 영상통화(부가통화)는 따로 계산한다
        video = Quota(total = 100L * 60, used = 12L * 60),
        sms = Quota(total = 100, used = 12),
        fetchedAt = fetchedAt,
    )
}
