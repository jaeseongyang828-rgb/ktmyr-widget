package io.github.jaeseongyang828.ktmyrwidget.data

import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrApi
import io.github.jaeseongyang828.ktmyrwidget.data.api.KtmyrException
import io.github.jaeseongyang828.ktmyrwidget.data.api.WebViewPageData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** 한 번 조회한 결과: 지금 보고 있는 회선의 사용량과, 고를 수 있는 전체 회선 목록 */
data class UsageFetch(
    val snapshot: UsageSnapshot,
    /** 이 계정의 모든 회선. 화면의 회선 선택 목록에 쓴다 */
    val lines: List<UsageLine>,
    /** 이 사용량을 가져온 회선의 seq. 다음 조회부터 이 회선을 먼저 본다 */
    val seq: String,
    /**
     * 회선을 바꾸지 못했을 때 안내 끝에 붙일 진단 표시. 어느 화면에서 몇 줄 중 몇 줄에 회선 구분값이 있었는지
     * (`m:1/5, d:-, c:-, p:-`). 다음에 또 실패하면 어느 응답이 원인이었는지 한 번에 알 수 있게 한다 (v1.1.1)
     */
    val lineDiagnostics: String = "",
)

/**
 * 회선 목록을 어느 화면에서 받았고 그중 몇 줄에 회선 구분값(seq)이 있었는지 세는 진단용 값.
 * m = 마이페이지 홈(모바일 화면), d = 같은 화면을 데스크톱 헤더로, c = "내 회선 정보" 화면,
 * w = 실제 화면을 그리는 WebView의 DOM, p = 회선별 요금제 JSON.
 * 부르지 않은 화면은 "-", 불렀는데 읽지 못한 화면은 "x"다.
 */
private class LineSourceStats {
    var main: String? = null
    var desktop: String? = null
    var cont: String? = null
    var web: String? = null
    var product: String? = null

    fun format(): String =
        "m:${main ?: NOT_TRIED}, d:${desktop ?: NOT_TRIED}, c:${cont ?: NOT_TRIED}, " +
            "w:${web ?: NOT_TRIED}, p:${product ?: NOT_TRIED}"

    companion object {
        const val NOT_TRIED = "-"
        const val UNREADABLE = "x"

        /** 목록의 줄 수 중 회선 구분값이 있는 줄 수 (예: 1/5) */
        fun count(items: List<LineItem>): String = "${items.count { it.line.seq.isNotBlank() }}/${items.size}"
    }
}

/** 회선을 바꾼 뒤 다시 연 마이페이지 홈: 회선 목록과 그 화면 HTML(카드의 사업자 로고를 다시 읽기 위해) */
private class ReloadedPage(val items: List<LineItem>, val html: String)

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
 * 1) 마이페이지 홈 HTML → 회선 목록 (회선 구분값이 비어 있으면 WebView DOM → 데스크톱 헤더로 한 번 더,
 *    그래도 모르면 "내 회선 정보" 화면, 목록 자체가 없으면 회선별 요금제 JSON)
 * 2) 고른 회선이 지금 세션의 회선이 아니면 회선 변경 (curcuitChange.json)
 * 3) 사용량 조각 HTML → 사용량
 *
 * v1.0.8: 회선 목록을 끝내 찾지 못해도 조회를 멈추지 않는다. 사용량 조각(getUsed.thym)은 회선 목록과
 * 상관없이 지금 세션의 회선 기준으로 내려오므로, 목록이 비면 그 값부터 보여 준다 (v1.0.7의 폰에서는
 * 로그인은 됐는데 홈 화면에 회선 목록 마크업만 없어서 "회선 목록 없음"으로 막혔다).
 *
 * v1.0.9: 모바일 화면 응답의 회선 목록에는 회선 구분값(seq)이 비어 있는 경우가 있다. 그 값으로는
 * 회선을 바꿀 수 없어서(무엇을 보낼지 모른다) 다른 회선을 눌러도 그대로였다. 지금은 데스크톱 헤더로
 * 같은 마이페이지 홈을 한 번 더 받아 seq·번호·요금제가 모두 있는 회선 목록을 먼저 쓰려고 한다.
 *
 * v1.1.0: 회선을 바꾼 뒤에는 사이트처럼 마이페이지 홈을 한 번 다시 열고(getUsed.thym보다 먼저),
 * 그 화면에서 바뀐 회선이 실제로 세션의 회선이 되었는지 확인한 뒤 사용량을 읽는다.
 *
 * v1.1.1: 2026년 리뉴얼 뒤 모든 페이지 헤더에는 회선 구분값(seq)이 없다. 파서가 그 헤더 줄을 하나라도
 * 찾으면 돌아가 버려서 "내 회선 정보" 화면 본문의 회선 목록까지 읽지 못했고, 다른 회선을 눌러도
 * "회선 정보를 읽지 못해…"로 끝났다. 지금은 본문에서 얻은 seq를 헤더 줄에 채우고, 두 목록을 합쳐
 * 번호·요금제·대표번호 표시를 잃지 않는다. 그래도 실패하면 어느 화면에서 몇 줄 중 몇 줄에 seq가
 * 있었는지(`m:1/5, d:-, c:-, p:-`)를 안내에 붙여 다음에 원인을 바로 볼 수 있게 한다.
 *
 * v1.1.2: 실기기에서 OkHttp로 받은 m·d·c 세 응답 모두 `.my-menu-line-option` 줄은 있는데
 * `changeCircuit(...)`의 seq가 없었다(m:0/5, d:0/5, c:0/5). 반면 같은 세션의 실제 브라우저 DOM에는
 * `onclick="changeCircuit('0'~'4', 'Y')"`가 있었다. 그래서 OkHttp 응답에서 seq를 하나도 못 찾으면
 * 로그인과 같은 쿠키를 쓰는 오프스크린 WebView로 마이페이지를 열어 DOM에서 회선 목록을 읽는다
 * (`readLinesFromWebView`, 앱에서는 WebViewLineReader). 이 경로는 오늘 세션의 실제 마크업을 그대로 보므로
 * 사이트가 헤더를 JS로 그려도 읽을 수 있다.
 *
 * 회선별 요금제 JSON의 `seq`는 상품 ID(예: 585210)라서 회선 전환에 쓰지 않는다 (v1.1.2).
 * 요금제 이름만 회선 목록을 채우는 데 쓴다.
 *
 * v1.1.5: OkHttp 원시 HTML에는 JS가 그리기 전이라 지금 회선 카드의 사업자 로고(`.my-menu-plan-info`)가
 * 빠져 있다. 그래서 WebView에서 회선 목록을 읽을 때 지금 회선의 통신사 이름도 함께 받고, 회선을 바꾼 뒤
 * 새 화면에서 이름을 못 읽으면 WebView로 새 회선의 이름을 한 번 더 확인한다.
 *
 * v1.2.1: 위젯에 지정한 나머지 회선들은 회선 목록을 다시 읽을 필요가 없다. 첫 조회에서 받은 `lines`에
 * seq·번호·요금제가 있으므로 [fetchUsageFast]가 회선 변경과 사용량 두 요청만 보낸다 (WebView를 열지 않는다).
 *
 * @param readPageFromWebView 마이페이지 DOM에서 회선 목록과 지금 회선의 통신사 이름을 읽는 선택적 경로.
 *   단위 테스트처럼 안드로이드 WebView를 쓸 수 없는 곳에서는 null로 두고, null이면 이 경로를 부르지 않는다
 *   (진단 표시에도 `w:-`로 남는다).
 */
class UsageRepository(
    private val api: KtmyrApi,
    private val readPageFromWebView: (suspend () -> WebViewPageData)? = null,
) {

    /**
     * @param selectedSeq 화면에서 고른(또는 지난번에 보던) 회선의 seq
     * @param selectedPhone 같은 회선의 마스킹 번호. seq는 로그인 세션이 바뀌면 같은 번호라도 값이 달라지므로
     *   (2026-12-05 확인: 010-23**-*933이 어떤 세션은 4, 어떤 세션은 0), 번호를 알면 번호로 먼저 찾는다 (v1.1.2)
     * @param livePrimary 대표번호를 회선 관리 화면(`circuitAthnList.do`)에서 실시간으로 읽어 회선 목록의
     *   대표 표시를 바로잡을지 (v1.4.4). 마이페이지 홈의 `is-primary`는 세션이 바뀔 때까지 옛 번호로 남아 있다.
     *   위젯 회선만 받는 빠른 조회 등 대표 표시가 필요 없는 곳은 끔다(기본값)
     */
    suspend fun fetchUsage(
        selectedSeq: String? = null,
        selectedPhone: String? = null,
        livePrimary: Boolean = false,
    ): UsageFetch {
        // 회선을 바꾸지 못했을 때 화면에 붙일 진단 (어느 화면에서 몇 줄 중 몇 줄에 seq가 있었는지)
        val sources = LineSourceStats()
        // 한 번 조회 안에서 회선별 요금제 JSON은 한 번만 부른다
        var products: List<LineItem>? = null
        suspend fun productLines(): List<LineItem> {
            products?.let { return it }
            val loaded = circuitProductItems()
            sources.product = LineSourceStats.count(loaded)
            products = loaded
            return loaded
        }

        val mainHtml = api.mainPage()
        var items = KtmyrParser.parseLines(mainHtml)
        sources.main = LineSourceStats.count(items)
        // v1.1.4: 홈의 "지금 회선" 카드에 그린 사업자 로고에서 통신사 이름을 읽는다 (위젯·앱의 "마이알뜰폰" 자리)
        val mainPartnerName = KtmyrParser.parseCurrentPartnerName(mainHtml)
        // "내 회선 정보" 화면은 회선마다 사업자 로고를 그린다. 회선 구분값을 찾으려고 이미 읽었으면 다시 부르지 않는다
        var lineListHtml: String? = null
        // v1.1.2: OkHttp 응답에 회선 구분값(seq)이 하나도 없으면, 실제 화면을 그리는 WebView의 DOM에서 읽는다.
        // 실기기에서 m·d·c 세 응답 모두 seq가 없었고(2026년 리뉴얼), 브라우저 DOM에만 changeCircuit 호출이 있었다.
        // 데스크톱·내 회선 정보 요청보다 먼저 부르는 이유: 그 두 응답도 seq를 주지 않는 것이 확인됐고,
        // WebView는 페이지가 다 그려질 때까지 몇 초가 걸려서, 뒤에 두면 조회 전체 제한(25초)에 걸리기 쉽다.
        var webPartnerName: String? = null
        if (items.none { it.line.seq.isNotBlank() } && readPageFromWebView != null) {
            var webFailed = false
            val webPage = try {
                readPageFromWebView.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                webFailed = true
                WebViewPageData()
            }
            val webItems = webPage.lines
            // v1.1.5: OkHttp 응답에 없는 지금 회선 카드의 사업자 로고를 DOM에서 읽어 온 이름
            webPartnerName = webPage.currentPartnerName?.takeIf { it.isNotBlank() }
            sources.web = if (webFailed) LineSourceStats.UNREADABLE else LineSourceStats.count(webItems)
            // DOM 줄에는 번호와 seq가, 헤더 줄에는 요금제·대표번호 표시가 있다. 번호로 합쳐 둘 다 남긴다
            if (webItems.any { it.line.seq.isNotBlank() }) {
                items = if (items.isEmpty()) webItems else KtmyrParser.mergeLines(items, webItems)
            }
        }
        // 그래도 회선 구분값을 모르면, 같은 주소를 데스크톱 헤더로 한 번 더 부른다 (v1.0.9)
        if (items.none { it.line.seq.isNotBlank() }) {
            val desktopHtml = desktopMainPageOrNull()
            if (desktopHtml == null) {
                sources.desktop = LineSourceStats.UNREADABLE
            } else {
                val desktopItems = KtmyrParser.parseLines(desktopHtml)
                sources.desktop = LineSourceStats.count(desktopItems)
                // 모바일 목록이 비었으면 데스크톱 목록을 그대로 쓰고, 모바일 목록이 있었어도
                // 데스크톱 목록에 회선 구분값이 있으면 그쪽이 회선을 고를 수 있어 더 낫다
                if (desktopItems.isNotEmpty() && (items.isEmpty() || desktopItems.any { it.line.seq.isNotBlank() })) {
                    items = desktopItems
                }
            }
        }
        // 그래도 회선 구분값을 모르면 "내 회선 정보" 화면도 본다.
        // v1.0.8은 회선 목록이 아예 비었을 때만 이 화면을 봐서, 줄은 있는데 seq가 빈 경우에는 건너뛰었다
        if (items.none { it.line.seq.isNotBlank() }) {
            val lineListPage = lineListPageOrNull()
            lineListHtml = lineListPage
            if (lineListPage == null) {
                sources.cont = LineSourceStats.UNREADABLE
            } else {
                val lineListItems = KtmyrParser.parseLines(lineListHtml)
                sources.cont = LineSourceStats.count(lineListItems)
                // v1.1.1: 본문의 changeCircuit 호출까지 읽으므로 헤더 줄에 seq가 없어도 이 화면에서 seq를 얻는다.
                // 그 목록으로 그대로 바꾸면 헤더에만 있던 대표번호 표시가 사라지므로, 두 목록을 합쳐 쓴다
                if (lineListItems.isNotEmpty() && (items.isEmpty() || lineListItems.any { it.line.seq.isNotBlank() })) {
                    items = KtmyrParser.mergeLines(items, lineListItems)
                }
            }
        }
        if (items.isEmpty()) {
            // 마지막 대체 경로: 회선별 요금제 JSON. 번호도 seq도 없어 회선을 바꿀 수는 없지만,
            // 요금제 이름으로 목록을 그려 주고 사용량은 지금 세션의 회선 기준으로 보여 준다.
            // (이 응답의 `seq`는 상품 ID라서 회선 전환 인덱스로 쓰면 안 된다 — v1.1.2)
            items = productLines()
        }

        // 지금 세션의 회선을 사이트가 알려 줬는지 (is-selected). 모르면 회선을 바꾸지 않고 세션 그대로 본다
        val siteKnowsSelection = items.any { it.selected }
        // 비어 있는 seq는 "고른 회선"이 아니라 회선 구분값을 몰라 적어 둔 값이다 (v1.0.8의 회선 변경 실패 원인)
        val requested = selectedSeq?.takeIf { it.isNotBlank() }
        // seq는 세션마다 달라질 수 있어, 번호를 알면 같은 번호의 줄을 먼저 찾는다 (잘못된 회선으로 바꾸는 것을 막는다)
        val requestedByNumber = selectedPhone?.takeIf { it.isNotBlank() }?.let { phone ->
            items.firstOrNull { it.line.phoneMasked == phone && it.line.authenticated }
        }
        var chosen = requestedByNumber
            ?: requested?.let { seq -> items.firstOrNull { it.line.seq == seq && it.line.authenticated } }
            ?: if (siteKnowsSelection) {
                items.firstOrNull { it.selected && it.line.authenticated } ?: items.firstOrNull { it.line.authenticated }
            } else {
                null
            }

        // 고른 회선이 지금 세션의 회선이 아니면 회선을 바꾸고, 사이트처럼 마이페이지를 한 번 다시 연다.
        //
        // v1.1.0: 사이트의 changeCircuit()은 회선 변경 응답을 받은 뒤 alert 뒤에 location.reload()를 부른다.
        // 이 화면 요청이 세션의 회선 정보를 새 회선으로 맞춰 주는 것으로 보여서(그 뒤 getUsed.thym이 새 회선
        // 사용량을 준다), 앱도 회선 변경 성공 직후 사용량 조각을 읽기 전에 마이페이지 홈을 다시 연다.
        // v1.0.9까지는 이 새로고침 없이 바로 사용량을 읽어서, 회선을 바꿔도 대표번호 사용량이 그대로 보였다.
        val switching = chosen?.takeIf { !it.selected && it.line.seq.isNotBlank() }
        // 지금 세션의 회선 카드에서 읽은 사업자 이름. 회선을 바꾸면 새로 연 화면에서 다시 읽는다
        var currentPartnerName = mainPartnerName ?: webPartnerName
        if (switching != null) {
            var switched = true
            try {
                api.selectCircuit(switching.line.seq)
            } catch (e: KtmyrException.Server) {
                // 회선이 하나뿐인 계정은 이미 그 회선을 보고 있어 사이트가 "바꿀 회선 없음"으로 답할 수 있다.
                // 여기서 멈추면 사용량을 아예 볼 수 없으므로, 실제 값은 getUsed가 정하게 그대로 넘어간다
                if (items.count { it.line.authenticated } > 1) throw e
                switched = false
            }
            if (switched) {
                // 다시 연 화면에서 바뀐 회선이 실제로 세션의 회선이 되었는지 확인한다.
                // 사이트가 계속 다른 회선(대표번호)을 보여 주면 그 사용량을 바꾼 회선 것으로 잘못 보여 주지 않고 이유를 남긴다
                val reloaded = reloadAfterCircuitChange()
                if (reloaded != null) {
                    items = keepKnownLineDetails(items, reloaded.items)
                    chosen = confirmSwitchedLine(items, switching)
                    // 카드의 사업자 이름도 새 회선 것이라야 해서 다시 읽는다 (못 읽었으면 예전 회선 이름을 쓰지 않는다)
                    currentPartnerName = KtmyrParser.parseCurrentPartnerName(reloaded.html)
                } else {
                    currentPartnerName = null
                }
            }
            // 새로 연 화면의 HTML에도 로고가 없으면(JS가 그리는 화면) 실제 DOM에서 새 회선의 이름을 확인한다.
            // 늦어져도 이미 얻은 사용량을 버리지 않도록 짧게 끊는다 (v1.1.5)
            if (currentPartnerName == null) currentPartnerName = webViewPartnerName()
        }

        // 사용량은 회선 목록과 상관없이 지금 세션의 회선 기준으로 내려온다.
        // 회선 목록을 못 찾았다고 여기서 멈추지 않는다 (v1.0.8의 핵심)
        val usedHtml = api.usageHtml()
        val used = KtmyrParser.parseUsed(usedHtml)
        if (used == null) {
            // 사이트는 세션이 끝났을 때도 HTTP 200과 "로그인 세션에 문제가 발생하였습니다." 조각을 준다.
            // 다만 조각만 보고 다시 로그인으로 되돌리지 않는다: 로그인 확인 JSON이 Y면 세션은 살아 있으므로(v1.0.6의 교훈)
            if (KtmyrParser.looksLikeSessionProblem(usedHtml) && !isLoggedIn()) throw KtmyrException.NeedLogin()
            // 로그인은 됐는데 회선 인증(본인인증)이 안 된 상태면, 사이트가 회선 목록과 사용량을 둘 다 그리지 않는다.
            // 같은 오류가 반복되지 않게 무엇을 먼저 해야 하는지 알려 준다
            if (items.isEmpty() && KtmyrParser.looksLikeCircuitAuthNeeded(mainHtml)) {
                throw KtmyrException.Server(
                    200,
                    null,
                    "회선 인증이 필요한 상태로 보여요. 마이알뜰폰에서 회선 인증을 먼저 해 주세요 " +
                        "(사용량 응답: ${KtmyrParser.preview(usedHtml, 30)})",
                )
            }
            // 회선 목록까지 비어 있었다면 그 사실도 함께 남긴다 (다음에 같은 일이 생겼을 때 원인을 좁히려고)
            val noLineNote = if (items.isEmpty()) " (회선 목록 없음: ${KtmyrParser.preview(mainHtml, 40)})" else ""
            throw KtmyrException.Server(200, null, "사용량 형식 불일치: ${KtmyrParser.preview(usedHtml)}$noLineNote")
        }
        // v1.4.4: 마이페이지 홈의 대표번호 표시는 세션이 바뀔 때까지 옛 번호로 남아 있다.
        // 회선 관리 화면에는 바뀐 대표번호가 바로 내려오므로, 그 번호로 대표 표시를 바로잡아 돌려준다.
        // 읽지 못했으면(요청 실패·시간 초과·번호를 찾지 못함) 지금까지의 표시를 그대로 둔다
        val finalItems = if (livePrimary) livePrimaryItems(items) else items
        return UsageFetch(
            snapshot = used.toSnapshot(lineOf(chosen, items).withPartnerName(chosen, currentPartnerName, lineListHtml), Instant.now()),
            lines = finalItems.map { it.line },
            seq = chosen?.line?.seq.orEmpty(),
            lineDiagnostics = sources.format(),
        )
    }

    /**
     * 회선 목록의 대표 표시를 회선 관리 화면(`circuitAthnList.do`)의 실시간 대표번호로 바로잡은 목록 (v1.4.4).
     * 읽지 못했거나 그 번호가 목록에 없으면 받은 목록을 그대로 돌려준다.
     */
    private suspend fun livePrimaryItems(items: List<LineItem>): List<LineItem> {
        if (items.isEmpty()) return items
        val primaryPhone = primaryPhoneFromCircuitList() ?: return items
        val lines = items.map { it.line }.withPrimaryPhone(primaryPhone)
        return items.mapIndexed { index, item ->
            val line = lines[index]
            if (line === item.line) item else item.copy(line = line)
        }
    }

    /**
     * 회선 관리 화면(`circuitAthnList.do`)에서 지금 대표번호를 읽는다 (v1.4.4).
     *
     * 마이페이지 홈은 대표번호를 바꿔도 세션이 바뀔 때까지 옛 번호를 그리지만, 이 화면에는 바뀐 번호가
     * 바로 내려온다. 지금 대표번호를 아는 것만이 목적이라, 실패해도 새로고침을 깨뜨리지 않도록
     * 짧게 기다리고 null로 넘긴다. 로그인이 끝난 것은 그대로 알린다.
     */
    suspend fun primaryPhoneFromCircuitList(): String? = try {
        withTimeoutOrNull(PRIMARY_PHONE_TIMEOUT_MILLIS) {
            KtmyrParser.parsePrimaryPhoneFromCircuitList(api.circuitAthnList())
        }
    } catch (e: KtmyrException.NeedLogin) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * 위젯에 지정된 다른 회선 하나의 사용량만 빠르게 조회한다 (v1.2.1).
     *
     * [fetchUsage]는 회선 목록을 얻으려고 마이페이지 홈을 다시 읽고, 회선 구분값이 없으면 실제 화면을 그리는
     * WebView까지 열기 때문에 회선 하나에 5~15초가 걸린다. 위젯에 5개 회선을 지정하면 새로고침 한 번이
     * 1분을 넘겨 위젯이 계속 "갱신 중"에 머물렀다. 위젯 회선의 seq·번호·요금제는 첫 [fetchUsage]의
     * `lines`에서 이미 알고 있으므로, 여기서는 사이트가 회선을 바꿀 때 부르는 두 요청만 보낸다.
     *
     * 1) `curcuitChange.json` (세션의 조회 회선 바꾸기)
     * 2) `getUsed.thym` (바꾼 회선의 사용량 조각)
     *
     * 회선 구분값(seq)이 비어 있는 줄(요금제 이름만 있는 목록)은 회선을 바꿀 수 없어, 그 예외적인 경우에만
     * 기존 [fetchUsage]로 폴백한다.
     *
     * @param fallbackPartnerName 줄에 사업자 이름이 없을 때 쓸 이름 (이전에 받아 둔 스냅숏의 이름 등)
     * @param reloadAfterSelect 사이트의 `location.reload()`처럼 회선 변경 뒤 마이페이지를 한 번 다시 열고,
     *   바뀐 회선이 실제로 세션의 회선이 되었는지 확인한 뒤 사용량을 읽는다. 사이트가 회선 변경 응답만으로는
     *   세션 회선을 바꾸지 않는 경우를 위한 것이다 (그때는 그 회선 값을 저장하지 않고 오류로 남긴다)
     */
    suspend fun fetchUsageFast(
        line: UsageLine,
        fallbackPartnerName: String? = null,
        reloadAfterSelect: Boolean = false,
    ): UsageSnapshot {
        val seq = line.seq.trim()
        // 회선 구분값을 모르면 무엇으로 바꿀지 알 수 없다. 이런 줄은 번호로 회선을 다시 찾는 기존 경로로 조회한다
        // (드물고 느리지만, 잘못된 회선 값을 이 회선 것으로 저장하는 것보다 낫다)
        if (seq.isEmpty()) return fetchUsage(selectedPhone = line.phoneMasked).snapshot

        api.selectCircuit(seq)
        if (reloadAfterSelect) {
            val shown = selectedSeqNow()
            // 다시 연 화면이 아직 다른 회선을 보여 주면 그 사용량을 이 회선 것으로 저장하지 않는다
            // (회선 인증 전이거나 사이트가 변경을 세션에 반영하지 않은 경우)
            if (shown != null && shown != seq) {
                throw KtmyrException.Server(200, null, "회선을 바꿨지만 사이트가 아직 다른 회선을 보여 줘요")
            }
        }
        val usedHtml = api.usageHtml()
        val used = KtmyrParser.parseUsed(usedHtml) ?: throw fastUsageError(usedHtml)
        return used.toSnapshot(partnerNamed(line, fallbackPartnerName, seq), Instant.now())
    }

    /**
     * 지금 세션이 보고 있는 회선의 seq를 마이페이지(데스크톱 머리글)에서 다시 읽는다 (v1.2.1).
     *
     * 사이트의 `changeCircuit()`은 회선 변경 응답을 받은 뒤 `location.reload()`를 부른다. 회선 변경 요청만으로
     * 세션 회선이 바뀌는지 확실하지 않아서(실측 없음), 빠른 조회가 올바른 회선 값을 받았는지 이 한 번의
     * GET으로 확인한다. 읽지 못하면 null (확인할 수 없을 뿐, 조회 자체를 멈추지는 않는다).
     * WebView는 쓰지 않는다.
     */
    suspend fun selectedSeqNow(): String? {
        val html = try {
            withTimeoutOrNull(PARTNER_LOOKUP_TIMEOUT_MILLIS) { api.mainPageDesktop() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        } ?: return null
        return KtmyrParser.parseLines(html).firstOrNull { it.selected }?.line?.seq?.takeIf { it.isNotBlank() }
    }

    /**
     * 여러 위젯 회선의 사업자 이름을 "내 회선 정보" 화면 **한 번**으로 찾는다 (v1.2.1).
     * 회선마다 그 화면을 다시 부르면 빠른 조회가 느려지므로, 이름을 모르는 회선이 있을 때만 한 번 읽는다.
     * OkHttp로 받는 화면이라 WebView를 다시 열지 않고, 실패하면 빈 목록을 돌려준다(위젯은 요금제 이름으로 보인다).
     */
    suspend fun partnerNames(phones: Collection<String>): Map<String, String> {
        val wanted = phones.mapNotNull(::normalizePhoneMasked).distinct()
        if (wanted.isEmpty()) return emptyMap()
        val page = try {
            withTimeoutOrNull(PARTNER_LOOKUP_TIMEOUT_MILLIS) { lineListPageOrNull() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 이름을 채우지 못해도 사용량 조회는 그대로 이어 간다
            null
        } ?: return emptyMap()
        return wanted.mapNotNull { phone ->
            KtmyrParser.findPartnerName(page, phone, "").takeIf { !it.isNullOrBlank() }?.let { phone to it }
        }.toMap()
    }

    /**
     * 빠른 조회에서 쓸 회선 줄. 사업자 이름은 줄에 있으면 그것, 없으면 넘겨받은 이름,
     * 그래도 없을 때만 "내 회선 정보" 화면을 짧게 한 번 읽어 채운다 (WebView는 쓰지 않는다).
     */
    private suspend fun partnerNamed(line: UsageLine, fallbackPartnerName: String?, seq: String): UsageLine {
        if (!line.partnerName.isNullOrBlank()) return line
        fallbackPartnerName?.takeIf { it.isNotBlank() }?.let { return line.copy(partnerName = it) }
        val page = try {
            withTimeoutOrNull(PARTNER_LOOKUP_TIMEOUT_MILLIS) { lineListPageOrNull() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return line
        val found = KtmyrParser.findPartnerName(page, line.phoneMasked, seq)
        return found?.takeIf { it.isNotBlank() }?.let { line.copy(partnerName = it) } ?: line
    }

    /**
     * 빠른 조회에서 사용량 조각을 읽지 못했을 때의 오류. 세션이 끝난 것인지 한 번 더 확인해서,
     * 다시 로그인해야 하는 상태와 그 밖의 형식 오류를 구분한다 ([fetchUsage]와 같은 규칙).
     */
    private suspend fun fastUsageError(usedHtml: String): KtmyrException {
        if (KtmyrParser.looksLikeSessionProblem(usedHtml) && !isLoggedIn()) return KtmyrException.NeedLogin()
        return KtmyrException.Server(200, null, "사용량 형식 불일치: ${KtmyrParser.preview(usedHtml)}")
    }

    /**
     * 이 사용량을 보여 줄 회선. 회선 줄에서 읽은 사업자 이름을 먼저 쓰고, 없으면 지금 회선 카드에서 읽은 이름,
     * 그래도 없으면 "내 회선 정보" 화면(회선마다 사업자 로고가 있다)을 한 번 더 읽어 그 회선의 이름을 채운다 (v1.1.4).
     * 마지막 조회는 사이트가 홈 카드에 로고를 그리지 않을 때만 나간다 (이미 읽은 화면은 다시 부르지 않는다).
     */
    private suspend fun UsageLine.withPartnerName(
        chosen: LineItem?,
        currentPartnerName: String?,
        lineListHtml: String?,
    ): UsageLine {
        if (!partnerName.isNullOrBlank()) return this
        currentPartnerName?.takeIf { it.isNotBlank() }?.let { return copy(partnerName = it) }
        if (chosen == null) return this
        // 이 조회는 사용량을 다 읽은 뒤에 나간다. 늦어져도 이미 얻은 사용량을 버리지 않도록 짧게 끊는다
        val page = lineListHtml ?: withTimeoutOrNull(PARTNER_LOOKUP_TIMEOUT_MILLIS) { lineListPageOrNull() }
            ?: return this
        val found = KtmyrParser.findPartnerName(page, phoneMasked, seq)
        return found?.takeIf { it.isNotBlank() }?.let { copy(partnerName = it) } ?: this
    }

    /**
     * 실제 화면(WebView DOM)에서 지금 회선의 통신사 이름만 다시 읽는다 (v1.1.5).
     * 회선을 바꾼 뒤 새 화면의 HTML에 사업자 로고가 없을 때만 부르고, 늦어져도 사용량 반환을 막지 않도록
     * [PARTNER_LOOKUP_TIMEOUT_MILLIS]에서 끊는다. 읽지 못하면 null.
     */
    private suspend fun webViewPartnerName(): String? {
        val readPage = readPageFromWebView ?: return null
        val page = try {
            withTimeoutOrNull(PARTNER_LOOKUP_TIMEOUT_MILLIS) { readPage() }
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return page?.currentPartnerName?.takeIf { it.isNotBlank() }
    }

    /**
     * 회선 변경 직후, 사이트의 location.reload()와 같은 마이페이지 홈 요청을 한 번 보낸다.
     *
     * 데스크톱 머리글로 받으면 회선마다 seq·is-selected가 모두 그려져서 바뀐 회선을 확인할 수 있어 그것을 먼저 쓰고,
     * 회선 구분값이 하나도 없는 응답이면 모바일 화면으로 한 번 더 시도한다. 둘 다 쓸 수 없으면 null이다
     * (이때도 새로고침 요청 자체는 이미 보냈으므로 사용량 조회는 그대로 이어 간다).
     */
    private suspend fun reloadAfterCircuitChange(): ReloadedPage? {
        val desktop = try {
            val html = api.mainPageDesktop()
            ReloadedPage(KtmyrParser.parseLines(html), html)
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ReloadedPage(emptyList(), "")
        }
        if (desktop.items.any { it.line.seq.isNotBlank() }) return desktop
        val mobile = try {
            val html = api.mainPage()
            ReloadedPage(KtmyrParser.parseLines(html), html)
        } catch (e: KtmyrException.NeedLogin) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        return mobile.takeIf { it.items.any { line -> line.line.seq.isNotBlank() } }
    }

    /**
     * 회선 변경 뒤 다시 읽은 목록을 원래 목록과 합칠 때, 다시 연 화면에 번호·요금제가 비어 있으면
     * 원래 읽었던 값을 남긴다. 다시 연 화면에 없던 회선(일부만 그려진 응답)도 고를 수 있게 남긴다.
     */
    private fun keepKnownLineDetails(old: List<LineItem>, fresh: List<LineItem>): List<LineItem> {
        val merged = fresh.map { item ->
            val before = old.firstOrNull { it.line.seq == item.line.seq } ?: return@map item
            item.copy(
                line = item.line.copy(
                    phoneMasked = item.line.phoneMasked ?: before.line.phoneMasked,
                    planName = item.line.planName ?: before.line.planName,
                    partnerName = item.line.partnerName ?: before.line.partnerName,
                    primary = item.line.primary || before.line.primary,
                ),
            )
        }
        // 다시 연 화면에 없던 회선은 원래 목록에서 남긴다 (회선 목록이 일부만 그려진 응답이어도 고를 수 있게).
        // "지금 세션의 회선" 표시는 다시 연 화면의 것만 믿는다
        val missing = old
            .filter { before -> before.line.seq.isNotBlank() && merged.none { it.line.seq == before.line.seq } }
            .map { it.copy(selected = false) }
        return merged + missing
    }

    /**
     * 회선 변경 뒤 다시 연 화면에서 바꾼 회선이 세션의 회선이 되었는지 확인하고, 그 회선 줄을 돌려준다.
     * 사이트가 아직 다른 회선(주로 대표번호)을 세션의 회선으로 표시하면, 그 회선의 사용량을 바꾼 회선 것으로
     * 잘못 보여 주지 않도록 이유를 남기고 멈춘다 (다음 새로고침에서 다시 시도할 수 있다).
     */
    private fun confirmSwitchedLine(reloaded: List<LineItem>, switched: LineItem): LineItem {
        val nowSelected = reloaded.firstOrNull { it.selected && it.line.seq.isNotBlank() }
        if (nowSelected != null && nowSelected.line.seq != switched.line.seq) {
            val shown = nowSelected.line.phoneMasked ?: nowSelected.line.planName ?: "이전"
            throw KtmyrException.Server(
                200,
                null,
                "회선을 바꿨지만 사이트가 아직 $shown 회선을 보여 줘요",
            )
        }
        return reloaded.firstOrNull { it.line.seq == switched.line.seq && it.line.authenticated } ?: switched
    }

    /**
     * 사용량을 가져온 회선. 회선 목록을 끝내 찾지 못했으면 세션의 회선이 무엇인지 알 수 없으므로
     * 비어 있는 회선 하나로 스냅숏을 만든다 (요금제·번호는 화면에서 "-"로 보인다).
     */
    private fun lineOf(chosen: LineItem?, items: List<LineItem>): UsageLine = chosen?.line ?: UsageLine(
        seq = "",
        phoneMasked = "",
        // 회선 하나뿐인 계정이면 남은 회선의 요금제 이름이라도 붙여 준다
        planName = items.singleOrNull()?.line?.planName ?: UNKNOWN_LINE_NAME,
        primary = true,
        authenticated = true,
    )

    /**
     * 회선별 요금제 JSON(getCircuitProductInfo.json) → 회선 목록.
     *
     * v1.1.2: 이 응답의 `seq`는 상품 ID(585210 같은 값)여서 회선 전환 인덱스로 쓸 수 없다. 요금제 이름만 쓰고
     * seq는 비워 둔다. 번호도 지금 보고 있는 회선도 알 수 없어서 `selected`는 false다
     * (회선을 함부로 바꾸지 않는다).
     */
    private suspend fun circuitProductItems(): List<LineItem> = try {
        api.circuitProducts().mapNotNull { product ->
            val plan = product.prodNm?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            LineItem(
                line = UsageLine(seq = "", phoneMasked = null, planName = plan, primary = false, authenticated = true),
                selected = false,
            )
        }
    } catch (e: KtmyrException.NeedLogin) {
        // 세션이 끝난 것은 감추지 않고 그대로 알린다
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 회선 목록을 찾는 대체 경로라, 실패해도 사용량 조회는 계속한다
        emptyList()
    }

    /**
     * 데스크톱 헤더로 받은 마이페이지 홈. 회선 목록을 찾지 못했을 때만 부르는 대체 경로라,
     * 실패해도 조회를 끝내지 않고 다음 대체 경로로 넘어가게 null을 돌려준다.
     */
    private suspend fun desktopMainPageOrNull(): String? = try {
        api.mainPageDesktop()
    } catch (e: KtmyrException.NeedLogin) {
        // 세션이 끝난 것은 감추지 않고 그대로 알린다
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * "내 회선 정보" 화면. 회선 목록을 찾지 못했을 때만 부르는 대체 경로라, 실패해도 조회를 끝내지 않고
     * 다음 대체 경로(회선별 요금제 JSON)로 넘어가게 null을 돌려준다.
     */
    private suspend fun lineListPageOrNull(): String? = try {
        api.lineListPage()
    } catch (e: KtmyrException.NeedLogin) {
        // 세션이 끝난 것은 감추지 않고 그대로 알린다
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * 로그인 세션을 확인하고 한 번 더 붙여 둔다 (v1.4.0). 안전망 알람과 조회 전 선연장이 부른다.
     * 세션이 끝났으면 KtmyrException.NeedLogin, 네트워크 오류면 IOException 계열이 그대로 올라온다.
     */
    suspend fun extendSession() = api.refreshSession()

    /**
     * 로그인된 상태인지 가볍게 확인한다 (로그인 확인 JSON).
     * 응답이 없을 때 로그인 화면의 "확인 중" 표시가 계속 돌지 않도록 시간을 제한하고,
     * 확인하지 못하면 로그인 안 된 것으로 본다 (실제 상태는 다음 조회가 정한다).
     */
    suspend fun isLoggedIn(): Boolean = try {
        withTimeoutOrNull(LOGIN_CHECK_TIMEOUT_MILLIS) { api.isLoggedIn() } ?: false
    } catch (e: KtmyrException.NeedLogin) {
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private companion object {
        /** 로그인 확인 한 번에 기다릴 최대 시간 */
        const val LOGIN_CHECK_TIMEOUT_MILLIS = 10_000L

        /** 회선 목록을 끝내 찾지 못했을 때 요금제 자리에 보이는 이름 */
        const val UNKNOWN_LINE_NAME = "마이알뜰폰"

        /** 통신사 이름을 "내 회선 정보" 화면에서 더 찾을 때 기다릴 최대 시간 (이미 사용량은 읽은 뒤다) */
        const val PARTNER_LOOKUP_TIMEOUT_MILLIS = 6_000L

        /**
         * 회선 관리 화면에서 대표번호를 읽을 때 기다릴 최대 시간 (v1.4.4).
         * 대표 표시를 바로잡는 덧붙임 요청이라, 느려져도 사용량 조회를 오래 붙잡지 않는다
         */
        const val PRIMARY_PHONE_TIMEOUT_MILLIS = 4_000L
    }
}
