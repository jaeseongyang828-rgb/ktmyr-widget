package io.github.jaeseongyang828.ktmyrwidget.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant

/**
 * 제공량과 사용량. 단위는 종류마다 다르다 (데이터 KB, 음성 초, 문자 건).
 * 요금제가 무제한이면(사이트가 "기본제공"으로 준다) unlimited = true이고 total·used는 0이다.
 */
@Serializable
data class Quota(
    val total: Long,
    val used: Long,
    val unlimited: Boolean = false,
    /**
     * 사이트가 실제 사용량을 알려 줬는지. 무제한 항목은 "기본제공"만 오고 쓴 양을 주지 않는 경우가 있어서,
     * 그때 used는 0이지만 화면에 "0분 사용"이라고 쓰면 사실과 다르다.
     */
    val usedKnown: Boolean = true,
) {
    val remaining: Long get() = if (unlimited) 0 else (total - used).coerceAtLeast(0)

    /** 남은 비율 0.0~1.0. 무제한이면 가득 찬 것으로 그린다 */
    val remainingRatio: Float get() = when {
        unlimited -> 1f
        total <= 0 -> 0f
        else -> remaining.toFloat() / total
    }
}

/** 화면과 위젯이 그리는 데 필요한 값만 모은 사용량 스냅샷 */
@Serializable
data class UsageSnapshot(
    val phoneMasked: String?,
    val partnerName: String?,
    val planName: String?,
    /** 이용 기간 시작일 (yyyy.MM.dd) */
    val periodStart: String?,
    /** 이용 기간 마지막 날 (yyyy.MM.dd) */
    val periodEnd: String?,
    /** 마지막 날까지 남은 날 수 (오늘 제외) */
    val remainDays: Int?,
    val data: Quota?,
    val voice: Quota?,
    /** 영상통화(부가통화). 요금제에 없거나 다 쓴 0분이면 null */
    val video: Quota? = null,
    val sms: Quota?,
    @Serializable(with = InstantAsEpochMillis::class)
    val fetchedAt: Instant,
)

/**
 * 사용량을 볼 수 있는 회선 하나. 여러 회선을 쓰는 계정에서 앱 화면에 골라 보여 준다.
 * seq는 사이트가 회선을 구분하는 값으로, 조회할 회선을 바꿀 때 그대로 보낸다.
 * 번호·요금제는 개인정보라 로그아웃하면 사용량과 함께 지운다 (UsageState).
 */
@Serializable
data class UsageLine(
    /** 사이트의 회선 구분값 (changeCircuit('4', …)의 4) */
    val seq: String,
    /** 마스킹된 전화번호, 예: 010-12**-34** */
    val phoneMasked: String? = null,
    /** 요금제 이름 */
    val planName: String? = null,
    /**
     * 통신사(알뜰폰 사업자) 이름, 예: 핀다이렉트·쉐이크모바일·프리티 (v1.1.4).
     * 사이트가 회선마다 그리는 사업자 로고 이미지의 alt 글자에서 읽는다. 모르면 null
     */
    val partnerName: String? = null,
    /** 계정의 대표번호인지 */
    val primary: Boolean = false,
    /** 회선 인증이 끝난 회선인지. N이면 사이트가 이 회선의 정보를 보여 주지 않는다 */
    val authenticated: Boolean = true,
)

/** 사이트가 그린 회선 목록의 한 줄: 회선 + 지금 세션이 보고 있는 회선인지 */
data class LineItem(val line: UsageLine, val selected: Boolean)

/** 사용량 HTML 조각에서 읽은 값 (아직 단위를 붙이지 않은 원문 그대로) */
data class UsedUsage(
    val periodStart: String?,
    val periodEnd: String?,
    val data: Quota?,
    val voice: Quota?,
    /** 영상통화(부가통화). 요금제에 없거나 다 쓴 0분이면 null */
    val video: Quota? = null,
    val sms: Quota?,
)

/** 화면·위젯용 스냅샷으로 바꾼다. 남은 날은 기간 마지막 날에서 오늘을 뺀 값이다. */
fun UsedUsage.toSnapshot(line: UsageLine, fetchedAt: Instant, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): UsageSnapshot {
    val today = fetchedAt.atZone(zone).toLocalDate()
    val end = periodEnd?.let { KtmyrParser.parseDate(it) }
    return UsageSnapshot(
        phoneMasked = line.phoneMasked,
        partnerName = line.partnerName,
        planName = line.planName,
        periodStart = periodStart,
        periodEnd = periodEnd,
        remainDays = end?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it).toInt() },
        data = data,
        voice = voice,
        video = video,
        sms = sms,
        fetchedAt = fetchedAt,
    )
}

/** Instant를 JSON에 숫자(epoch 밀리초)로 저장한다. kotlinx.serialization은 java.time 타입을 기본 지원하지 않는다. */
object InstantAsEpochMillis : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("InstantAsEpochMillis", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}
