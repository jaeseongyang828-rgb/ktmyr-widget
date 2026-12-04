package io.github.jaeseongyang828.ktmyrwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * ktmyr.com 마이페이지가 실제로 내려준 HTML 조각을 개인정보만 지워서 쓴 예시로 파서를 확인한다.
 * (회선 목록은 마이페이지 홈의 헤더 드롭다운, 사용량은 getUsed.thym 응답)
 */
class KtmyrParserTest {

    // ------------------------------------------------------------ 회선 목록

    private val linesHtml = """
        <ul class="my-menu-line-list" id="my-menu-line-list-layer" role="listbox">
          <li role="option" class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933" tabindex="-1" aria-selected="true" onclick="changeCircuit('4', 'Y')">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              <span class="my-menu-line-option-number">010-23**-*933</span>
            </span>
            <span class="my-menu-line-check" aria-hidden="true"></span>
          </li>
          <li role="option" class="my-menu-line-option  " data-number="010-57**-*717" tabindex="-1" onclick="changeCircuit('0', 'Y')">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              <span class="my-menu-line-option-number">010-57**-*717</span>
            </span>
          </li>
          <li role="option" class="my-menu-line-option  " data-number="010-77**-*800" tabindex="-1" onclick="changeCircuit('1', 'Y')">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
              <span class="my-menu-line-option-number">010-77**-*800</span>
            </span>
          </li>
          <li role="option" class="my-menu-line-option  " data-number="010-59**-*662" tabindex="-1" onclick="changeCircuit('2', 'Y')">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">쉐이크 5G 200GB+_밀리의서재</span>
              <span class="my-menu-line-option-number">010-59**-*662</span>
            </span>
          </li>
          <li role="option" class="my-menu-line-option  is-disabled" data-number="010-83**-*300" tabindex="-1" onclick="changeCircuit('3', 'N')">
            <span class="my-menu-line-option-info">
              <span class="my-menu-line-option-plan">5G든든한200분10G</span>
              <span class="my-menu-line-option-number">010-83**-*300</span>
            </span>
          </li>
        </ul>
    """.trimIndent()

    @Test
    fun `회선 목록에서 seq와 번호와 요금제를 읽는다`() {
        val items = KtmyrParser.parseLines(linesHtml)

        assertEquals(listOf("4", "0", "1", "2", "3"), items.map { it.line.seq })
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertEquals("[K] 5G 25GB_M", items[2].line.planName)
        assertEquals("쉐이크 5G 200GB+_밀리의서재", items[3].line.planName)
    }

    @Test
    fun `지금 세션의 회선과 대표번호, 회선 인증 여부를 표시한다`() {
        val items = KtmyrParser.parseLines(linesHtml)

        assertTrue(items[0].selected)
        assertTrue(items[0].line.primary)
        assertFalse(items[1].selected)
        assertFalse(items[1].line.primary)
        // 마지막 회선은 회선 인증이 안 돼 있어서 사이트가 조회를 막는다 (changeCircuit('3', 'N'))
        assertFalse(items[4].line.authenticated)
        assertTrue(items[1].line.authenticated)
    }

    @Test
    fun `li 없이 바뀐 마크업에서도 changeCircuit과 data-number로 찾는다`() {
        val html = """
            <div class="line_row" data-number="010-11**-*111"><button onclick="changeCircuit('7', 'Y')">요금제 A</button></div>
            <div class="line_row is-selected" data-number="010-22**-*222"><button onclick="changeCircuit('8', 'Y')">요금제 B</button></div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("7", "8"), items.map { it.line.seq })
        assertEquals("010-11**-*111", items[0].line.phoneMasked)
        assertFalse(items[0].selected)
        assertTrue(items[1].selected)
    }

    @Test
    fun `내 회선 정보 화면의 회선 버튼 모양도 읽는다`() {
        // /fe/mypage/cont/mypageContView.do 의 회선 변경 목록 (li 없이 div > button)
        val html = """
            <div onclick="changeCircuit('4', 'Y')">
              <button type="button" class="phoneLine" aria-selected="true">
                <span class="colorLabel">대표번호</span>
                <span class="labelGroup">
                  <span class="product prd4">L.POINT 스마트</span>
                  <strong class="phone">010-23**-*933</strong>
                </span>
              </button>
            </div>
            <div onclick="changeCircuit('1', 'Y')">
              <button type="button" class="phoneLine" aria-selected="false">
                <span class="labelGroup">
                  <span class="product prd1">[K] 5G 25GB_M</span>
                  <strong class="phone">010-77**-*800</strong>
                </span>
              </button>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("4", "1"), items.map { it.line.seq })
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertEquals("[K] 5G 25GB_M", items[1].line.planName)
    }

    @Test
    fun `회선 목록이 없으면 빈 목록`() {
        assertTrue(KtmyrParser.parseLines("<html><body>로그인이 필요합니다</body></html>").isEmpty())
    }

    // ------------------------------------------------------------ 사용량

    /** 25GB 요금제 회선: 음성·문자는 기본제공, 영상통화는 따로 1시간40분 */
    private val used25Gb = """
        <div data-module="loading_wrap" id="myusedArea" style="height:100%;">
          <div data-module="date_nav_month">
            <button type="button" name="usedPeriod" class="btn_prev" month="202611"></button>
            <div class="date_info">
              <strong class="month">2026년 12월</strong>
              <span class="range">2026.12.01 ~ 2026.12.31</span>
            </div>
            <button type="button" name="usedPeriod" class="btn_next  disabled" disabled="disabled"></button>
          </div>
          <div class="usage_chart_wrapper">
            <div class="chart_container">
              <svg class="usage_chart_svg" width="158" height="158" viewBox="0 0 158 158">
                <path id="usageArc" d="M 79 6 A 73 73 0 0 0 79 152 A 73 73 0 0 0 79 6" stroke-dasharray="0 1000"
                      data-free-min-cur-p="25.00" data-free-min-use-p="0.03"></path>
              </svg>
              <div class="chart_center_label">
                <strong class="label_title">데이터 잔여량</strong>
                <div class="label_value">
                  <span class="value_number" id="dataRemaining">25.00</span>
                  <span class="value_unit">GB</span>
                </div>
              </div>
            </div>
            <div class="data_info_list">
              <div class="data_info_item">
                <strong class="info_label">총 제공량</strong>
                <span class="info_value">25.00GB</span>
              </div>
              <div class="data_info_item">
                <strong class="info_label">사용량</strong>
                <span class="info_value">0.03GB</span>
              </div>
              <div class="data_info_item">
                <strong class="info_label">잔여량</strong>
                <span class="info_value primary">24.97GB</span>
              </div>
            </div>
          </div>
          <div class="usage_progress_list">
            <div class="progress_item">
              <div class="progress_left">
                <strong class="progress_label">음성</strong>
                <span class="progress_remaining">기본제공</span>
              </div>
              <div class="progress_right">
                <div class="progress_info">
                  <span class="info_used">기본제공</span>
                  <span class="info_total">기본제공</span>
                </div>
              </div>
            </div>
            <div class="progress_item">
              <div class="progress_left">
                <strong class="progress_label">영상</strong>
                <span class="progress_remaining">1시간40분0초 남음</span>
              </div>
              <div class="progress_right">
                <div class="progress_info">
                  <span class="info_used">0초 사용</span>
                  <span class="info_total">1시간40분0초 제공</span>
                </div>
              </div>
            </div>
            <div class="progress_item">
              <div class="progress_left">
                <strong class="progress_label">문자</strong>
                <span class="progress_remaining">기본제공</span>
              </div>
              <div class="progress_right">
                <div class="progress_info">
                  <span class="info_used">기본제공</span>
                  <span class="info_total">기본제공</span>
                </div>
              </div>
            </div>
          </div>
        </div>
    """.trimIndent()

    /** 20GB 요금제 회선: 음성 200분·문자 100건이 숫자로 내려오고 영상통화는 없음(0초) */
    private val used20Gb = """
        <div id="myusedArea">
          <div class="date_info"><span class="range">2026.12.01 ~ 2026.12.31</span></div>
          <path id="usageArc" data-free-min-cur-p="20.00" data-free-min-use-p="0.00"></path>
          <div class="usage_progress_list">
            <div class="progress_item">
              <div class="progress_left"><strong class="progress_label">음성</strong><span class="progress_remaining">3시간20분0초 남음</span></div>
              <div class="progress_right"><div class="progress_info">
                <span class="info_used">0초 사용</span><span class="info_total">3시간20분0초 제공</span>
              </div></div>
            </div>
            <div class="progress_item">
              <div class="progress_left"><strong class="progress_label">영상</strong><span class="progress_remaining">0초 남음</span></div>
              <div class="progress_right"><div class="progress_info">
                <span class="info_used">0초 사용</span><span class="info_total">0초 제공</span>
              </div></div>
            </div>
            <div class="progress_item">
              <div class="progress_left"><strong class="progress_label">문자</strong><span class="progress_remaining">100건 남음</span></div>
              <div class="progress_right"><div class="progress_info">
                <span class="info_used">0건 사용</span><span class="info_total">100건 제공</span>
              </div></div>
            </div>
          </div>
        </div>
    """.trimIndent()

    @Test
    fun `사용량 조각에서 기간과 데이터 총량·사용량을 읽는다`() {
        val used = KtmyrParser.parseUsed(used25Gb)!!

        assertEquals("2026.12.01", used.periodStart)
        assertEquals("2026.12.31", used.periodEnd)
        assertEquals(25L * 1024 * 1024, used.data!!.total)
        // 0.03GB = 31457.28KB → KB 정수로
        assertEquals(31457L, used.data!!.used)
        assertEquals(false, used.data!!.unlimited)
    }

    @Test
    fun `음성과 문자는 기본제공이면 무제한으로 읽는다`() {
        val used = KtmyrParser.parseUsed(used25Gb)!!

        // 사이트가 "기본제공"만 주고 쓴 양은 안 줘서 usedKnown = false
        assertEquals(Quota(0, 0, unlimited = true, usedKnown = false), used.voice)
        assertEquals(Quota(0, 0, unlimited = true, usedKnown = false), used.sms)
    }

    @Test
    fun `영상통화는 음성에 더하지 않고 따로 읽는다`() {
        val used = KtmyrParser.parseUsed(used25Gb)!!

        // 1시간40분 = 6000초, 사용 0초
        assertEquals(Quota(6000, 0), used.video)
        // 음성은 무제한 그대로 (영상이 섞이지 않는다)
        assertEquals(true, used.voice!!.unlimited)
    }

    @Test
    fun `숫자로 내려온 음성·문자를 초와 건으로 바꾼다`() {
        val used = KtmyrParser.parseUsed(used20Gb)!!

        assertEquals(Quota(12000, 0), used.voice)
        assertEquals(Quota(100, 0), used.sms)
        // 0초로 내려온 영상통화는 요금제에 없는 것이라 줄을 만들지 않는다
        assertNull(used.video)
    }

    @Test
    fun `데이터가 무제한이면 unlimited로 읽는다`() {
        // 총량은 무제한이어도 쓴 양은 숫자로 와서 함께 남긴다
        val html = """<div id="myusedArea"><path id="usageArc" data-free-min-cur-p="기본제공" data-free-min-use-p="12.5"></path></div>"""
        val used = KtmyrParser.parseUsed(html)!!
        assertEquals(Quota(0, 13107200L, unlimited = true), used.data)
        assertEquals(true, used.data!!.usedKnown)

        val 무제한 = """<div id="myusedArea"><path id="usageArc" data-free-min-cur-p="무제한" data-free-min-use-p="0"></path></div>"""
        assertEquals(true, KtmyrParser.parseUsed(무제한)!!.data!!.unlimited)
    }

    @Test
    fun `무제한이어도 쓴 양이 숫자로 오면 그 값을 남긴다`() {
        // 음성: 전체는 기본제공(무제한)인데 쓴 양은 12분으로 오는 요금제
        val html = """
            <div id="myusedArea">
              <div class="progress_item">
                <strong class="progress_label">음성</strong>
                <span class="progress_remaining">기본제공</span>
                <span class="info_used">12분 사용</span><span class="info_total">기본제공</span>
              </div>
            </div>
        """.trimIndent()
        val used = KtmyrParser.parseUsed(html)!!

        assertEquals(Quota(total = 0, used = 720, unlimited = true, usedKnown = true), used.voice)
        assertEquals("12분", UsageFormat.voiceUsed(used.voice))
    }

    @Test
    fun `사용량 표시가 없으면 null`() {
        assertNull(KtmyrParser.parseUsed("""<div id="myusedArea">점검 중입니다</div>"""))
    }

    @Test
    fun `로그인 화면인지 알아본다`() {
        assertTrue(KtmyrParser.looksLikeLoginPage("""<input type="text" id="mbrId" name="mbrId" />"""))
        assertTrue(KtmyrParser.looksLikeLoginPage("""document.location.href = "/fe/mypage/com/comLoginForm.do";"""))
        assertFalse(KtmyrParser.looksLikeLoginPage("""<ul class="my-menu-line-list"></ul>"""))
    }

    @Test
    fun `스냅샷으로 바꾸면 남은 날과 회선 정보가 붙는다`() {
        val line = UsageLine(seq = "1", phoneMasked = "010-77**-*800", planName = "[K] 5G 25GB_M", primary = false)
        val used = KtmyrParser.parseUsed(used25Gb)!!
        val fetchedAt = Instant.parse("2026-12-05T02:00:00Z")
        val snapshot = used.toSnapshot(line, fetchedAt, ZoneId.of("Asia/Seoul"))

        assertEquals("010-77**-*800", snapshot.phoneMasked)
        assertEquals("[K] 5G 25GB_M", snapshot.planName)
        // 12/5 → 12/31 = 26일 남음
        assertEquals(26, snapshot.remainDays)
        assertEquals(used.data, snapshot.data)
        assertEquals(used.video, snapshot.video)
    }

    // ------------------------------------------------------------ 단위 읽기

    @Test
    fun `용량 글자를 KB로 바꾼다`() {
        assertEquals(25L * 1024 * 1024, KtmyrParser.sizeToKb("25.00GB"))
        // 단위가 없으면 GB (getUsed의 data-free-min-cur-p가 "20.00"처럼 온다)
        assertEquals(20L * 1024 * 1024, KtmyrParser.sizeToKb("20.00"))
        assertEquals(500L * 1024, KtmyrParser.sizeToKb("500MB"))
        assertEquals(1024L * 1024 * 1024, KtmyrParser.sizeToKb("1TB"))
        assertEquals(300L, KtmyrParser.sizeToKb("300KB"))
        assertNull(KtmyrParser.sizeToKb("기본제공"))
    }

    @Test
    fun `시간 글자를 초로 바꾼다`() {
        assertEquals(12000L, KtmyrParser.durationSeconds("3시간20분0초 제공"))
        assertEquals(6000L, KtmyrParser.durationSeconds("1시간40분0초"))
        assertEquals(0L, KtmyrParser.durationSeconds("0초"))
        assertEquals(90L, KtmyrParser.durationSeconds("1분30초"))
        assertNull(KtmyrParser.durationSeconds("기본제공"))
    }

    @Test
    fun `건수를 읽는다`() {
        assertEquals(100L, KtmyrParser.countValue("100건 제공"))
        assertEquals(0L, KtmyrParser.countValue("0건"))
    }

    @Test
    fun `사이트와 같은 표기로 바꾼다`() {
        assertEquals("2.9 GB", UsageFormat.dataKb(3044253))
        assertEquals("831 MB", UsageFormat.dataKb(3044253 - 2192504))
        assertEquals("1023 MB", UsageFormat.dataKb(1024L * 1024 - 100))
        assertEquals("1.0 GB", UsageFormat.dataKb(1024L * 1024))
        assertEquals("58분", UsageFormat.voiceMinutes(3484))
        assertEquals("59건", UsageFormat.smsCount(59))
        // 무제한은 숫자 대신 "무제한"
        val unlimited = Quota(0, 0, unlimited = true, usedKnown = false)
        assertEquals("무제한", UsageFormat.dataRemaining(unlimited))
        assertEquals("무제한", UsageFormat.voiceRemaining(unlimited))
        assertEquals("무제한", UsageFormat.smsRemaining(unlimited))
        // 쓴 양을 사이트가 안 줬으면 숫자를 지어내지 않는다
        assertNull(UsageFormat.dataUsed(unlimited))
        assertNull(UsageFormat.voiceUsed(unlimited))
        // 줬으면 무제한이어도 그 값을 쓴다
        assertEquals("12분", UsageFormat.voiceUsed(Quota(0, 720, unlimited = true)))
        assertEquals("5건", UsageFormat.smsUsed(Quota(0, 5, unlimited = true)))
        // 사용량 표기 (화면·위젯에서 "XX 사용"으로 쓴다)
        // 쓴 양이 1MB보다 적으면 MB로, 그보다 많으면 GB 두 자리로
        assertEquals("30.7 MB", UsageFormat.dataUsed(Quota(25L * 1024 * 1024, 31457)))
        assertEquals("12.50 GB", UsageFormat.dataUsed(Quota(25L * 1024 * 1024, 13107200)))
        assertEquals("0분", UsageFormat.voiceUsed(Quota(12000, 30)))
        assertEquals("12건", UsageFormat.smsUsed(Quota(100, 12)))
    }
}
