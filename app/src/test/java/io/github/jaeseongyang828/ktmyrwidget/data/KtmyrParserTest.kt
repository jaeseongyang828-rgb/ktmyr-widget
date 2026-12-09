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
    fun `회선 줄과 내 회선 정보 화면의 사업자 로고에서 통신사 이름을 읽는다`() {
        // 2026-12-05 실측: mypageContView.do의 회선 버튼(button.phoneLine)마다 사업자 로고가
        // `<img alt="핀다이렉트">`처럼 들어 있다 (v1.1.4)
        val html = """
            <div onclick="changeCircuit('4', 'Y')">
              <button type="button" class="phoneLine" aria-selected="true">
                <span class="logo"><img src="/web/logo/pindirect.png" alt="핀다이렉트"></span>
                <span class="colorLabel">대표번호</span>
                <span class="labelGroup">
                  <span class="product prd4">L.POINT 스마트</span>
                  <strong class="phone">010-23**-*933</strong>
                </span>
              </button>
            </div>
            <div onclick="changeCircuit('1', 'Y')">
              <button type="button" class="phoneLine" aria-selected="false">
                <img alt="쉐이크모바일" src="/web/logo/shake.png">
                <span class="labelGroup">
                  <span class="product prd1">쉐이크 5G 200GB+</span>
                  <strong class="phone">010-59**-*662</strong>
                </span>
              </button>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        // alt가 src보다 먼저 와도 읽는다
        assertEquals(listOf("핀다이렉트", "쉐이크모바일"), items.map { it.line.partnerName })
    }

    @Test
    fun `사업자 로고가 아닌 alt는 통신사 이름으로 쓰지 않는다`() {
        val html = """
            <div class="my-menu-line-option is-selected" data-number="010-23**-*933" data-seq="4">
              <img src="/x.png" alt="대표번호">
              <img src="/y.png" alt="KT 마이알뜰폰">
              <img src="/z.png" alt="fail">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            </div>
        """.trimIndent()

        assertNull(KtmyrParser.parseLines(html).single().line.partnerName)
    }

    @Test
    fun `마이페이지 홈의 지금 회선 카드에서 통신사 이름을 읽는다`() {
        // 홈의 현재 회선 카드: my-menu-line-btn 안에 사업자 로고가 있다
        val inside = """
            <div class="my-menu-line-select">
              <button type="button" class="my-menu-line-btn" aria-expanded="false">
                <span class="partner_logo"><img src="/web/logo/pindirect.png" alt="핀다이렉트"></span>
                <span class="my-menu-line-number">010-23**-*933</span>
              </button>
              <ul class="my-menu-line-list">
                <li class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933" data-seq="4">
                  <span class="my-menu-line-option-plan">L.POINT 스마트</span>
                </li>
              </ul>
            </div>
        """.trimIndent()
        assertEquals("핀다이렉트", KtmyrParser.parseCurrentPartnerName(inside))

        // 로고가 버튼이 아니라 그 카드 안에 있어도, 회선 목록 드롭다운 앞이면 읽는다
        val outside = """
            <div class="line_card">
              <div class="partner"><img src="/a.png" alt="프리티"></div>
              <button type="button" class="my-menu-line-btn"><span>010-23**-*933</span></button>
              <ul class="my-menu-line-list">
                <li class="my-menu-line-option is-selected" data-number="010-23**-*933">요금제</li>
              </ul>
            </div>
        """.trimIndent()
        assertEquals("프리티", KtmyrParser.parseCurrentPartnerName(outside))
    }

    @Test
    fun `지금 회선 표시가 없어도 사업자 이름 같은 alt가 하나뿐이면 그 값을 쓴다`() {
        assertEquals(
            "아이즈모바일",
            KtmyrParser.parseCurrentPartnerName("""<div class="line_card"><img src="/a.png" alt="아이즈모바일"><p>데이터 남음</p></div>"""),
        )
        // 여러 회선의 로고가 함께 있으면 어느 것이 지금 회선의 것인지 알 수 없어 추측하지 않는다
        assertNull(KtmyrParser.parseCurrentPartnerName("""<img alt="핀다이렉트"><img alt="프리티">"""))
        // 사업자 로고가 하나도 없으면 null
        assertNull(KtmyrParser.parseCurrentPartnerName("""<img alt="KT 마이알뜰폰"><p>회선</p>"""))
    }

    @Test
    fun `실측 마이페이지 카드의 my-menu-plan-info 안 로고에서 통신사 이름을 읽는다`() {
        // 2026-12-05 실제 로그인 브라우저 DOM(v1.1.5): my-menu-line-btn 안에는 이미지가 없고,
        // 바로 옆 span.my-menu-plan-info > div.company-logo-wrap > img.my-menu-plan-logo에 로고가 있다.
        // v1.1.4는 버튼 안/감싼 카드만 보아서 이 이름을 놓쳤다
        val html = """
            <div class="my-menu-line-select">
              <button type="button" class="my-menu-line-btn">
                <span class="my-menu-line-number">010-23**-*933</span>
              </button>
              <span class="my-menu-plan-info">
                <div class="company-logo-wrap">
                  <img class="my-menu-plan-logo" src="https://ktmyr.com/web/kmvno/assets/images/bizlogo/Pindirect_new.png" alt="핀다이렉트">
                </div>
                <span class="my-menu-plan-sep" aria-hidden="true"></span>
                <span class="my-menu-plan-name">L.POINT 스마트</span>
              </span>
            </div>
        """.trimIndent()

        assertEquals("핀다이렉트", KtmyrParser.parseCurrentPartnerName(html))
    }

    @Test
    fun `company-logo-wrap만 있어도 그 안의 로고에서 이름을 읽는다`() {
        val html = """<div class="card"><div class="company-logo-wrap"><img src="/x.png" alt="U+유모바일"></div></div>"""

        assertEquals("U+유모바일", KtmyrParser.parseCurrentPartnerName(html))
    }

    @Test
    fun `회선 줄의 imgWrap 로고는 하나뿐일 때만 지금 회선 이름으로 쓴다`() {
        // "내 회선 정보" 화면의 회선 버튼은 로고를 <span class="imgWrap"> 안에 그린다 (2026-12-05 실측)
        val one = """
            <div onclick="changeCircuit('2', 'Y')">
              <button type="button" class="phoneLine" aria-selected="true">
                <span class="imgWrap"><img src="https://ktmyr.com/web/kmvno/assets/images/bizlogo/Shakemobile_new.png" alt="쉐이크모바일"></span>
                <span class="labelGroup">
                  <span class="product prd2">쉐이크 5G 200GB+_밀리의서재</span>
                  <strong class="phone">010-59**-*662</strong>
                </span>
              </button>
            </div>
        """.trimIndent()
        assertEquals("쉐이크모바일", KtmyrParser.parseLines(one).single().line.partnerName)
        assertEquals("쉐이크모바일", KtmyrParser.parseCurrentPartnerName(one))

        // 여러 회선의 로고가 함께 있으면 지금 회선 것을 고를 수 없어 추측하지 않는다
        val many = """
            <span class="imgWrap"><img src="/a.png" alt="핀다이렉트"></span>
            <span class="imgWrap"><img src="/b.png" alt="쉐이크모바일"></span>
        """.trimIndent()
        assertNull(KtmyrParser.parseCurrentPartnerName(many))
    }

    @Test
    fun `공백·플러스·영문이 섞인 사업자 이름도 통신사 이름으로 읽는다`() {
        // v1.1.4는 한글만 있는 짧은 이름만 받아 "KT M모바일"·"U+유모바일"·"SK 7모바일"을 버렸다
        val html = """
            <div onclick="changeCircuit('1', 'Y')"><button class="phoneLine"><img alt="KT M모바일" src="/a.png"><strong class="phone">010-00**-*000</strong></button></div>
            <div onclick="changeCircuit('2', 'Y')"><button class="phoneLine"><img alt="U+유모바일" src="/b.png"><strong class="phone">010-11**-*111</strong></button></div>
            <div onclick="changeCircuit('3', 'Y')"><button class="phoneLine"><img alt="SK 7모바일" src="/c.png"><strong class="phone">010-22**-*222</strong></button></div>
        """.trimIndent()

        assertEquals(
            listOf("KT M모바일", "U+유모바일", "SK 7모바일"),
            KtmyrParser.parseLines(html).map { it.line.partnerName },
        )
    }

    @Test
    fun `사업자 이름이 아닌 alt는 공백·영문이 있어도 계속 뺀다`() {
        assertNull(
            KtmyrParser.parseCurrentPartnerName(
                """<img alt="로고"><img alt="KT 마이알뜰폰"><img alt="010-23**-*933"><img alt="배너 이미지"><img alt="30GB">""",
            ),
        )
    }

    @Test
    fun `괄호·앰퍼샌드·가운뎃점·하이픈이 들어간 사업자 이름도 읽는다`() {
        // v1.4.5: (주)·&··가 들어간 이름을 문장부호로 보고 버리던 문제
        val html = """
            <div onclick="changeCircuit('1', 'Y')"><button class="phoneLine"><img alt="(주)스테이지파이브" src="/a.png"><strong class="phone">010-00**-*000</strong></button></div>
            <div onclick="changeCircuit('2', 'Y')"><button class="phoneLine"><img alt="KT M&amp;S" src="/b.png"><strong class="phone">010-11**-*111</strong></button></div>
            <div onclick="changeCircuit('3', 'Y')"><button class="phoneLine"><img alt="SK텔링크-세븐모바일" src="/c.png"><strong class="phone">010-22**-*222</strong></button></div>
        """.trimIndent()

        assertEquals(
            listOf("(주)스테이지파이브", "KT M&S", "SK텔링크-세븐모바일"),
            KtmyrParser.parseLines(html).map { it.line.partnerName },
        )
    }

    @Test
    fun `영문만 있는 사업자 이름도 읽는다`() {
        val html = """
            <div onclick="changeCircuit('1', 'Y')"><button class="phoneLine"><img alt="PINDIRECT" src="/a.png"><strong class="phone">010-00**-*000</strong></button></div>
            <div onclick="changeCircuit('2', 'Y')"><button class="phoneLine"><img alt="PinDirect" src="/b.png"><strong class="phone">010-11**-*111</strong></button></div>
        """.trimIndent()

        assertEquals(listOf("PINDIRECT", "PinDirect"), KtmyrParser.parseLines(html).map { it.line.partnerName })
        // 지금 회선 카드에서도 같은 이름을 읽는다
        assertEquals(
            "PINDIRECT",
            KtmyrParser.parseCurrentPartnerName(
                """<span class="my-menu-plan-info"><img class="my-menu-plan-logo" src="/x.png" alt="PINDIRECT"></span>""",
            ),
        )
    }

    @Test
    fun `완화한 규칙에서도 파일 이름과 전화번호와 화면 요소 이름은 뺀다`() {
        assertNull(
            KtmyrParser.parseCurrentPartnerName(
                """<img alt="Pindirect_new.png"><img alt="banner_event.jpg"><img alt="010-23**-*933"><img alt="010-1234-5678">""",
            ),
        )
        assertNull(
            KtmyrParser.parseCurrentPartnerName(
                """<img alt="close-btn"><img alt="new_logo"><img alt="btn-more"><img alt="30GB">""",
            ),
        )
        assertNull(KtmyrParser.parseCurrentPartnerName("""<img alt="마이알뜰폰"><img alt="대표번호"><img alt="로고">"""))
    }

    @Test
    fun `헤더 줄에 회선 구분값이 다 있어도 본문 회선 버튼에서 통신사 이름을 찾는다`() {
        // parseLines는 헤더 줄에 seq가 다 있으면 본문을 읽지 않지만, 통신사 이름만 찾을 때는 본문까지 본다 (v1.1.4)
        val html = """
            <header><ul class="my-menu-line-list">
              <li class="my-menu-line-option is-selected" data-number="010-23**-*933" onclick="changeCircuit('4', 'Y')">
                <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              </li>
            </ul></header>
            <div onclick="changeCircuit('4', 'Y')">
              <button type="button" class="phoneLine"><img src="/a.png" alt="프리티"><strong class="phone">010-23**-*933</strong></button>
            </div>
        """.trimIndent()

        // 헤더만 읽는 목록에는 이름이 없다
        assertNull(KtmyrParser.parseLines(html).single().line.partnerName)
        assertEquals("프리티", KtmyrParser.findPartnerName(html, "010-23**-*933", "4"))
        assertNull(KtmyrParser.findPartnerName(html, "010-00**-*000", "9"))
    }

    @Test
    fun `헤더 줄과 본문 줄을 합칠 때 사업자 이름도 남긴다`() {
        val header = listOf(
            LineItem(UsageLine(seq = "", phoneMasked = "010-23**-*933", planName = "L.POINT 스마트", primary = true), selected = true),
        )
        val body = listOf(
            LineItem(UsageLine(seq = "4", phoneMasked = "010-23**-*933", partnerName = "핀다이렉트"), selected = false),
        )

        val merged = KtmyrParser.mergeLines(header, body).single()

        assertEquals("4", merged.line.seq)
        assertEquals("L.POINT 스마트", merged.line.planName)
        assertEquals("핀다이렉트", merged.line.partnerName)
        assertTrue(merged.line.primary)
    }

    @Test
    fun `스냅샷으로 바꾸면 회선의 통신사 이름이 그대로 간다`() {
        val line = UsageLine(seq = "4", phoneMasked = "010-23**-*933", planName = "L.POINT 스마트", partnerName = "핀다이렉트")
        val snapshot = KtmyrParser.parseUsed(used25Gb)!!.toSnapshot(line, Instant.parse("2026-12-05T02:00:00Z"))

        assertEquals("핀다이렉트", snapshot.partnerName)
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
    fun `회선 목록 없이 바뀐 마이메뉴 마크업에서도 번호와 요금제를 읽는다`() {
        // 2026년 마이메뉴 리뉴얼: 회선을 고를 때 changeCircuit을 부르지 않고 data-seq 같은 속성을 쓰는 모양
        val html = """
            <div class="my-menu-line-select">
              <button type="button" class="my-menu-line-btn" aria-expanded="false">
                <span class="my-menu-line-info"><span class="my-menu-line-number">010-23**-*933</span></span>
              </button>
              <ul class="my-menu-line-list" hidden>
                <li><button type="button" class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933" data-seq="4">
                  <span class="my-menu-line-option-info">
                    <span class="my-menu-line-option-plan">L.POINT 스마트</span>
                    <span class="my-menu-line-option-number">010-23**-*933</span>
                  </span>
                </button></li>
                <li><button type="button" class="my-menu-line-option" data-number="010-77**-*800" data-seq="1">
                  <span class="my-menu-line-option-info">
                    <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
                    <span class="my-menu-line-option-number">010-77**-*800</span>
                  </span>
                </button></li>
              </ul>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("4", "1"), items.map { it.line.seq })
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertTrue(items[0].selected)
        assertTrue(items[0].line.primary)
        assertFalse(items[1].selected)
    }

    @Test
    fun `data-number가 없어도 화면에 그려진 번호를 읽는다`() {
        // "내 회선 정보" 화면의 button.phoneLine: 번호는 <strong class="phone">에만 있다
        val html = """
            <div onclick="changeCircuit('4', 'Y')">
              <button type="button" class="phoneLine">
                <span class="labelGroup">
                  <span class="product prd4">L.POINT 스마트</span>
                  <strong class="phone">010-23**-*933</strong>
                </span>
              </button>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("4"), items.map { it.line.seq })
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
    }

    @Test
    fun `PC와 모바일 마이메뉴에 같은 목록이 두 벌 있어도 한 번만 읽는다`() {
        val one = """
            <li class="my-menu-line-option is-selected" data-number="010-23**-*933" data-seq="4">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            </li>
        """.trimIndent()
        val items = KtmyrParser.parseLines("""<ul class="my-menu-line-list">$one</ul><ul class="my-menu-line-list">$one</ul>""")

        assertEquals(1, items.size)
    }

    @Test
    fun `회선 구분값이 있는 줄과 없는 줄이 같은 번호로 두 번 와도 구분값이 있는 줄만 남긴다`() {
        // 데스크톱 화면에는 PC·모바일 두 벌의 마이메뉴가 함께 있고, 모바일 쪽 줄에는 seq가 없을 수 있다
        val mobile = """
            <li class="my-menu-line-option is-selected" data-number="010-23**-*933">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            </li>
        """.trimIndent()
        val pc = """
            <li class="my-menu-line-option" data-number="010-23**-*933" onclick="changeCircuit('4', 'Y')">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            </li>
        """.trimIndent()

        val mobileFirst = KtmyrParser.parseLines("""<ul class="my-menu-line-list">$mobile</ul><ul class="my-menu-line-list">$pc</ul>""")
        assertEquals(1, mobileFirst.size)
        assertEquals("4", mobileFirst[0].line.seq)
        // 모바일 줄에 있던 "지금 세션의 회선" 표시는 남긴다
        assertTrue(mobileFirst[0].selected)

        val pcFirst = KtmyrParser.parseLines("""<ul class="my-menu-line-list">$pc</ul><ul class="my-menu-line-list">$mobile</ul>""")
        assertEquals(1, pcFirst.size)
        assertEquals("4", pcFirst[0].line.seq)
        assertTrue(pcFirst[0].selected)
    }

    @Test
    fun `회선 목록이 없으면 빈 목록`() {
        assertTrue(KtmyrParser.parseLines("<html><body>로그인이 필요합니다</body></html>").isEmpty())
    }

    @Test
    fun `리뉴얼 헤더에 회선 구분값이 없어도 본문 회선 목록에서 seq를 채운다`() {
        // v1.1.0의 폰: 모든 페이지 헤더에 changeCircuit도 seq도 없는 마크업이 와서,
        // parseLines가 헤더만 읽고 돌아가는 바람에 "내 회선 정보" 화면 본문의 회선 목록을 아예 보지 못했다
        val html = """
            <header><ul class="my-menu-line-list">
              <li class="my-menu-line-option is-selected is-primary" data-number="010-23**-*933">
                <span class="my-menu-line-option-info">
                  <span class="my-menu-line-option-plan">L.POINT 스마트</span>
                  <span class="my-menu-line-option-number">010-23**-*933</span>
                </span>
              </li>
              <li class="my-menu-line-option" data-number="010-77**-*800">
                <span class="my-menu-line-option-info">
                  <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
                  <span class="my-menu-line-option-number">010-77**-*800</span>
                </span>
              </li>
              <li class="my-menu-line-option" data-number="010-59**-*662">
                <span class="my-menu-line-option-info">
                  <span class="my-menu-line-option-plan">쉐이크 5G 200GB+_밀리의서재</span>
                </span>
              </li>
            </ul></header>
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

        // 헤더 3줄이 그대로 남고, 본문에 있던 두 줄에 seq가 채워진다
        assertEquals(3, items.size)
        assertEquals(listOf("4", "1", ""), items.map { it.line.seq })
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertEquals("[K] 5G 25GB_M", items[1].line.planName)
        // 본문에 없던 회선(요금제만 있는 줄)은 seq를 모르는 그대로 둔다
        assertEquals("쉐이크 5G 200GB+_밀리의서재", items[2].line.planName)
    }

    @Test
    fun `헤더와 본문이 같은 회선이면 번호와 요금제와 대표번호 표시를 잃지 않는다`() {
        // 본문(changeCircuit)에는 seq만, 헤더에는 번호·요금제·대표번호 표시만 있는 경우
        val html = """
            <li class="my-menu-line-option is-primary" data-number="010-23**-*933">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
            </li>
            <div onclick="changeCircuit('4', 'Y')">
              <button type="button" class="phoneLine"><strong class="phone">010-23**-*933</strong></button>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(1, items.size)
        assertEquals("4", items[0].line.seq)
        assertEquals("010-23**-*933", items[0].line.phoneMasked)
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertTrue(items[0].line.primary)
    }

    @Test
    fun `회선 인증 전 표시는 한쪽 화면에만 있어도 살린다`() {
        // 헤더 줄은 인증 전 표시가 없고(기본 true), 본문 호출이 changeCircuit('3', 'N')이다
        val html = """
            <li class="my-menu-line-option is-disabled" data-number="010-83**-*300">
              <span class="my-menu-line-option-plan">5G든든한200분10G</span>
            </li>
            <div onclick="changeCircuit('3', 'Y')">
              <button type="button" class="phoneLine"><strong class="phone">010-83**-*300</strong></button>
            </div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(1, items.size)
        assertFalse(items[0].line.authenticated)
    }

    @Test
    fun `두 목록을 합치면 앞 목록 순서를 지키고 뒤에만 있는 회선은 끝에 더한다`() {
        val header = listOf(
            LineItem(UsageLine(seq = "", phoneMasked = "010-23**-*933", planName = "L.POINT 스마트", primary = true), selected = true),
        )
        val body = listOf(
            LineItem(UsageLine(seq = "4", phoneMasked = "010-23**-*933"), selected = false),
            LineItem(UsageLine(seq = "1", phoneMasked = "010-77**-*800", planName = "[K] 5G 25GB_M"), selected = false),
        )

        val merged = KtmyrParser.mergeLines(header, body)

        assertEquals(listOf("4", "1"), merged.map { it.line.seq })
        assertEquals("L.POINT 스마트", merged[0].line.planName)
        assertTrue(merged[0].line.primary)
        assertTrue(merged[0].selected)
    }

    @Test
    fun `로그인만 되고 회선 인증 전인 상태를 알아본다`() {
        // 모바일 헤더의 마이 버튼: 서버가 로그인·회선 인증 상태를 인자로 그린다
        assertTrue(
            KtmyrParser.looksLikeCircuitAuthNeeded(
                """<a class="btn-my moType" onclick="checkLogin(&quot;Y&quot;, &quot;N&quot;);">마이</a>"""
            )
        )
        assertFalse(
            KtmyrParser.looksLikeCircuitAuthNeeded(
                """<a class="btn-my moType" onclick="checkLogin('Y', 'Y');">마이</a>"""
            )
        )
        assertFalse(KtmyrParser.looksLikeCircuitAuthNeeded("""onclick="checkLogin(&quot;N&quot;, &quot;N&quot;);"""))
    }

    @Test
    fun `회선 선택 호출이 큰따옴표거나 인자가 하나여도 읽는다`() {
        // 사이트는 작은따옴표·두 인자를 쓰지만, 마크업이 바뀌어도 회선 목록을 놓치지 않는다
        val html = """
            <div class="line_row" data-number="010-11**-*111"><button onclick='changeCircuit("7", "Y")'>요금제 A</button></div>
            <div class="line_row" data-number="010-22**-*222"><button onclick="changeCircuit('8')">요금제 B</button></div>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("7", "8"), items.map { it.line.seq })
        assertEquals("010-11**-*111", items[0].line.phoneMasked)
        // 두 번째 인자(회선 인증 여부)가 없으면 인증된 회선으로 본다
        assertTrue(items[1].line.authenticated)
    }

    @Test
    fun `회선 선택 호출의 따옴표가 이스케이프되어 있어도 읽는다`() {
        // 2026년 마이페이지가 onclick을 `changeCircuit(&#39;4&#39;, &#39;Y&#39;)`처럼 이스케이프해 내려보내면
        // 브라우저는 속성을 풀어 DOM에 넣지만 앱의 정규식은 seq를 읽지 못했다 (v1.1.2)
        val html = """
            <li class="my-menu-line-option" data-number="010-23**-*933" onclick="changeCircuit(&#39;4&#39;, &#39;Y&#39;)">
              <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              <span class="my-menu-line-option-number">010-23**-*933</span>
            </li>
            <li class="my-menu-line-option" data-number="010-77**-*800" onclick="changeCircuit(&quot;1&quot;, &quot;Y&quot;)">
              <span class="my-menu-line-option-plan">[K] 5G 25GB_M</span>
              <span class="my-menu-line-option-number">010-77**-*800</span>
            </li>
        """.trimIndent()

        val items = KtmyrParser.parseLines(html)

        assertEquals(listOf("4", "1"), items.map { it.line.seq })
        assertEquals("L.POINT 스마트", items[0].line.planName)
        assertEquals("010-77**-*800", items[1].line.phoneMasked)
    }

    @Test
    fun `오류 안내에는 태그를 지운 짧은 미리보기를 쓴다`() {
        val fail = """
            <html lang="ko"> <div class="loadingBarFail"> <div class="imgWrap"> <img src="x.svg" alt="fail"> </div>
            <p>로그인 세션에 문제가 발생하였습니다.</p> </div> </html>
        """.trimIndent()

        assertEquals("로그인 세션에 문제가 발생하였습니다.", KtmyrParser.preview(fail))
        // 스크립트 안의 글자는 소개하지 않는다
        assertEquals("점검 중입니다.", KtmyrParser.preview("""<script>var a = "점검";</script><p>  점검   중입니다.  </p>"""))
        assertEquals("가나다…", KtmyrParser.preview("가나다라", limit = 3))
    }

    @Test
    fun `세션 문제와 로그인 화면을 구분한다`() {
        assertTrue(KtmyrParser.looksLikeSessionProblem("""<div class="loadingBarFail"><p>로그인 세션에 문제가 발생하였습니다.</p></div>"""))
        assertTrue(KtmyrParser.looksLikeSessionProblem("""<input type="text" id="mbrId" name="mbrId">"""))
        // 정상 사용량 조각은 세션 문제가 아니다
        assertFalse(KtmyrParser.looksLikeSessionProblem(used25Gb))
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
        // 로그인한 마이페이지에도 들어 있는 로그인 주소(comLoginForm.do)만으로는 로그인 화면으로 보지 않는다
        assertTrue(
            KtmyrParser.looksLikeLoginPage(
                """
                    <script>var mbrId = "";</script>
                    <input type="text" id="mbrId" name="mbrId" class="input_field" placeholder="아이디를 입력해주세요."/>
                    <script>fnGoLogin(); // /fe/mypage/com/comLoginForm.do
                    </script>
                """.trimIndent()
            )
        )
        // id 없이 name만 있는 로그인 화면도 알아본다
        assertTrue(KtmyrParser.looksLikeLoginPage("""<input type="text" name="mbrId" />"""))
        // v1.0.6: 주소 글자만 있는 페이지는 로그인 화면이 아니다
        assertFalse(KtmyrParser.looksLikeLoginPage("""document.location.href = "/fe/mypage/com/comLoginForm.do";"""))
        assertFalse(KtmyrParser.looksLikeLoginPage("""<ul class="my-menu-line-list"></ul>"""))
        // 진행 막대 없이 계기판(usageArc)만 오는 사용량 조각도 로그인 화면이 아니다
        assertFalse(
            KtmyrParser.looksLikeLoginPage(
                """<script>goLogin("/fe/mypage/com/comLoginForm.do");</script><path id="usageArc" data-free-min-cur-p="25.00"></path>"""
            )
        )
    }

    @Test
    fun `로그인한 마이페이지에 로그인 주소가 섞여 있어도 로그인 화면이 아니다`() {
        // v1.0.5까지는 이 페이지를 로그인 화면으로 잘못 읽고 다시 로그인으로 튕겼다
        val html = """
            <script>
              var mbrId = "";
              if (loginYn == "N") { location.href = "/fe/mypage/com/comLoginForm.do"; }
            </script>
            <ul class="my-menu-line-list">
              <li class="my-menu-line-option is-selected" data-number="010-23**-*933" onclick="changeCircuit('4', 'Y')">
                <span class="my-menu-line-option-plan">L.POINT 스마트</span>
              </li>
            </ul>
        """.trimIndent()

        assertFalse(KtmyrParser.looksLikeLoginPage(html))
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

    // ------------------------------------------------------------ 대표번호 (v1.4.4)

    /** 회선 관리 화면(circuitAthnList.do)의 실측 마크업. 대표번호인 줄에만 라벨 글자가 있다 */
    private fun circuitLine(phone: String, primary: Boolean, seq: Int) = """
        <div class="lineMyPhone">
          <strong class="phone">$phone</strong>
          <span class="colorLabel">${if (primary) "대표번호" else ""}</span>
          <input type="hidden" id="seq_$seq" name="seq_$seq" value="${if (primary) "Y" else "N"}">
        </div>
    """.trimIndent()

    private val circuitListHtml = """
        <html><body><div class="lineMyPhoneList">
        ${circuitLine("010-23**-*933", primary = false, seq = 0)}
        ${circuitLine("010-77**-*800", primary = true, seq = 1)}
        ${circuitLine("010-59**-*662", primary = false, seq = 2)}
        </div></body></html>
    """.trimIndent()

    @Test
    fun `회선 관리 화면에서 대표번호 라벨이 있는 줄의 번호를 읽는다`() {
        assertEquals("010-77**-*800", KtmyrParser.parsePrimaryPhoneFromCircuitList(circuitListHtml))
    }

    @Test
    fun `대표번호 줄이 맨 앞이어도 가운데여도 그 줄만 읽는다`() {
        val first = """
            <div class="lineMyPhone"><strong class="phone">010-77**-*800</strong><span class="colorLabel">대표번호</span></div>
            <div class="lineMyPhone"><strong class="phone">010-23**-*933</strong><span class="colorLabel"></span></div>
        """.trimIndent()
        assertEquals("010-77**-*800", KtmyrParser.parsePrimaryPhoneFromCircuitList(first))
    }

    @Test
    fun `대표번호 라벨이 없으면 null`() {
        val noPrimary = """
            <div class="lineMyPhone"><strong class="phone">010-23**-*933</strong><span class="colorLabel"></span></div>
            <div class="lineMyPhone"><strong class="phone">010-77**-*800</strong><span class="colorLabel"></span></div>
        """.trimIndent()
        assertNull(KtmyrParser.parsePrimaryPhoneFromCircuitList(noPrimary))
        // 로그인 화면이거나 다른 화면이면 대표번호를 읽지 않는다
        assertNull(KtmyrParser.parsePrimaryPhoneFromCircuitList("<html><body><input id=\"mbrId\"></body></html>"))
        assertNull(KtmyrParser.parsePrimaryPhoneFromCircuitList(""))
    }

    @Test
    fun `라벨만 있고 번호가 없으면 null`() {
        val noNumber = """
            <div class="lineMyPhone"><span class="colorLabel">대표번호</span><input type="hidden" value="Y"></div>
        """.trimIndent()
        assertNull(KtmyrParser.parsePrimaryPhoneFromCircuitList(noNumber))
    }

    @Test
    fun `대표번호로 설정 버튼 글자에 속지 않는다`() {
        // 대표번호가 아닌 줄에 "대표번호로 설정" 버튼이 있어도 그 줄을 대표번호로 읽지 않는다
        val withButton = """
            <div class="lineMyPhone">
              <strong class="phone">010-23**-*933</strong><span class="colorLabel"></span>
              <button type="button">대표번호로 설정</button>
            </div>
            <div class="lineMyPhone">
              <strong class="phone">010-77**-*800</strong><span class="colorLabel">대표번호</span>
            </div>
        """.trimIndent()
        assertEquals("010-77**-*800", KtmyrParser.parsePrimaryPhoneFromCircuitList(withButton))
    }

    @Test
    fun `라벨이 붙은 줄이 여럿인데 번호가 다르면 추측하지 않는다`() {
        val twoLabels = """
            <div class="lineMyPhone"><strong class="phone">010-23**-*933</strong><span class="colorLabel">대표번호</span></div>
            <div class="lineMyPhone"><strong class="phone">010-77**-*800</strong><span class="colorLabel">대표번호</span></div>
        """.trimIndent()
        assertNull(KtmyrParser.parsePrimaryPhoneFromCircuitList(twoLabels))
    }

    @Test
    fun `줄 표시가 바뀌어도 phone 글자로 대표번호를 찾는다`() {
        // 사이트가 lineMyPhone 클래스 이름을 바꿔도, 번호와 대표번호 라벨이 한 줄에 있으면 읽는다
        val changed = """
            <div class="phoneRow"><strong class="phone">010-23**-*933</strong><span class="colorLabel"></span></div>
            <div class="phoneRow"><strong class="phone">010-59**-*662</strong><span class="colorLabel">대표번호</span></div>
        """.trimIndent()
        assertEquals("010-59**-*662", KtmyrParser.parsePrimaryPhoneFromCircuitList(changed))
    }
}
