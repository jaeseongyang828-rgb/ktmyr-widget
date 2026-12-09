package io.github.jaeseongyang828.ktmyrwidget.data

/**
 * 위젯별 회선 지정 (v1.2.0).
 *
 * 홈 화면에 위젯을 여러 개 놓고 위젯마다 다른 회선(예: 핀다이렉트·쉐이크모바일·프리티)을 지정해
 * 동시에 각 회선의 사용량을 볼 수 있게 한다. 저장 방식은 두 가지다.
 *
 * - [UsageState.widgetLines]: appWidgetId → 그 위젯이 보여 줄 회선의 마스킹 번호
 * - [UsageState.lineSnapshots]: 마스킹 번호 → 그 회선의 마지막 사용량
 *
 * 번호를 키로 쓰는 이유: 회선 구분값(seq)은 로그인 세션마다 달라지지만(2026-12-05 확인) 마스킹 번호는
 * 같은 회선이면 그대로다. 저장·비교는 모두 [normalizePhoneMasked]로 공백을 뗀 값으로 한다.
 * 아래 함수들은 안드로이드에 의존하지 않으므로 단위 테스트로 그대로 확인한다.
 */

/** 마스킹 번호를 저장 키로 쓸 수 있게 정리한다(모든 공백 제거). 번호가 없으면 null */
fun normalizePhoneMasked(phone: String?): String? =
    phone?.filterNot { it.isWhitespace() }?.takeIf { it.isNotBlank() }

/** 이 위젯에 지정된 회선의 번호(키). null이면 앱에서 고른 회선을 따른다 */
fun UsageState.pinnedPhone(appWidgetId: Int?): String? =
    appWidgetId?.let { widgetLines[it] }?.let(::normalizePhoneMasked)

/** 그 회선으로 마지막에 받아 둔 사용량. 없으면 null */
fun UsageState.lineSnapshot(phone: String?): UsageSnapshot? {
    val key = normalizePhoneMasked(phone) ?: return null
    // 저장 키는 항상 정리한 값이지만, 예전 형식(공백이 남은 키)으로 저장된 값도 찾아 준다
    return lineSnapshots.entries.firstOrNull { normalizePhoneMasked(it.key) == key }?.value
}

/**
 * 이 위젯이 그릴 사용량.
 * 지정이 없으면 앱에서 고른 회선의 스냅샷, 지정이 있으면 그 회선의 스냅샷(아직 받은 값이 없으면 null).
 */
fun UsageState.snapshotForWidget(appWidgetId: Int?): UsageSnapshot? {
    val pinned = pinnedPhone(appWidgetId) ?: return snapshot
    // 앱에서 고른 회선과 같은 회선이면 따로 저장된 값이 없어도 바로 보여 준다
    if (normalizePhoneMasked(snapshot?.phoneMasked) == pinned) return snapshot
    return lineSnapshot(pinned)
}

/**
 * 홈 화면 위젯을 눌러 앱을 열었을 때, 그 위젯에 지정된 회선으로 앱 화면을 바로 바꾼다 (v1.2.2).
 *
 * 그 회선의 사용량을 이미 받아 두었으면 네트워크를 기다리지 않고 그 값으로 바꾼 새 상태를 돌려준다.
 * 받아 둔 값이 없으면(방금 지정했거나 아직 한 번도 받지 않음) null을 돌려준다: 호출한 쪽이 조회한다.
 *
 * 앱에서 고른 회선(selectedSeq)과 지금 보여 주는 값(snapshot)을 바꾼다. 받아 둔 값의 시각(fetchedAt)은
 * 그대로라, 화면에는 그 값이 언제 받아진 것인지도 함께 보인다.
 *
 * v1.2.3: 바꾸기 전에 보여 주던 회선의 값이 lineSnapshots에 없으면 거기에 남긴다. 그 회선을 지정한
 * 다른 위젯은 앱에서 고른 회선(snapshot)을 따르지 않고 lineSnapshots를 그리므로, 남기지 않으면 그 위젯이
 * 방금까지 보여 주던 값을 잃고 "새로고침하면 불러와요" 화면으로 바뀐다.
 */
fun UsageState.showingLine(phone: String?): UsageState? {
    val key = normalizePhoneMasked(phone) ?: return null
    // 지금 보여 주는 값이 그 회선 것이면 그것을 먼저 쓴다 (위젯이 그릴 값을 고르는 순서와 같다)
    val cached = snapshot?.takeIf { normalizePhoneMasked(it.phoneMasked) == key }
        ?: lineSnapshot(key)
        ?: return null
    // 회선 구분값이 비어 있는 줄(목록을 요금제 정보로만 채운 경우)로는 바꿀 수 없다
    val seq = lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == key }?.seq?.takeIf { it.isNotBlank() }
    // 바꾸기 전에 보여 주던 회선의 값. 같은 회선의 값이 이미 있으면 그대로 둔다
    val shown = snapshot
    val previous = shown?.phoneMasked?.let(::normalizePhoneMasked)?.takeIf { it != key }
    val kept = if (shown != null && previous != null && lineSnapshot(previous) == null) {
        lineSnapshots + (previous to shown)
    } else {
        lineSnapshots
    }
    return copy(selectedSeq = seq ?: selectedSeq, snapshot = cached, lineSnapshots = kept)
}

/**
 * 이 회선의 통신사(알뜰폰 사업자) 이름을 지금까지 알아 둔 값에서 찾는다 (v1.3.2, v1.4.5).
 * 한 번이라도 확인해 [UsageState.knownPartnerNames]에 쌓아 둔 이름 → 회선별 스냅숏 → 회선 목록 →
 * 앱에서 보는 스냅숏 순서로 본다. 사이트가 이번 응답에서 이름을 주지 않아도 마지막으로 안 이름을 쓴다.
 */
fun UsageState.knownPartnerName(phone: String?): String? {
    val key = normalizePhoneMasked(phone) ?: return null
    return listOfNotNull(
        knownPartnerNames.entries.firstOrNull { normalizePhoneMasked(it.key) == key }?.value,
        lineSnapshot(key)?.partnerName,
        lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == key }?.partnerName,
        snapshot?.takeIf { normalizePhoneMasked(it.phoneMasked) == key }?.partnerName,
    ).firstOrNull { it.isNotBlank() }
}

/** 이 위젯에 사용자가 직접 적어 둔 표시 이름. 없거나 비어 있으면 null (v1.4.5) */
fun UsageState.widgetCustomName(appWidgetId: Int?): String? =
    appWidgetId?.let { widgetCustomNames[it] }?.trim()?.takeIf { it.isNotBlank() }

/**
 * 확인된 통신사 이름을 [UsageState.knownPartnerNames]에 쌓는다 (v1.4.5).
 * 번호가 없거나 이름이 빈 값은 무시하고, 이미 안 이름도 이번 값으로 갱신한다(통신사를 바꿨을 수 있으므로).
 */
fun UsageState.withKnownPartnerNames(names: Map<String, String?>): UsageState {
    val added = names.mapNotNull { (phone, name) ->
        val key = normalizePhoneMasked(phone) ?: return@mapNotNull null
        val value = name?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        key to value
    }.toMap()
    if (added.isEmpty()) return this
    return copy(knownPartnerNames = knownPartnerNames + added)
}

/** 회선 목록과 이번에 받은 사용량들에 들어 있는 통신사 이름을 모두 [knownPartnerNames]에 쌓는다 (v1.4.5) */
fun UsageState.withKnownPartnerNamesFrom(
    lines: List<UsageLine>,
    snapshots: List<UsageSnapshot> = emptyList(),
): UsageState = withKnownPartnerNames(
    lines.mapNotNull { line -> line.phoneMasked?.let { it to line.partnerName } }.toMap() +
        snapshots.mapNotNull { snapshot -> snapshot.phoneMasked?.let { it to snapshot.partnerName } }.toMap(),
)

/**
 * 새로 받은 사용량의 통신사 이름이 비어 있으면 이전에 알고 있던 이름을 그대로 쓴다 (v1.3.2).
 *
 * 사이트가 마이페이지 카드의 사업자 로고를 JS로만 그려서 응답의 alt 글자가 비는 경우가 있는데,
 * 그 값을 그대로 저장하면 위젯 제목이 "핀다이렉트"에서 요금제 이름("L.POINT 스마트")으로 바뀐다.
 */
fun UsageSnapshot.keepingPartnerName(previous: String?): UsageSnapshot =
    if (!partnerName.isNullOrBlank() || previous.isNullOrBlank()) this else copy(partnerName = previous)

/**
 * 새로 읽은 회선 목록에서 통신사 이름이 비어 있는 회선은 이전 목록에서 같은 회선의 이름을 채운다 (v1.3.2).
 * 같은 회선은 마스킹 번호로 찾고, 번호를 모르는 줄은 seq로 찾는다.
 */
fun List<UsageLine>.keepingPartnerNames(previous: List<UsageLine>): List<UsageLine> = map { line ->
    if (!line.partnerName.isNullOrBlank()) return@map line
    val key = normalizePhoneMasked(line.phoneMasked)
    val before = previous.firstOrNull { key != null && normalizePhoneMasked(it.phoneMasked) == key }
        ?: previous.firstOrNull { line.seq.isNotBlank() && it.seq == line.seq }
    val name = before?.partnerName?.takeIf { it.isNotBlank() } ?: return@map line
    line.copy(partnerName = name)
}

/**
 * 위젯 왼쪽 위에 쓸 회선 이름 (v1.4.5에서 순서 보완).
 * 사용자가 직접 적은 이름 → 회선별 스냅숏의 통신사 → 회선 목록의 통신사 → 한 번이라도 확인한 통신사 →
 * 요금제 → 번호 순서다. 사이트 응답에 통신사가 비어 와도 마지막으로 안 이름을 계속 쓴다.
 */
fun UsageState.lineName(phone: String?, appWidgetId: Int? = null): String? {
    val key = normalizePhoneMasked(phone) ?: return null
    val snapshot = lineSnapshot(key)
    val line = lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == key }
    return listOfNotNull(
        widgetCustomName(appWidgetId),
        snapshot?.partnerName,
        line?.partnerName,
        knownPartnerName(key),
        snapshot?.planName,
        line?.planName,
        snapshot?.phoneMasked ?: line?.phoneMasked ?: key,
    ).firstOrNull { it.isNotBlank() }
}

/** 위젯에 지정된 회선의 이름과 번호. 지정이 없으면 null (앱에서 고른 회선을 따르는 위젯) */
data class WidgetLineInfo(val name: String, val detail: String?)

fun UsageState.widgetLineInfo(appWidgetId: Int?): WidgetLineInfo? {
    val pinned = pinnedPhone(appWidgetId) ?: return null
    val name = lineName(pinned, appWidgetId) ?: pinned
    val snapshot = lineSnapshot(pinned) ?: snapshot?.takeIf { normalizePhoneMasked(it.phoneMasked) == pinned }
    val line = lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) == pinned }
    val phone = snapshot?.phoneMasked ?: line?.phoneMasked ?: pinned
    return WidgetLineInfo(name = name, detail = phone.takeIf { it.isNotBlank() && it != name })
}

/**
 * 이 위젯의 ↻ 를 눌렀을 때 함께 새로고침할 회선들 (v1.3.0).
 *
 * - 위젯 설정 화면에서 체크한 회선들이 있으면 그 집합
 * - 체크한 값이 없으면 위젯이 표시하는 회선 하나
 * - 표시 회선도 없으면 null: 앱에서 고른 회선까지 포함해 전체를 새로고침한다
 *
 * 돌려주는 값은 모두 [normalizePhoneMasked]로 정리한 번호다.
 */
fun UsageState.refreshTargetsForWidget(appWidgetId: Int?): Set<String>? {
    val configured = appWidgetId
        ?.let { widgetRefreshLines[it] }
        .orEmpty()
        .mapNotNull(::normalizePhoneMasked)
        .toSet()
    if (configured.isNotEmpty()) return configured
    val pinned = pinnedPhone(appWidgetId) ?: return null
    return setOf(pinned)
}

/**
 * 이 위젯이 지금 "갱신 중"을 보여 줄지 (v1.3.0).
 *
 * 새로고침이 실제로 돌고 있을 때만, 그리고 [UsageState.refreshingLines]가 비어 있지 않으면
 * 이 위젯이 표시하는 회선이 그 안에 있을 때만 참이다. A 회선만 새로고침할 때 B 회선 위젯에
 * "갱신 중…"이 뜨지 않게 하려는 것이다.
 */
fun UsageState.isWidgetRefreshing(appWidgetId: Int?, now: Long): Boolean {
    if (!RefreshPolicy.isRefreshing(refreshingSince, now)) return false
    if (refreshingLines.isEmpty()) return true
    val pinned = pinnedPhone(appWidgetId) ?: return false
    return refreshingLines.any { normalizePhoneMasked(it) == pinned }
}

/** 앱 화면이 지금 보여 주는 회선의 번호. 고른 회선(seq)을 먼저 찾고, 없으면 스냅샷의 번호 */
fun UsageState.displayedPhone(): String? =
    normalizePhoneMasked(lines.firstOrNull { it.seq == selectedSeq && it.seq.isNotBlank() }?.phoneMasked)
        ?: normalizePhoneMasked(snapshot?.phoneMasked)

/**
 * 위젯의 ↻ 로 받은 회선 값들을 [lineSnapshots]에 남긴다 (v1.3.0).
 * 앱에서 보던 회선이 받은 값 안에 있으면 그 화면의 값(snapshot)도 함께 바꾸고 성공 상태로 둔다.
 * 사이트가 다른 회선을 보여 준 값(키와 번호가 다른 값)은 저장하지 않는다.
 */
fun UsageState.withRefreshedLines(refreshed: Map<String, UsageSnapshot>): UsageState {
    val values = refreshed.mapNotNull { (phone, snapshot) ->
        val key = normalizePhoneMasked(phone)
            ?.takeIf { it == normalizePhoneMasked(snapshot.phoneMasked) }
            ?: return@mapNotNull null
        // 이번 응답에 통신사 이름이 비어 있으면 알고 있던 이름을 남긴다 (v1.3.2)
        key to snapshot.keepingPartnerName(knownPartnerName(key))
    }.toMap()
    if (values.isEmpty()) return this
    // 이번에 확인된 이름은 따로 쌓아 둔다 (v1.4.5): 다음 응답이 이름을 주지 않아도 위젯 제목이 바뀌지 않는다
    val updated = withKnownPartnerNamesFrom(emptyList(), values.values.toList())
        .copy(lineSnapshots = lineSnapshots + values)
    val shown = displayedPhone()
    return if (shown != null && values.containsKey(shown)) {
        updated.copy(snapshot = values.getValue(shown), status = SyncStatus.OK, errorMessage = null)
    } else {
        updated
    }
}

/** 위젯 회선 선택에서 고를 수 있는 회선: 번호를 알아야 그 회선을 지정해 조회할 수 있다 */
fun pinnableLines(state: UsageState): List<UsageLine> =
    state.lines.filter { normalizePhoneMasked(it.phoneMasked) != null }

/**
 * 위젯을 처음 놓을 때 회선 선택 화면이 미리 골라 둘 회선 (v1.2.3).
 *
 * 예전에는 지정이 없으면 "앱에서 고른 회선 따라가기"가 골라져 있어서, 그 위젯이나 v1.1.x 위젯이
 * 다른 위젯을 눌러 앱 회선이 바뀌면 같이 바뀌었다. 이제는 위젯마다 처음부터 회선을 지정해
 * 위젯을 누르는 동작이 다른 위젯에 번지지 않게 한다.
 *
 * - 이미 지정한 위젯: 그 회선 (아직 회선 목록에 있을 때)
 * - 지정이 없거나 그 회선이 목록에서 사라졌으면: 아직 다른 위젯에 지정되지 않은 첫 회선
 *   (모든 회선을 다른 위젯이 쓰고 있으면 첫 회선)
 * - 고를 회선이 없으면(로그인 전) null: "앱에서 고른 회선 따라가기"
 */
fun UsageState.defaultWidgetLine(appWidgetId: Int?): String? {
    val lines = pinnableLines(this)
    if (lines.isEmpty()) return null
    val pinned = pinnedPhone(appWidgetId)
    if (pinned != null && lines.any { normalizePhoneMasked(it.phoneMasked) == pinned }) return pinned
    // 다른 위젯이 이미 쓰고 있는 회선은 피한다 (위젯마다 다른 회선을 보여 주려는 것이므로)
    val taken = widgetLines
        .filterKeys { it != appWidgetId }
        .values
        .mapNotNull(::normalizePhoneMasked)
        .toSet()
    val pick = lines.firstOrNull { normalizePhoneMasked(it.phoneMasked) !in taken } ?: lines.first()
    return normalizePhoneMasked(pick.phoneMasked)
}

/**
 * 이 위젯 카드 배경의 불투명도 0..100 (v1.4.0). 지정이 없으면 100(불투명).
 * 저장값이 범위를 벗어나 있어도(예전·잘못된 값) 0..100으로 다듬어 그린다.
 */
fun UsageState.opacityForWidget(appWidgetId: Int?): Int =
    appWidgetId?.let { widgetOpacities[it] }?.coerceIn(0, 100) ?: 100

/** 회선 선택 줄의 제목: 통신사 → 요금제 → 번호 */
fun UsageLine.displayName(): String =
    listOfNotNull(
        partnerName?.takeIf { it.isNotBlank() },
        planName?.takeIf { it.isNotBlank() },
        phoneMasked?.takeIf { it.isNotBlank() },
    ).firstOrNull() ?: "회선"

/** 회선 선택 줄의 아래 작은 줄: "요금제 · 번호" (제목과 같은 값은 뺀다) */
fun UsageLine.displayDetail(): String {
    val title = displayName()
    return listOfNotNull(
        planName?.takeIf { it.isNotBlank() && it != title },
        phoneMasked?.takeIf { it.isNotBlank() && it != title },
        "대표번호".takeIf { primary },
        "회선 인증 필요".takeIf { !authenticated },
    ).joinToString(" · ")
}
