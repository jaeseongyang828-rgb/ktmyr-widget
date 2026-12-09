package io.github.jaeseongyang828.ktmyrwidget.data

/**
 * 회선 목록의 순서와 대표회선 따라가기 (v1.4.2).
 *
 * 회선을 가리키는 키는 마스킹 번호([normalizePhoneMasked])를 먼저 쓰고, 번호를 읽지 못한 줄은 seq를 쓴다.
 * seq는 로그인 세션마다 달라질 수 있지만(2026-12-05 확인) 번호가 없는 줄은 그것 말고 가리킬 값이 없다.
 * 안드로이드에 의존하지 않으므로 단위 테스트로 그대로 확인한다.
 */

/** 회선 하나를 가리키는 키: 마스킹 번호 → seq 순서. 둘 다 없으면 빈 문자열 */
fun lineKey(line: UsageLine): String =
    normalizePhoneMasked(line.phoneMasked) ?: line.seq.trim()

/**
 * 사용자가 정한 순서([lineOrder])대로 회선 목록을 늘어놓는다.
 *
 * - [lineOrder]에 있는 회선은 그 순서대로 앞에 온다
 * - [lineOrder]에 없는 회선(새로 생긴 회선)은 원래 순서 그대로 뒤에 붙는다
 * - 목록에서 사라진 키는 건너뛴다
 * - 같은 키가 두 줄에 있으면 처음 것만 남긴다
 */
fun orderedLines(lines: List<UsageLine>, lineOrder: List<String>): List<UsageLine> {
    if (lineOrder.isEmpty()) return lines
    val byKey = lines.distinctBy(::lineKey).associateBy(::lineKey)
    val ordered = lineOrder.mapNotNull { byKey[it] }
    val placed = ordered.map(::lineKey).toSet()
    return ordered + lines.filter { lineKey(it) !in placed }
}

/** 저장해 둘 순서 목록으로 다듬는다: 공백을 떼고 빈 키를 버린다. 쓸 것이 없으면 null (저장하지 않는다) */
fun lineOrderKeys(keys: List<String>): List<String>? =
    keys.map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }

/**
 * 회선 순서만 바꾼 새 상태 (v1.4.3). 설정 화면·위젯 설정·회선 고르기 시트가 모두 이 함수로 순서를 저장한다.
 * 순서가 같으면 받은 상태를 그대로 돌려줘 쓸데없는 다시 그리기를 막는다
 */
fun UsageState.withLineOrder(keys: List<String>): UsageState {
    val order = lineOrderKeys(keys) ?: return this
    return if (lineOrder == order) this else copy(lineOrder = order)
}

/** 저장해 둔 순서를 적용한 이 계정의 회선 목록 */
fun UsageState.orderedLines(): List<UsageLine> = orderedLines(lines, lineOrder)

/** 이번에 받은 회선 목록에서 대표회선의 키. 대표회선이 없거나 가리킬 값이 없으면 null */
fun primaryLineKey(lines: List<UsageLine>): String? =
    lines.firstOrNull { it.primary }?.let(::lineKey)?.takeIf { it.isNotBlank() }

/**
 * 이번 조회가 따라가야 할 새 대표회선 (v1.4.2).
 *
 * 이전에 대표회선을 본 적이 있고([lastPrimaryKey] != null) 이번에 받은 대표회선이 그때와 다를 때만
 * 그 줄을 돌려준다. 통신사(마이알뜰폰)에서 대표회선을 바꾼 경우다.
 *
 * 처음 조회(마이그레이션, lastPrimaryKey == null)에는 null이다: 사용자가 보던 회선을 그대로 두고 키만 기록한다.
 * 이번 응답에 대표회선 표시가 없으면 그것도 null이다(알고 있던 키를 지우지 않는다).
 */
fun primaryFollowTarget(lastPrimaryKey: String?, lines: List<UsageLine>): UsageLine? {
    val now = primaryLineKey(lines) ?: return null
    if (lastPrimaryKey == null || lastPrimaryKey == now) return null
    return lines.firstOrNull { it.primary }
}

/** 저장해 둘 대표회선 키: 이번 응답에 대표회선이 없으면 알고 있던 값을 그대로 남긴다 */
fun nextPrimaryKey(lastPrimaryKey: String?, lines: List<UsageLine>): String? =
    primaryLineKey(lines) ?: lastPrimaryKey

/**
 * 회선 관리 화면(`circuitAthnList.do`)에서 읽은 실시간 대표번호로 회선 목록의 대표 표시를 바로잡는다 (v1.4.4).
 *
 * 마이페이지 홈의 대표번호 표시(`is-primary`)는 로그인 세션이 바뀔 때까지 옛 번호로 남아 있어서,
 * 통신사에서 대표번호를 바꿔도 앱이 그 사실을 놀쳤다(v1.4.2의 대표회선 따라가기가 실제로 동작하지 않았다).
 * 이 함수는 회선 관리 화면에서 읽은 번호와 같은 번호의 줄만 대표로 두고 나머지 줄의 표시를 끈다.
 *
 * - [primaryPhone]이 null이거나(읽지 못함) 목록에 그 번호가 없으면 받은 목록을 그대로 돌려준다.
 *   (목록을 요금제 정보로만 채워 번호가 없을 때 대표 표시를 모두 지우지 않는다)
 * - 이미 표시가 맞는 목록이면 같은 목록을 그대로 돌려준다 (쓸데없는 다시 그리기를 막는다)
 */
fun List<UsageLine>.withPrimaryPhone(primaryPhone: String?): List<UsageLine> {
    val key = normalizePhoneMasked(primaryPhone) ?: return this
    if (none { normalizePhoneMasked(it.phoneMasked) == key }) return this
    if (none { it.primary != (normalizePhoneMasked(it.phoneMasked) == key) }) return this
    return map { line ->
        val isPrimary = normalizePhoneMasked(line.phoneMasked) == key
        if (line.primary == isPrimary) line else line.copy(primary = isPrimary)
    }
}
