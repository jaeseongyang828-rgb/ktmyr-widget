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
 * - 사용량 조각: `#usageArc`의 `data-free-min-cur-p`(총량)·`data-free-min-use-p`(사용량),
 *   총 제공량/사용량/잔여량, 그리고 음성·영상·문자 각각의 남음/사용/제공
 *
 * 사이트가 마크업을 조금 바꿔도 읽히도록 클래스 이름과 속성 이름으로 찾는다.
 * 안드로이드에 의존하지 않아 단위 테스트로 확인한다.
 */
object KtmyrParser {

    private val apiDateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)

    /** 로그인 화면(아이디 입력 칸)이 내려왔는지. 이때는 세션이 끝난 것이다 */
    fun looksLikeLoginPage(html: String): Boolean =
        html.contains("id=\"mbrId\"") || html.contains("comLoginForm.do")

    /**
     * 회선 목록. `<li class="my-menu-line-option">`마다 seq·번호·요금제·대표번호 여부를 읽고,
     * 지금 세션의 회선(is-selected)을 표시한다. 목록이 없으면 빈 목록.
     */
    fun parseLines(html: String): List<LineItem> {
        val items = lineItem.findAll(html).mapNotNull { parseLineBlock(it.value) }.toList()
        if (items.isNotEmpty()) return items
        // 마크업이 li 없이 바뀐 경우에도 changeCircuit 호출과 그 앞의 data-number로 찾아본다
        return parseLinesWithoutLi(html)
    }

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
    private val circuitCall = Regex("""changeCircuit\(\s*'([^']+)'\s*,\s*'([YN]?)'\s*\)""")
    private val liTag = Regex("""<li\b[^>]*>""")

    private fun parseLineBlock(block: String): LineItem? {
        val call = circuitCall.find(block) ?: return null
        val tag = liTag.find(block)?.value.orEmpty()
        return LineItem(
            line = UsageLine(
                seq = call.groupValues[1],
                phoneMasked = decode(attr(tag, "data-number") ?: spanText(block, "my-menu-line-option-number")),
                planName = decode(spanText(block, "my-menu-line-option-plan")),
                primary = tag.contains("is-primary"),
                authenticated = call.groupValues[2] != "N",
            ),
            selected = tag.contains("is-selected"),
        )
    }

    private fun parseLinesWithoutLi(html: String): List<LineItem> {
        val out = mutableListOf<LineItem>()
        val seen = mutableSetOf<String>()
        for (call in circuitCall.findAll(html)) {
            val seq = call.groupValues[1]
            if (!seen.add(seq)) continue
            val before = html.substring(maxOf(0, call.range.first - 600), call.range.first)
            val after = html.substring(call.range.last + 1, minOf(html.length, call.range.last + 600))
            val number = lastMatch(before, Regex("""data-number="([^"]*)""""))?.groupValues?.get(1)
                ?: firstMatch(after, Regex("""my-menu-line-option-number">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                // "내 회선 정보" 화면의 회선 버튼(`<strong class="phone">010-…</strong>`)
                ?: firstMatch(after, Regex("""class="phone">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
            val plan = lastMatch(before, Regex("""my-menu-line-option-plan">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                ?: firstMatch(after, Regex("""my-menu-line-option-plan">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
                // "내 회선 정보" 화면의 요금제(`<span class="product prd4">…</span>`)
                ?: firstMatch(after, Regex("""class="product[^"]*">\s*([^<]*?)\s*<"""))?.groupValues?.get(1)
            val tag = tagBeforeNumber(before)
            out += LineItem(
                line = UsageLine(
                    seq = seq,
                    phoneMasked = decode(number),
                    planName = decode(plan),
                    primary = tag.contains("is-primary"),
                    authenticated = call.groupValues[2] != "N",
                ),
                selected = tag.contains("is-selected"),
            )
        }
        return out
    }

    /**
     * li가 없을 때: 이 회선을 감싸는 시작 태그(예: `<div class="line_row is-selected" data-number=…>`).
     * data-number 바로 앞의 '<'부터 잘라 쓴다.
     */
    private fun tagBeforeNumber(before: String): String {
        val dataAttr = before.lastIndexOf("data-number=")
        val cut = if (dataAttr >= 0) dataAttr else before.length
        val open = before.lastIndexOf('<', cut)
        return if (open >= 0) before.substring(open) else ""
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
        firstMatch(tag, Regex("""\b${Regex.escape(name)}="([^"]*)""""))?.groupValues?.get(1)

    private fun attrValue(html: String, name: String): String? =
        firstMatch(html, Regex("""\b${Regex.escape(name)}="([^"]*)""""))?.groupValues?.get(1)?.trim()

    private fun spanText(block: String, className: String): String? =
        firstMatch(block, Regex("""class="[^"]*\b${Regex.escape(className)}\b[^"]*"[^>]*>\s*([^<]*?)\s*<"""))
            ?.groupValues?.get(1)

    private fun firstMatch(text: String, regex: Regex): MatchResult? = regex.find(text)

    private fun lastMatch(text: String, regex: Regex): MatchResult? = regex.findAll(text).lastOrNull()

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
