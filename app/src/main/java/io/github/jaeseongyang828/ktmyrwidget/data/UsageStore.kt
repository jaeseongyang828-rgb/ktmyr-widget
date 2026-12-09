package io.github.jaeseongyang828.ktmyrwidget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.io.IOException

enum class SyncStatus {
    /** 아직 한 번도 조회하지 않음 */
    NEVER,
    OK,
    NEED_LOGIN,
    ERROR,
}

/** 앱 화면과 위젯이 함께 보는 상태. 마지막 성공 스냅샷과 마지막 시도 결과를 같이 들고 있다. */
@Serializable
data class UsageState(
    val snapshot: UsageSnapshot? = null,
    val status: SyncStatus = SyncStatus.NEVER,
    val errorMessage: String? = null,
    /** 직접 누른 새로고침이 진행 중이면 그 시작 시각 (위젯의 "갱신 중" 표시) */
    val refreshingSince: Long? = null,
    /** 마지막으로 새로고침을 직접 누른 시각 (3초 제한, RefreshPolicy) */
    val lastRequestedAt: Long? = null,
    /** 이 계정의 회선 목록. 마지막 조회 때 서버가 준 그대로다 */
    val lines: List<UsageLine> = emptyList(),
    /** 사용자가 고른 회선의 seq. 없거나 목록에서 사라졌으면 첫 번째 회선을 본다 */
    val selectedSeq: String? = null,
    /**
     * 이전 조회 때 대표회선(통신사가 정한 대표번호)의 키 (v1.4.2). 키는 [lineKey]와 같다.
     * 통신사에서 대표회선을 바꾸면 이 값과 달라지므로, 사용자가 회선을 직접 고르지 않은 새로고침에서는
     * 새 대표회선으로 따라간다([primaryFollowTarget]). 이 필드가 없던 버전의 저장값은 null로 읽힌다
     */
    val lastPrimaryKey: String? = null,
    /**
     * 사용자가 정한 회선 목록의 순서 (v1.4.2). [lineKey] 목록이며, 여기에 없는 회선은 원래 순서대로 뒤에 붙는다
     * ([orderedLines]). 비어 있으면 서버가 준 순서 그대로 보여 준다
     */
    val lineOrder: List<String> = emptyList(),
    /**
     * 회선별로 마지막에 받은 사용량 (v1.2.0). 키는 마스킹 전화번호를 공백 없이 정리한 값이다
     * (normalizePhoneMasked). 홈 화면의 위젯마다 다른 회선을 지정해 동시에 보여 주려면,
     * 앱에서 고른 회선(snapshot) 말고도 다른 회선들의 사용량을 따로 들고 있어야 한다
     */
    val lineSnapshots: Map<String, UsageSnapshot> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 지정한 회선의 마스킹 번호 (v1.2.0).
     * 값이 없으면 그 위젯은 앱에서 고른 회선(snapshot)을 따르고, 있으면 lineSnapshots에서 그 회선 값을 그린다
     */
    val widgetLines: Map<Int, String> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 그 위젯의 ↻ 를 눌렀을 때 함께 새로고침할 회선들의 마스킹 번호 (v1.3.0).
     * 비어 있거나 없으면 그 위젯이 표시하는 회선 하나만, 표시 회선도 없으면 전체를 새로고침한다
     * ([refreshTargetsForWidget])
     */
    val widgetRefreshLines: Map<Int, Set<String>> = emptyMap(),
    /**
     * 지금 "갱신 중"을 표시할 회선 키 (v1.3.0). 위젯의 ↻ 로 일부 회선만 새로고침할 때, 그 회선을
     * 보여 주지 않는 다른 위젯까지 "갱신 중…"으로 바뀌지 않게 하려고 둔다. 비어 있으면 기존처럼 전체 표시
     */
    val refreshingLines: Set<String> = emptySet(),
    /**
     * 위젯(appWidgetId)마다 고른 막대·강조 색 (v1.4.0). 값이 없으면 앱에서 고른 색(settings.themeColor)을 따른다.
     * 색 이름으로 저장하므로 나중에 색 목록이 바뀌어도 예전 값은 기본색으로 돌아갈 뿐 저장값이 깨지지 않는다
     */
    val widgetColors: Map<Int, ThemeColor> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 지정한 배경 불투명도 0..100 (v1.4.0). 값이 없으면 100(불투명).
     * 위젯 카드의 바탕색(RGB)은 그대로 두고 alpha만 바꿔, 홈 화면 배경이 비쳐 보이게 한다
     */
    val widgetOpacities: Map<Int, Int> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 직접 고른 색의 ARGB (v1.4.1). 값이 있으면 밝은·어두운 화면 모두 이 색으로 그린다.
     * 값이 없으면 예전 위젯별 12색([widgetColors]) → 앱에서 고른 색(settings.customColorArgb) → 앱 테마 색 순으로 따른다
     * ([widgetAccent])
     */
    val widgetCustomColors: Map<Int, Int> = emptyMap(),
    /**
     * 지금까지 한 번이라도 확인한 통신사 이름 (v1.4.5). 키는 마스킹 번호를 공백 없이 정리한 값([normalizePhoneMasked]).
     * 사이트 응답에 사업자 로고가 없어 이름이 비어 오더라도 위젯 제목은 이 값을 계속 기억해 쓴다.
     * 회선 목록에서 사라진 회선은 정리하지 않고, 로그아웃할 때만 비운다 (위젯이 보여 주던 이름을 잃지 않게)
     */
    val knownPartnerNames: Map<String, String> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 사용자가 직접 적은 표시 이름 (v1.4.5). 값이 있으면 자동으로 알아낸 통신사 이름보다
     * 우선해 위젯 왼쪽 위에 그 이름을 쓴다. 위젯을 지우거나 로그아웃하면 함께 지운다
     */
    val widgetCustomNames: Map<Int, String> = emptyMap(),
) {
    /** 지금 사용량을 보여 주는 회선 (고른 회선이 없으면 첫 번째) */
    val activeLine: UsageLine? get() = pickLine(lines.map { LineItem(it, false) }, selectedSeq)?.line
}

// 파일 하나당 DataStore 인스턴스는 프로세스에 하나만 있어야 한다. 최상위 위임 프로퍼티로 만드는 게 표준 방식이다.
private val Context.usageDataStore: DataStore<Preferences> by preferencesDataStore(name = "usage")

/** 사용량 상태를 DataStore에 JSON 한 덩어리로 저장한다. */
class UsageStore(context: Context) {

    private val dataStore = context.applicationContext.usageDataStore

    /** 값이 바뀔 때마다 새 상태를 내보내는 스트림. 구독하는 화면·위젯이 자동으로 다시 그려진다. */
    val state: Flow<UsageState> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> decode(prefs[KEY]) }

    suspend fun update(transform: (UsageState) -> UsageState) {
        dataStore.edit { prefs ->
            prefs[KEY] = UsageStateJson.encode(transform(decode(prefs[KEY])))
        }
    }

    /**
     * 회선 목록에서 끌어 바꾼 순서만 저장한다 (v1.4.3). 설정 화면·위젯 설정 화면이 같이 쓴다.
     * 사용량 값은 그대로라 다시 조회하지 않고, 저장되면 세 화면이 모두 새 순서로 다시 그려진다
     */
    suspend fun reorderLines(keys: List<String>) {
        if (lineOrderKeys(keys) == null) return
        update { state -> state.withLineOrder(keys) }
    }

    // 저장된 JSON이 깨졌거나 형식이 바뀌었으면 처음 상태로 시작한다
    private fun decode(json: String?): UsageState =
        json?.let { runCatching { UsageStateJson.decode(it) }.getOrNull() } ?: UsageState()

    private companion object {
        val KEY = stringPreferencesKey("usage_state")
    }
}

/** 저장 형식 변환. 안드로이드에 의존하지 않게 분리해서 단위 테스트한다. */
object UsageStateJson {
    fun encode(state: UsageState): String = KtmyrJson.encodeToString(UsageState.serializer(), state)
    fun decode(json: String): UsageState = KtmyrJson.decodeFromString(UsageState.serializer(), json)
}
