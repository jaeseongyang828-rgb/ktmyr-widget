package io.github.jaeseongyang828.ktmyrwidget.data

import java.util.Locale

/** 사용량을 화면에 쓸 글자로 바꾼다. 예: 3044253 KB → "2.9 GB", 851749 KB → "831 MB" */
object UsageFormat {

    /**
     * GB는 소수점 한 자리까지 쓴다 (0.1 GB = 약 100 MB라 버리면 잃는 양이 크다).
     * MB는 정수로만 쓴다. 소수점 아래는 1 MB도 안 돼 의미가 적고, 계기판·위젯에서 자리만 차지한다.
     * 남은 양을 실제보다 많아 보이게 하지 않도록 반올림하지 않고 버린다 (1023.9 MB → "1023 MB", "1024 MB"가 되지 않게).
     */
    fun dataKb(kb: Long): String = when {
        kb >= KB_PER_GB -> String.format(Locale.ROOT, "%.1f GB", kb.toDouble() / KB_PER_GB)
        kb >= KB_PER_MB -> "${kb / KB_PER_MB} MB"
        else -> "$kb KB"
    }

    /** 분 단위만 (남은 통화량에서 초는 의미가 적고 위젯은 자리가 좁다). 예: 3484 → "58분", 7 → "0분" */
    fun voiceMinutes(seconds: Long): String = "${seconds / 60}분"

    fun smsCount(count: Long): String = "${count}건"

    /** 데이터 남은 양. 무제한 요금제는 "무제한", 정보가 없으면 "-" */
    fun dataRemaining(quota: Quota?): String = when {
        quota == null -> "-"
        quota.unlimited -> UNLIMITED
        else -> dataKb(quota.remaining)
    }

    /** 데이터 전체 양. 무제한이면 null (전체가 없으므로 화면에서 "/ …"를 빼야 한다) */
    fun dataTotal(quota: Quota?): String? = when {
        quota == null || quota.unlimited -> null
        else -> dataKb(quota.total)
    }

    /** 음성 남은 양. 무제한이면 "무제한" */
    fun voiceRemaining(quota: Quota?): String = when {
        quota == null -> "-"
        quota.unlimited -> UNLIMITED
        else -> voiceMinutes(quota.remaining)
    }

    /** 문자 남은 양. 무제한이면 "무제한" */
    fun smsRemaining(quota: Quota?): String = when {
        quota == null -> "-"
        quota.unlimited -> UNLIMITED
        else -> smsCount(quota.remaining)
    }

    /**
     * 데이터 사용량. 무제한이면 null (셀 것이 없으므로 화면에서 뺀다).
     * 남은 양은 한 자리로 줄여 보여 주지만, 쓴 양은 사이트처럼 두 자리로 둔다
     * (0.03GB를 "31457 KB"로 보여 주면 오히려 읽기 어렵다).
     */
    fun dataUsed(quota: Quota?): String? = when {
        quota == null -> null
        // 무제한인데 사이트가 쓴 양을 주지 않았으면 숫자를 지어내지 않는다
        quota.unlimited && !quota.usedKnown -> null
        else -> dataKbPrecise(quota.used)
    }

    private fun dataKbPrecise(kb: Long): String = when {
        kb >= KB_PER_GB -> String.format(Locale.ROOT, "%.2f GB", kb.toDouble() / KB_PER_GB)
        kb >= KB_PER_MB -> String.format(Locale.ROOT, "%.1f MB", kb.toDouble() / KB_PER_MB)
        else -> "$kb KB"
    }

    /** 음성 사용량. 무제한이고 쓴 양을 사이트가 안 주면 null */
    fun voiceUsed(quota: Quota?): String? = when {
        quota == null -> null
        quota.unlimited && !quota.usedKnown -> null
        else -> voiceMinutes(quota.used)
    }

    /** 문자 사용량. 무제한이고 쓴 양을 사이트가 안 주면 null */
    fun smsUsed(quota: Quota?): String? = when {
        quota == null -> null
        quota.unlimited && !quota.usedKnown -> null
        else -> smsCount(quota.used)
    }

    const val UNLIMITED = "무제한"

    private const val KB_PER_MB = 1024L
    private const val KB_PER_GB = 1024L * 1024L
}
