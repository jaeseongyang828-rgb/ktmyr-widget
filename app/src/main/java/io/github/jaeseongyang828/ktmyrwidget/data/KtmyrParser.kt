package io.github.jaeseongyang828.ktmyrwidget.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * 마이알뜰폰(ktmyr.com) 마이페이지가 내려주는 HTML 조각을 읽는다.
 *
 * 사이트에는 사용량을 JSON으로 주는 API가 없고, 화면 조각(Thymeleaf) 두 개를 쓴다.
 * - 마이페이지 홈: 회선 목록(`<li class="my-menu-line-option" data-number="010-…" onclick="changeCircuit('4','Y')">`)
 *   와 지금 회선 카드(`my-menu-line-btn`)의 사업자 로고(`<img alt="핀다이렉트">`)
 * - 사용량 조각: `#usageArc`의 `data-free-min-cur-p`(총량)·`data-free-min-use-p`(사용량),
 *   총 제공량/사용량/잔여량, 그리고 음성·영상·문자 각각의 남음/사용/제공
 *
 * 사이트가 마크업을 조금 바꿔도 읽히도록 클래스 이름과 속성 이름으로 찾는다.
 * 안드로이드에 의존하지 않아 단위 테스트로 확인한다.
 */
object KtmyrParser {

    private val apiDateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)

    /**
     * 로그인 화면(아이디 입력 칸)이 내려왔는지. 이때는 세션이 끝난 것이다.
     *
     * v1.0.6: "comLoginForm.do" 글자만으로 판단하지 않는다.
     * 로그인한 마이페이지(mypageMain.do)에도 공통 헤더·스크립트에 로그인 주소(comLoginForm.do)가 들어 있어서,
     * 로그인에 성공한 직후 정상 페이지를 로그인 화면으로 잘못 읽고 다시 로그인 화면으로 되돌리던 문제가 있었다.
     * 지금 페이지가 로그인한 화면임을 보여 주는 표시(회선 목록·회선 변경 호출·사용량 막대)가 있으면 로그인 화면이 아니다.
     */
    fun looksLikeLoginPage(html: String): Boolean {
        val looksLoggedIn = html.contains("my-menu-line-option") ||
            html.contains("changeCircuit(") ||
            html.contains("progress_item") ||
            // 사용량 조각(getUsed.thym)에 진행 막대가 없이 계기판만 오는 경우
            html.contains("usageArc")
        if (looksLoggedIn) return false
        return html.contains("id=\"mbrId\"") || html.contains("name=\"mbrId\"")
    }

    /**
     * 사이트가 "로그인 세션에 문제가 있습니다"를 HTTP 200과 함께 보낸 조각인지.
     *
     * v1.0.6의 폰에서 본 응답: getUsed.thym이 200으로
     * `<div class="loadingBarFail"><p>로그인 세션에 문제가 발생하였습니다.</p></div>`를 주었고,
     * 이걸 서버 오류로 처리해 "마이알뜰폰에 문제가 있어요 (HTTP 200)"만 보였다.
     * 이런 응답은 세션이 끝난 것이라 다시 로그인해야 한다.
     */
    fun looksLikeSessionProblem(html: String): Boolean =
        html.contains("로그인 세션에 문제가") ||
            html.contains("로그인 권한이 만료") ||
            html.contains("loadingBarFail") ||
            html.contains("id=\"mbrId\"") ||
            html.contains("name=\"mbrId\"")

    /**
     * 로그인은 됐지만 회선 인증(본인인증)이 끝나지 않은 상태의 표시.
     *
     * 휴대폰 헤더의 마이 버튼은 서버가 그릴 때의 로그인·인증 상태를 인자로 부른다.
     * `checkLogin("Y", "N")` = 로그인 Y, 회선 인증 N → 사이트는 회선 인증 화면(circuitAthnAdd.do)으로 보낸다.
     * 이런 상태에서는 헤더에 회선 목록도 사용량도 그려지지 않아, "회선 목록 없음"만 보이면 원인을 알 수 없다.
     */
    fun looksLikeCircuitAuthNeeded(html: String): Boolean = circuitAuthNeeded.containsMatchIn(html)

    /**
     * 오류 안내에 넣을 짧은 미리보기. 스크립트·스타일·태그를 지우고 공백을 하나로 줄여 limit자까지 쓴다.
     * 서버가 보낸 사람이 읽는 문장("로그인 세션에 문제가 발생하였습니다.")이 남아서,
     * 다시 실패하면 화면만 보고도 어느 응답이 왜 안 읽혔는지 알 수 있다.
     */
    fun preview(html: String, limit: Int = 60): String {
        val text = html
            .replace(scriptOrStyle, " ")
            .replace(anyTag, " ")
            .replace(whitespace, " ")
            .trim()
        return if (text.length <= limit) text else text.take(limit).trimEnd() + "…"
    }

    /**
     * 회선 목록. `my-menu-line-option` 클래스를 가진 줄마다 seq·번호·요금제·대표번호 여부를 읽고,
     * 지금 세션의 회선(is-selected)을 표시한다. 목록이 없으면 빈 목록.
     *
     * v1.0.8: 사이트의 마이메뉴가 `my-menu-line-option` 목록으로 바뀌면서 회선 선택 호출(changeCircuit)이
     * 줄 안에 없는 마크업도 나왔다(2026년 리뉴얼 DR-2026-42204). 그런 줄도 번호·요금제를 읽고,
     * seq는 data-seq·data-ctn 같은 속성이나 주소에 붙은 selectCtn 값에서도 찾는다.
     */
    fun parseLines(rawHtml: String): List<LineItem> {
        // v1.1.2: 사이트가 회선 줄의 onclick을 `changeCircuit(&#39;4&#39;, &#39;Y&#39;)`처럼 이스케이프해 보내면
        // 브라우저는 속성을 풀어 DOM에 넣지만 앱의 정규식은 따옴표를 찾지 못해 seq를 비워 두었다.
        // 읽기 전에 따옴표 엔티티를 되돌린다 (DOM에서 읽은 HTML에는 바꿀 것이 없다)
        val html = decodeEntityQuotes(rawHtml)
        val options = parseOptionTags(html)
        // v1.1.1: 헤더 줄에 회선 구분값(seq)이 하나라도 비어 있으면 여기서 끝내지 않는다.
        // 2026년 리뉴얼 뒤 모든 페이지의 헤더(.my-menu-line-option)에는 changeCircuit도 seq도 없어서,
        // 헤더만 읽고 돌아가면 본문의 회선 목록(`mypageContView.do`의 changeCircuit('4','Y') 버튼,
        // 마이페이지 본문의 changeCircuit 호출)을 아예 보지 못했다. 그 값으로 헤더 줄의 seq를 채운다
        val needsBody = options.isEmpty() || options.any { it.line.seq.isBlank() }
        if (!needsBody) return mergeLineItems(options)
        val blocks = lineItem.findAll(html).mapNotNull { parseLineBlock(it.value) }.toList()
        // 번호로 헤더 줄과 이어 붙이고, 본문에만 있는 회선은 뒤에 더한다
        return mergeLineItems(options + blocks + parseLinesWithoutLi(html))
    }

    /**
     * 두 목록을 같은 회선끼리 합친다. 앞 목록의 순서를 지키고, 뒤 목록에만 있는 회선은 끝에 더한다.
     * 화면마다 주는 값이 달라서(헤더 줄=번호·요금제·대표번호, 본문 줄=seq) 한쪽만 고르지 않고 합쳐 쓴다 (v1.1.1).
     */
    fun mergeLines(first: List<LineItem>, second: List<LineItem>): List<LineItem> =
        mergeLineItems(first + second)

    /**
     * 같은 회선이 두 번 들어온 목록을 정리한다. 데스크톱 화면에는 PC·모바일 두 벌의 마이메뉴가 함께 있고,
     * 모바일 쪽 줄에는 회선 구분값(seq)이 비어 있는 경우가 있다. 같은 번호(번호가 없으면 같은 seq)의 줄은
     * 하나로 합친다 (v1.1.1). 버리지 않고 합치는 이유: 헤더 줄에는 번호·요금제·대표번호·지금 세션의 회선 표시가,
     * 본문 줄(changeCircuit)에는 seq가 있어서, 어느 한쪽만 고르면 회선을 바꾸거나 화면에 제대로 그릴 수 없다.
     */
    private fun mergeLineItems(items: List<LineItem>): List<LineItem> {
        val out = mutableListOf<LineItem>()
        for (item in items) {
            val index = out.indexOfFirst { sameLine(it, item) }
            if (index < 0) out += item else out[index] = mergeLine(out[index], item)
        }
        return out
    }

    /**
     * 두 줄이 같은 회선인지. 번호를 둘 다 알면 번호로 보고, 한쪽만 알면 회선 구분값(seq)으로 본다.
     * 헤더 줄(번호만)과 본문 줄(seq만)을 잇는 열쇠가 이 두 가지다. 둘 다 없으면 같은 회선인지 알 수 없어 따로 둔다.
     */
    private fun sameLine(a: LineItem, b: LineItem): Boolean {
        val aNumber = a.line.phoneMasked
        val bNumber = b.line.phoneMasked
        if (!aNumber.isNullOrBlank() && !bNumber.isNullOrBlank()) return aNumber == bNumber
        return a.line.seq.isNotBlank() && a.line.seq == b.line.seq
    }

    /**
     * 같은 회선의 두 줄을 하나로 합친다. 한쪽에만 있는 값(seq·번호·요금제)과 켜진 표시(대표번호·지금 세션의 회선)를
     * 모두 남긴다. 회선 인증 전(N) 표시는 어느 한쪽에 있어도 살린다 (인증 전 회선으로 바꾸려다 실패하지 않게).
     */
    private fun mergeLine(a: LineItem, b: LineItem): LineItem = LineItem(
        line = UsageLine(
            seq = a.line.seq.ifBlank { b.line.seq },
            phoneMasked = a.line.phoneMasked?.takeIf { it.isNotBlank() } ?: b.line.phoneMasked,
            planName = a.line.planName?.takeIf { it.isNotBlank() } ?: b.line.planName,
            partnerName = a.line.partnerName?.takeIf { it.isNotBlank() } ?: b.line.partnerName,
            primary = a.line.primary || b.line.primary,
            authenticated = a.line.authenticated && b.line.authenticated,
        ),
        selected = a.selected || b.selected,
    )

    /** 사용량 조각. 사용량 표시가 하나도 없으면 null (로그인 화면이거나 형식이 바뀐 것) */
    fun parseUsed(html: String): UsedUsage? {
        if (!html.contains("usageArc") && !html.contains("data-free-min-cur-p") && !html.contains("progress_label")) {
            return null
        }
        val (start, end) = parsePeriod(html)
        val progress = progressChunks(html)
        return UsedUsage(
            periodStart = start,
            periodEnd = end,
            data = dataQuota(
                total = attrValue(html, "data-free-min-cur-p") ?: infoValue(html, "총 제공량"),
                used = attrValue(html, "data-free-min-use-p") ?: infoValue(html, "사용량"),
            ),
            voice = progress["음성"]?.let { quotaOf(it, ::durationSeconds) },
            // 영상통화(부가통화)는 요금제에 따라 따로 준다. 음성에 더하지 않고 그대로 둔다
            video = progress["영상"]?.let { quotaOf(it, ::durationSeconds) },
            sms = progress["문자"]?.let { quotaOf(it, ::countValue) },
        )
    }

    /** "2026.12.01" 형식의 날짜. 읽지 못하면 null */
    fun parseDate(text: String?): LocalDate? =
        text?.trim()?.let { runCatching { LocalDate.parse(it, apiDateFormat) }.getOrNull() }

    // ---------------------------------------------------------------- 회선 목록

    private val lineItem = Regex("""<li\b[^>]*\bmy-menu-line-option\b[^>]*>[\s\S]*?</li>""")

    /**
     * 회선 선택 호출. 사이트는 작은따옴표를 쓰지만(`changeCircuit('4', 'Y')`),
     * 마크업이 바뀌어 큰따옴표로 오거나 두 번째 인자(회선 인증 여부)가 빠져도 읽도록 둔다.
     */
    private val circuitCall = Regex(
        """changeCircuit\(\s*['"]([^'"]+)['"]\s*(?:,\s*['"]?([YN]?)['"]?)?\s*\)"""
    )
    private val liTag = Regex("""<li\b[^>]*>""")

    /**
     * 회선 줄의 시작 태그. 클래스가 정확히 `my-menu-line-option`인 태그만 (옆의 -info·-number·-plan은 제외).
     * 2026년 마이메뉴 리뉴얼 뒤로는 li가 아닌 태그에 붙는 경우도 있어 태그 이름을 가리지 않는다.
     */
    private val optionTag = Regex(
        """<([a-zA-Z][\w-]*)\b[^>]*\bclass\s*=\s*"[^"]*(?<![\w-])my-menu-line-option(?![\w-])[^"]*"[^>]*>"""
    )

    /** 줄에 붙은 회선 구분값 속성 (사이트가 회선 선택 호출 대신 값을 속성으로 둘 때) */
    private val seqAttr = Regex(
        """\bdata-(?:seq|ctn|circuit|circuit-seq|line-seq|select-ctn)\s*=\s*["']([^"']*)["']""",
        RegexOption.IGNORE_CASE,
    )

    /** 주소에 붙는 회선 구분값 (…?selectCtn=4) */
    private val seqInHref = Regex("""(?:selectCtn|ctnSeq|circuitSeq|circuitNo)\s*=\s*([0-9A-Za-z_-]+)""")

    /** 마스킹된 휴대폰 번호 (010-23**-*933). data-number 없이 화면 글자만 오는 곳에서 쓴다 */
    private val maskedPhone = Regex("""01[0-9]-[*0-9]{2,4}-[*0-9]{4}""")

    /** `checkLogin("Y", "N")` — 로그인은 됐고 회선 인증은 안 된 상태 (모바일 마이 버튼에 들어 있다) */
    private val circuitAuthNeeded = Regex(
        """checkLogin\(\s*(?:&quot;|&#34;|["'])\s*Y\s*(?:&quot;|&#34;|["'])\s*,\s*(?:&quot;|&#34;|["'])\s*N\s*(?:&quot;|&#34;|["'])\s*\)"""
    )

    /** 속성 값 안의 따옴표 엔티티 (`&#39;`·`&apos;`·`&quot;` 등) */
    private val entityQuotes = Regex("""&#(?:39|x27);|&apos;|&quot;|&#(?:34|x22);""", RegexOption.IGNORE_CASE)

    /**
     * 속성 값에 이스케이프된 따옴표를 되돌린다 (v1.1.2).
     * 회선 선택 호출(changeCircuit)이 들어 있지 않은 HTML은 그대로 돌려준다 (페이지마다 수백 KB라서).
     */
    private fun decodeEntityQuotes(html: String): String {
        if (!html.contains("changeCircuit")) return html
        return html.replace(entityQuotes) { match ->
            val value = match.value.lowercase(Locale.ROOT)
            if (value.contains("34") || value == "&quot;") "\"" else "'"
        }
    }

    private val scriptOrStyle = Regex("""<(script|style)\b[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
    private val anyTag = Regex("""<[^>]*>""")
    private val whitespace = Regex("""\s+""")

    private fun parseLineBlock(block: String): LineItem? {
        val call = circuitCall.find(block) ?: return null
        val tag = liTag.find(block)?.value.orEmpty()
        return LineItem(
            line = UsageLine(
                seq = call.groupValues[1],
                phoneMasked = lineNumber(tag, block),
                planName = decode(spanText(block, "my-menu-line-option-plan")),
                partnerName = partnerAltIn(block),
                primary = tag.contains("is-primary"),
                authenticated = call.groupValues[2] != "N",
            ),
            selected = tag.contains("is-selected"),
        )
    }

    /**
     * 회선 줄의 전화번호. `data-number`가 없어도(button.phoneLine처럼) 화면에 그려진 번호 글자에서 찾는다.
     * 사이트는 가운데를 가려서 `010-23**-*933`처럼 내려준다.
     */
    private fun lineNumber(tag: String, block: String): String? =
        decode(attr(tag, "data-number") ?: spanText(block, "my-menu-line-option-number"))
            ?: maskedPhone.find(block)?.value

    /**
     * `my-menu-line-option` 클래스를 가진 줄을 태그 종류와 상관없이 읽는다.
     * (li·button·a·div 어디에 붙어도 되고, 회선 선택 호출이 없는 리뉴얼 마크업도 읽는다)
     */
    private fun parseOptionTags(html: String): List<LineItem> {
        val matches = optionTag.findAll(html).toList()
        if (matches.isEmpty()) return emptyList()
        val out = mutableListOf<LineItem>()
        val seen = mutableSetOf<String>()
        for ((index, match) in matches.withIndex()) {
            val tag = match.value
            val block = optionBlock(html, matches, index)
            val call = circuitCall.find(block) ?: circuitCall.find(tag)
            val seq = call?.groupValues?.get(1)?.trim().orEmpty()
                .ifEmpty { seqFromTag(tag) }
            val number = lineNumber(tag, block)
            val key = seq.ifEmpty { number ?: "" }
            // 번호도 seq도 없는 줄은 회선으로 볼 수 없다 (요금제만 있는 안내 문구 등)
            if (key.isEmpty() || !seen.add(key)) continue
            // is-disabled = 지금 쓸 수 없는 회선(해지 등), changeCircuit의 두 번째 인자 N = 회선 인증 전
            val blocked = tag.contains("is-disabled") || call?.groupValues?.get(2) == "N" ||
                Regex("""my-menu-line-option-msg[^>]*>[^<]*인증""").containsMatchIn(block)
            out += LineItem(
                line = UsageLine(
                    seq = seq,
                    phoneMasked = number,
                    planName = decode(spanText(block, "my-menu-line-option-plan")),
                    partnerName = partnerAltIn(block),
                    primary = tag.contains("is-primary"),
                    authenticated = !blocked,
                ),
                selected = tag.contains("is-selected") || tag.contains("""aria-selected="true"""),
            )
        }
        return out
    }

    /** 줄의 시작 태그에 붙은 회선 구분값 (data-seq 등) */
    private fun seqFromTag(tag: String): String =
        seqAttr.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
            .ifEmpty { seqInHref.find(tag)?.groupValues?.get(1)?.trim().orEmpty() }

    private val ariaSelected = Regex("""aria-selected\s*=\s*['\"]true""", RegexOption.IGNORE_CASE)

    private fun parseLinesWithoutLi(html: String): List<LineItem> {
        val calls = circuitCall.findAll(html).toList()
        val out = mutableListOf<LineItem>()
        val seen = mutableSetOf<String>()
        for ((index, call) in calls.withIndex()) {
            val seq = call.groupValues[1]
            if (!seen.add(seq)) continue
            val before = html.substring(maxOf(0, call.range.first - 600), call.range.first)
            // 한 회선의 범위는 다음 changeCircuit 호출 앞에서 끝낸다.
            // 그래야 aria-selected·대표번호 표시를 다음 회선 것과 섞지 않는다 (v1.1.1)
            val nextStart = calls.getOrNull(index + 1)?.range?.first ?: html.length
            val end = minOf(html.length, call.range.last + 600, nextStart).coerceAtLeast(call.range.last + 1)
            val after = html.substring(call.range.last + 1, end)
            // 이 호출을 담은 태그(`<button class="phoneLine" onclick="changeCircuit(`)와 그 태그를 감싼 태그.
            // v1.1.1: before 전체에서 번호·요금제를 찾으면 같은 페이지 위쪽의 헤더 줄(다른 회선) 것을 잡을 수 있다
            val ownTag = tagAt(before)
            val parentTag = tagAt(before.dropLast(ownTag.length))
            val number = attr(ownTag, "data-number")
                ?: attr(parentTag, "data-number")
                // "내 회선 정보" 화면의 회선 버튼(`<strong class="phone">010-…</strong>`)
                ?: firstMatch(after, Regex("""class="phone">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                ?: firstMatch(after, Regex("""my-menu-line-option-number">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                // 위 표시가 모두 없으면 이 회선 요소 안에 그려진 번호 글자에서 찾는다 (data-number 없는 button.phoneLine)
                ?: maskedNumberIn(after)
            val plan = firstMatch(after, Regex("""my-menu-line-option-plan">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                // "내 회선 정보" 화면의 요금제(`<span class="product prd4">…</span>`)
                ?: firstMatch(after, Regex("""class="product[^"]*">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                ?: spanText(ownTag + parentTag, "my-menu-line-option-plan")
            val markers = ownTag + parentTag
            out += LineItem(
                line = UsageLine(
                    seq = seq,
                    phoneMasked = decode(number),
                    planName = decode(plan),
                    // "내 회선 정보" 화면은 회선마다 사업자 로고(<img alt="핀다이렉트">)를 그린다 (v1.1.4)
                    partnerName = partnerAltIn(after),
                    // "내 회선 정보" 화면은 대표번호를 <span class="colorLabel">대표번호</span>로 그린다
                    primary = markers.contains("is-primary") || after.contains("colorLabel\">대표번호"),
                    authenticated = call.groupValues[2] != "N",
                ),
                selected = markers.contains("is-selected") || ariaSelected.containsMatchIn(after),
            )
        }
        return out
    }

    /** 이 위치(문자열 끝)를 담은 시작 태그. 문자열 끝이라서 열린 태그만 남긴다 */
    private fun tagAt(text: String): String {
        val open = text.lastIndexOf('<')
        return if (open >= 0) text.substring(open) else ""
    }

    // ---------------------------------------------------------------- 대표번호 (v1.4.4)

    /** 회선 관리 화면(`circuitAthnList.do`)의 회선 줄 */
    private val lineMyPhoneTag = Regex(
        """class\s*=\s*"[^"]*(?<![\w-])lineMyPhone(?![\w-])[^"]*""",
    )

    /**
     * 회선 줄에 그려진 대표번호 라벨. 대표번호 줄에만 글자가 있고 다른 줄은 비어 있다
     * (`<span class="colorLabel"></span>`). "대표번호로 설정" 같은 버튼 글자와 섞이지 않게
     * 글자가 정확히 "대표번호"인 경우만 본다
     */
    private val primaryLabel = Regex(""">\s*대표번호\s*<""")

    /** 회선 줄 안의 번호 (`<strong class="phone">010-77**-*800</strong>`) */
    private val strongPhone = Regex(
        """class\s*=\s*"[^"]*(?<![\w-])phone(?![\w-])[^"]*"\s*>\s*([^<]*?)\s*<""",
    )

    /** 한 줄로 볼 최대 글자 수. 다음 줄 표시가 없을 때 이만큼만 본다 */
    private const val LINE_BLOCK_CHARS = 1_500

    /**
     * 회선 관리 화면(`circuitAthnList.do`)에서 지금 대표번호를 읽는다 (v1.4.4).
     *
     * 마이페이지 홈(`mypageMain.do`)의 대표번호 표시(`is-primary`)는 로그인 세션이 바뀔 때까지 옛 번호로
     * 남아 있지만, 이 화면에는 로그아웃하지 않아도 바뀐 대표번호가 바로 내려온다. 실측 마크업:
     * ```html
     * <div class="lineMyPhone">
     *   <strong class="phone">010-77**-*800</strong>
     *   <span class="colorLabel">대표번호</span>
     *   <input type="hidden" id="seq_0" name="seq_0" value="Y">
     * </div>
     * ```
     * 대표번호가 아닌 회선은 라벨이 비어 있고 `대표번호` 문구가 없다. 그래서 라벨이 있는 줄의 번호만
     * 대표번호로 본다. 라벨이 붙은 줄이 여럿인데 번호가 다르면 어느 것이 대표번호인지 확실하지 않으므로
     * 추측하지 않고 null을 돌려준다(이때 호출한 쪽은 지금까지의 표시를 그대로 둔다).
     *
     * @return 마스킹 번호를 공백 없이 정리한 값 (`010-77**-*800`). 라벨·번호를 찾지 못하면 null
     */
    fun parsePrimaryPhoneFromCircuitList(rawHtml: String): String? {
        val html = decodeEntityQuotes(rawHtml)
        // 회선 관리 화면의 줄 모양이 바뀌었을 때를 대비해, 줄 표시가 없으면 번호 모양으로 줄을 나눈다
        val blocks = lineBlocks(html, lineMyPhoneTag).ifEmpty { lineBlocks(html, strongPhone) }
        val found = blocks
            .filter { primaryLabel.containsMatchIn(it) }
            .mapNotNull(::phoneIn)
            .distinct()
        return found.singleOrNull()
    }

    /** [marker]가 나오는 곳마다 그 줄의 글자를 잘라 낸다. 한 줄은 다음 줄이 시작하는 곳에서 끝난다 */
    private fun lineBlocks(html: String, marker: Regex): List<String> {
        val starts = marker.findAll(html).map { it.range.first }.toList()
        return starts.mapIndexed { index, start ->
            val end = starts.getOrNull(index + 1) ?: minOf(html.length, start + LINE_BLOCK_CHARS)
            html.substring(start, end)
        }
    }

    /** 한 줄 안에 그려진 마스킹 번호. `<strong class="phone">`의 글자를 먼저 보고, 없으면 줄 안의 번호 글자를 쓴다 */
    private fun phoneIn(block: String): String? {
        val fromStrong = firstMatch(block, strongPhone)?.groupValues?.get(1)?.trim()
        val number = fromStrong?.takeIf { maskedPhone.matches(it) } ?: maskedPhone.find(block)?.value
        return normalizePhoneMasked(decode(number))
    }

    /**
     * 마이페이지 홈의 "지금 회선" 카드에서 통신사(알뜰폰 사업자) 이름을 읽는다 (v1.1.4, v1.1.5).
     *
     * 2026-12-05 실측 DOM (v1.1.5에서 실제 로그인 브라우저로 다시 확인):
     * ```html
     * <button type="button" class="my-menu-line-btn">…</button>
     * <span class="my-menu-plan-info">
     *   <div class="company-logo-wrap">
     *     <img class="my-menu-plan-logo" src="…/Pindirect_new.png" alt="핀다이렉트">
     *   </div>
     *   <span class="my-menu-plan-sep" aria-hidden="true"></span>
     *   <span class="my-menu-plan-name">L.POINT 스마트</span>
     * </span>
     * ```
     * v1.1.4는 회선 버튼(`my-menu-line-btn`) 안과 그 버튼을 감싼 카드만 보았는데, 로고는 버튼이 아니라
     * 그 옆 `span.my-menu-plan-info` 안에 있어 이름을 끝내 읽지 못했다. 그래서 지금은
     * `.my-menu-plan-info` → `.company-logo-wrap` → `.my-menu-plan-logo`를 가장 먼저 본다.
     *
     * 회선 드롭다운(`my-menu-line-option`)에는 요금제·번호만 있고, 회선 목록(`button.phoneLine`)의
     * 로고는 `.imgWrap` 안에 있다. 이 화면에 그려진 다른 사업자 로고와 섞이지 않도록,
     * `.titleLabel`·`.imgWrap`은 사업자 이름이 하나뿐일 때만 쓴다. 여러 개면 어느 것이 지금 회선의 것인지
     * 알 수 없어 추측하지 않는다 — 그때는 "내 회선 정보" 화면을 본다.
     */
    fun parseCurrentPartnerName(html: String): String? {
        // 1) 지금 회선 카드의 사업자 로고 (v1.1.5 실측: my-menu-line-btn 바로 옆 my-menu-plan-info)
        for (className in currentPartnerClasses) {
            for (markup in markupsOfClass(html, className)) {
                partnerAltIn(markup)?.let { return it }
            }
        }
        val button = html.indexOf("my-menu-line-btn")
        if (button >= 0) {
            val tagStart = html.lastIndexOf('<', button)
            if (tagStart >= 0) {
                elementMarkup(html, tagStart)?.let { markup ->
                    partnerAltIn(markup)?.let { return it }
                }
                // 버튼이 아니라 그 카드 안에 로고를 그린 경우. 회선 목록 드롭다운 앞까지만 본다
                enclosingMarkup(html, tagStart)?.substringBefore("my-menu-line-list")?.let { markup ->
                    partnerAltIn(markup)?.let { return it }
                }
            }
        }
        // 지금 세션의 회선으로 표시된 드롭다운 줄 안의 로고
        val matches = optionTag.findAll(html).toList()
        for ((index, match) in matches.withIndex()) {
            val tag = match.value
            if (!tag.contains("is-selected") && !ariaSelected.containsMatchIn(tag)) continue
            partnerAltIn(optionBlock(html, matches, index))?.let { return it }
        }
        // 회선 목록(`button.phoneLine`)처럼 한 줄마다 로고를 그리는 화면의 보조 확인.
        // 여러 회선의 로고가 함께 있으면 지금 회선 것을 고를 수 없으므로 하나뿐일 때만 쓴다
        val lineLogos = secondaryPartnerClasses
            .flatMap { className -> markupsOfClass(html, className) }
            .mapNotNull { partnerAltIn(it) }
            .distinct()
        lineLogos.singleOrNull()?.let { return it }
        // 마지막으로, 화면 안의 사업자 이름 같은 alt가 하나뿐이면 그것
        val all = imageAlt.findAll(html).mapNotNull { partnerNameOfAlt(it.groupValues[1]) }.distinct().toList()
        return all.singleOrNull()
    }

    /** 지금 회선 카드의 사업자 로고를 담는 요소 (v1.1.5 실측 순서) */
    private val currentPartnerClasses = listOf("my-menu-plan-info", "company-logo-wrap", "my-menu-plan-logo")

    /** 회선 목록 줄마다 로고를 그리는 요소. 지금 회선 것을 고를 수 없어 보조로만 본다 */
    private val secondaryPartnerClasses = listOf("titleLabel", "imgWrap")

    /**
     * 클래스 이름으로 요소의 시작 태그를 찾아 그 요소 전체를 돌려준다. 사이트 마크업이 조금 달라도
     * (같은 클래스가 div·span·img 어디에 붙어도) 로고를 담은 범위를 얻으려고 쓴다.
     */
    private fun markupsOfClass(html: String, className: String): List<String> {
        val regex = Regex(
            """<([a-zA-Z][\w-]*)\b[^>]*\bclass\s*=\s*"[^"]*(?<![\w-])${Regex.escape(className)}(?![\w-])[^"]*"[^>]*>""",
        )
        return regex.findAll(html).mapNotNull { elementMarkup(html, it.range.first) }.toList()
    }

    /**
     * 화면 전체에서 그 회선의 통신사 이름만 찾는다 (v1.1.4). 회선 목록을 만드는 [parseLines]는
     * 헤더 줄에 회선 구분값(seq)이 다 있으면 본문 회선 버튼을 읽지 않고 끝나므로, 사업자 이름을
     * 찾을 때는 본문까지 직접 훑는다. 번호가 있으면 번호로, 없으면 seq로 그 회선을 찾는다.
     */
    fun findPartnerName(html: String, phoneMasked: String?, seq: String): String? {
        if (phoneMasked.isNullOrBlank() && seq.isBlank()) return null
        // 1) 회선 변경 버튼(changeCircuit)마다 그 요소 안의 사업자 로고를 본다.
        // 헤더 줄과 본문 줄이 같은 seq를 쓰면 한쪽만 골라 읽는 parseLinesWithoutLi와 달리 모두 확인한다
        val calls = circuitCall.findAll(html).toList()
        for ((index, call) in calls.withIndex()) {
            val seqMatches = seq.isNotBlank() && call.groupValues[1].trim() == seq
            val nextStart = calls.getOrNull(index + 1)?.range?.first ?: html.length
            val end = minOf(html.length, call.range.last + 600, nextStart).coerceAtLeast(call.range.last + 1)
            val after = html.substring(call.range.last + 1, end)
            val phoneMatches = !phoneMasked.isNullOrBlank() && maskedNumberIn(after) == phoneMasked
            if (!seqMatches && !phoneMatches) continue
            partnerAltIn(after)?.let { return it }
        }
        // 2) 회선 변경 호출이 없는 마크업이면 회선 줄(`my-menu-line-option`) 안의 로고를 본다
        val options = optionTag.findAll(html).toList()
        for ((index, match) in options.withIndex()) {
            val tag = match.value
            val block = optionBlock(html, options, index)
            val number = decode(attr(tag, "data-number")) ?: maskedNumberIn(block)
            val seqMatches = seq.isNotBlank() &&
                (seqFromTag(tag) == seq || circuitCall.find(block)?.groupValues?.get(1)?.trim() == seq)
            val phoneMatches = !phoneMasked.isNullOrBlank() && number == phoneMasked
            if (!seqMatches && !phoneMatches) continue
            partnerAltIn(block)?.let { return it }
        }
        return null
    }

    /**
     * 회선 요소 안에 그린 사업자 로고(`<img alt="핀다이렉트">`)의 alt 글자.
     * 사업자 이름이 아닌 alt(대표번호·로고·배너 문구 등)는 [partnerNameOfAlt]가 걸러 낸다.
     */
    private fun partnerAltIn(block: String): String? =
        imageAlt.findAll(block).mapNotNull { partnerNameOfAlt(it.groupValues[1]) }.firstOrNull()

    /** `<img … alt="…" …>`. src가 앞에 오든 alt가 앞에 오든 같은 태그 안이면 읽는다 */
    private val imageAlt = Regex("""<img\b[^>]*\balt\s*=\s*["']([^"']*)["'][^>]*>""", RegexOption.IGNORE_CASE)

    /**
     * 사업자 이름으로 쓸 수 있는 alt인지. 사업자 로고가 아닌 이미지(배너·아이콘·푸터 로고)의 alt와
     * 대표번호 같은 화면 표시를 걸러 낸다.
     *
     * v1.1.5: 브랜드 표기가 `KT M모바일`·`U+유모바일`·`SK 7모바일`처럼 공백·`+`·영문·숫자가 섞이는
     * 알뜰폰 사업자가 있어, 한글 이름만 받던 규칙을 완화했다.
     *
     * v1.4.5: `(주)`, `&`, `·`, `-`, `_`가 들어간 이름(`KT M&S`, `(주)스테이지파이브`)과 영문만 있는
     * 이름(`PINDIRECT`)도 사업자 이름으로 읽는다. 대신 파일 이름(`Pindirect_new.png`), 전화번호
     * (`010-23**-*933`), 배너·로고 문구는 계속 뺀다.
     */
    private fun partnerNameOfAlt(alt: String?): String? {
        val text = decode(alt) ?: return null
        // 공백은 이름 안에 있을 수 있어 세지 않고, 숫자는 이어지는 번호만 거른다
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.length !in 2..24) return null
        // 파일 이름·경로는 사업자 이름이 아니다 (Pindirect_new.png, /web/logo/shake.jpg)
        if (compact.any { it == '.' || it == '/' || it == '\\' }) return null
        // 마스킹된 번호(010-23**-*933)는 사업자 이름이 아니다
        if (compact.contains('*')) return null
        // 한글·영문이 하나도 없으면(숫자·기호만) 이름이 아니다 (전화번호 010-1234-5678 등)
        if (compact.none { it.isLetter() }) return null
        // 한글·영문·숫자와 이름에 쓸 수 있는 기호(`+`·`&`·`·`·`-`·`_`·괄호)만 이름 글자로 본다 (경로·문장부호 제외)
        if (compact.any { !(it.isLetter() || it in '0'..'9' || it in "+&\u00b7-_()") }) return null
        // 영문만 있는 이름은 브랜드 표기(PINDIRECT, KT M&S)다. 화면 요소의 id·class(close-btn, new_logo)는
        // 대문자가 없어 여기서 걸린다
        if (compact.none { it in '가'..'힣' } && compact.none { it in 'A'..'Z' }) return null
        // "30GB", "2026"처럼 숫자가 이어지면 사업자 이름이 아니다 ("SK 7모바일"의 한 자리 숫자는 통과)
        if (Regex("""\d{2,}""").containsMatchIn(compact)) return null
        if (nonPartnerAlt.containsMatchIn(compact)) return null
        if (nonPartnerAltEn.containsMatchIn(compact)) return null
        return text
    }

    /** 사업자 이름이 아닌 alt에 흔히 쓰이는 말 */
    private val nonPartnerAlt = Regex(
        "대표번호|로고|이미지|배너|아이콘|마이알뜰폰|알뜰폰|회선|요금제|사용량|안내|알림|공지|이벤트|혜택|성공|실패|오류|확인|닫기|열기|더보기|메뉴|검색|로딩|점검|" +
            "logo|image|banner|icon|fail|error|loading",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 영문만 있는 화면 요소 문구 (v1.4.5). 이름 안의 글자와 섞이지 않게 단어 경계로 본다
     * ("Pindirect"의 "irect" 같은 부분이 걸리지 않게).
     */
    private val nonPartnerAltEn = Regex(
        """(?<![A-Za-z0-9])(new|img|btn|button|default|photo|arrow|close|open|search|menu|check|edit|delete|plus|minus|next|prev)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * `my-menu-line-option` 줄 하나의 안쪽 HTML. 태그 이름이 li·button·div 어느 것이든
     * 그 태그의 닫는 태그에서 끝내고, 다음 줄이 먼저 오면 그 앞에서 끝낸다 (페이지마다 수백 KB라 범위를 좁힌다).
     */
    private fun optionBlock(html: String, matches: List<MatchResult>, index: Int): String {
        val match = matches[index]
        val name = match.groupValues[1]
        val start = match.range.last + 1
        val nextStart = matches.getOrNull(index + 1)?.range?.first ?: html.length
        val close = html.indexOf("</$name", start)
        val end = if (close in start until nextStart) close else nextStart
        return html.substring(start, minOf(maxOf(end, start), start + 2000))
    }

    /** [tagStart]에서 시작하는 요소 전체(시작 태그부터 닫는 태그까지). 닫는 태그를 못 찾으면 2000자까지 */
    private fun elementMarkup(html: String, tagStart: Int): String? {
        if (tagStart !in html.indices) return null
        val tagEnd = html.indexOf('>', tagStart).takeIf { it >= 0 } ?: return null
        val name = Regex("""<([a-zA-Z][\w-]*)""").find(html.substring(tagStart, tagEnd + 1))?.groupValues?.get(1)
            ?: return null
        if (name.lowercase(Locale.ROOT) in voidTags) return html.substring(tagStart, tagEnd + 1)
        val close = html.indexOf("</$name", tagEnd).takeIf { it >= 0 }
            ?: return html.substring(tagStart, minOf(html.length, tagEnd + 2000))
        return html.substring(tagStart, minOf(html.length, close + name.length + 3))
    }

    /** [tagStart] 요소를 감싼 바깥 요소 전체. 못 찾으면 null */
    private fun enclosingMarkup(html: String, tagStart: Int): String? {
        val parentStart = html.lastIndexOf('<', tagStart - 1).takeIf { it >= 0 } ?: return null
        return elementMarkup(html, parentStart)
    }

    /** 닫는 태그 없이 끝나는 태그 */
    private val voidTags = setOf("img", "input", "br", "hr", "meta", "link", "source", "path", "area", "base", "col")

    /**
     * 이 회선 요소 안에 그려진 번호 글자. 뒤에 오는 다른 요소의 `data-number` 속성(다음 회선 번호)은 쓰지 않는다
     * (남의 번호를 쓰면 그 회선의 seq가 다른 회선에 붙어, 고른 회선이 아닌 사용량을 보여 주게 된다).
     */
    private fun maskedNumberIn(after: String): String? {
        val number = maskedPhone.find(after) ?: return null
        val attrAt = after.indexOf("data-number=")
        return if (attrAt in 0 until number.range.first) null else number.value
    }

    // ---------------------------------------------------------------- 사용량

    private val rangeText = Regex("""class="range"[^>]*>\s*([^<]+?)\s*<""")

    private fun parsePeriod(html: String): Pair<String?, String?> {
        val range = rangeText.find(html)?.groupValues?.get(1) ?: return null to null
        val parts = range.split("~").map { it.trim() }
        if (parts.size != 2) return null to null
        return parts[0] to parts[1]
    }

    /** `<strong class="info_label">총 제공량</strong> … <span class="info_value">20.00GB</span>` */
    private fun infoValue(html: String, label: String): String? = Regex(
        """info_label">\s*${Regex.escape(label)}\s*</strong>\s*<span class="info_value[^"]*">\s*([^<]*?)\s*<"""
    ).find(html)?.groupValues?.get(1)

    private class QuotaTexts(val remaining: String?, val used: String?, val total: String?)

    /** 진행 막대 한 줄(음성·영상·문자)의 남음/사용/제공 글자를 이름별로 모은다 */
    private fun progressChunks(html: String): Map<String, QuotaTexts> {
        val out = mutableMapOf<String, QuotaTexts>()
        val parts = html.split("""class="progress_item"""")
        for (part in parts.drop(1)) {
            val label = firstMatch(part, Regex("""progress_label">\s*([^<]+?)\s*<"""))?.groupValues?.get(1) ?: continue
            if (label in out) continue
            out[label] = QuotaTexts(
                remaining = firstMatch(part, Regex("""progress_remaining">\s*([^<]*?)\s*<"""))?.groupValues?.get(1),
                used = firstMatch(part, Regex("""info_used">\s*([^<]*?)\s*<"""))?.groupValues?.get(1),
                total = firstMatch(part, Regex("""info_total">\s*([^<]*?)\s*<"""))?.groupValues?.get(1),
            )
        }
        return out
    }

    /**
     * 한 종류의 제공량. "기본제공"이면 무제한(요금제에 포함, 따로 세지 않음)이다.
     * 총 제공량이 비어 있으면 "남음 + 사용"으로 계산한다 (사이트가 한쪽만 주는 경우).
     */
    private fun quotaOf(texts: QuotaTexts, parse: (String) -> Long?): Quota? {
        val remainingText = texts.remaining?.removeSuffix("남음")?.trim()
        if (isUnlimited(texts.total) || isUnlimited(texts.used) || isUnlimited(remainingText)) {
            // 무제한이어도 사이트가 쓴 양을 숫자로 주면 그 값을 남긴다 ("0분 사용"으로 지어내지 않는다)
            val used = texts.used?.takeUnless(::isUnlimited)?.let(parse)
            return Quota(
                total = 0,
                used = used ?: 0,
                unlimited = true,
                usedKnown = used != null,
            )
        }
        val used = texts.used?.let(parse) ?: 0L
        val total = texts.total?.let(parse) ?: remainingText?.let(parse)?.let { used + it } ?: return null
        // 0분·0건으로 내려오는 항목은 요금제에 없는 것이라 화면에 줄을 만들지 않는다
        if (total <= 0 && used <= 0) return null
        return Quota(total = total, used = used)
    }

    /** 데이터 총량·사용량. 총량이 "기본제공"/"무제한"이면 무제한, 숫자가 없으면 null */
    private fun dataQuota(total: String?, used: String?): Quota? {
        if (total.isNullOrBlank()) return null
        if (isUnlimited(total)) {
            // 총량은 무제한이어도 쓴 양은 숫자로 오는 경우가 있어 그대로 남긴다
            val usedKb = used?.takeUnless(::isUnlimited)?.let(::sizeToKb)
            return Quota(total = 0, used = usedKb ?: 0, unlimited = true, usedKnown = usedKb != null)
        }
        val totalKb = sizeToKb(total) ?: return null
        val usedKb = used?.takeUnless(::isUnlimited)?.let(::sizeToKb) ?: 0L
        return Quota(total = totalKb, used = usedKb)
    }

    private fun isUnlimited(text: String?): Boolean =
        text != null && (text.contains("기본제공") || text.contains("무제한"))

    // ---------------------------------------------------------------- 단위 읽기

    private val sizePart = Regex("""([\d.]+)\s*(TB|GB|MB|KB|B)?""")
    private val durationPart = Regex("""(\d+)\s*(시간|분|초)""")
    private val countPart = Regex("""(\d+)\s*건""")

    /**
     * 용량을 KB로. 단위가 없으면 GB로 본다 (사용량 조각의 data-free-min-cur-p가 "20.00"처럼 GB 숫자만 온다).
     * 사이트는 소수 둘째 자리까지 주므로 KB로 바꿔 정수로 보관한다.
     */
    fun sizeToKb(text: String, defaultUnit: String = "GB"): Long? {
        val match = sizePart.find(text) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].ifEmpty { defaultUnit }
        val kb = when (unit) {
            "TB" -> value * 1024 * 1024 * 1024
            "GB" -> value * 1024 * 1024
            "MB" -> value * 1024
            "KB" -> value
            else -> value / 1024
        }
        return kb.roundToLong()
    }

    /** "3시간20분0초" → 12000. 숫자가 하나도 없으면 null */
    fun durationSeconds(text: String): Long? {
        var total = 0L
        var matched = false
        for (match in durationPart.findAll(text)) {
            val value = match.groupValues[1].toLongOrNull() ?: continue
            total += when (match.groupValues[2]) {
                "시간" -> value * 3600
                "분" -> value * 60
                else -> value
            }
            matched = true
        }
        return if (matched) total else null
    }

    /** "100건" → 100 */
    fun countValue(text: String): Long? =
        countPart.find(text)?.groupValues?.get(1)?.toLongOrNull()
            ?: Regex("""\d+""").find(text)?.value?.toLongOrNull()

    // ---------------------------------------------------------------- 공통

    private fun attr(tag: String, name: String): String? =
        firstMatch(tag, Regex("""\b${Regex.escape(name)}\s*=\s*["']([^"']*)["']"""))?.groupValues?.get(1)

    private fun attrValue(html: String, name: String): String? =
        firstMatch(html, Regex("""\b${Regex.escape(name)}="([^"]*)""""))?.groupValues?.get(1)?.trim()

    private fun spanText(block: String, className: String): String? =
        firstMatch(block, Regex("""class="[^"]*\b${Regex.escape(className)}\b[^"]*"[^>]*>\s*([^<]*?)\s*<"""))
            ?.groupValues?.get(1)

    private fun firstMatch(text: String, regex: Regex): MatchResult? = regex.find(text)

    /** HTML 엔티티 최소 처리 (&amp; &lt; &gt; &quot; &#39; &nbsp;) */
    private fun decode(text: String?): String? = text
        ?.replace("&amp;", "&")
        ?.replace("&lt;", "<")
        ?.replace("&gt;", ">")
        ?.replace("&quot;", "\"")
        ?.replace("&#39;", "'")
        ?.replace("&nbsp;", " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
