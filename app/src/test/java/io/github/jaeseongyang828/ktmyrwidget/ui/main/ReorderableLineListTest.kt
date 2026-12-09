package io.github.jaeseongyang828.ktmyrwidget.ui.main

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrWidgetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 회선 순서 바꾸기 목록의 동작 확인 (v1.4.3).
 *
 * 설정 화면·위젯 설정·회선 고르기 시트가 함께 쓰는 [ReorderableLineList]에서 손잡이(≡)의 화면 읽기
 * 동작("위로 이동"·"아래로 이동")을 누르면, 바뀐 순서가 [ReorderableLineList]의 onReorder로 넘어오고
 * 화면 줄 순서도 같이 바뀌는지 본다.
 *
 * 손가락으로 끄는 제스처 자체는 이 환경(기기 없음)에서 재현하기 어려워 기기에서 확인해야 한다.
 * 여기서는 같은 자리 바꾸기 로직으로 들어가는 TalkBack 동작 경로를 시험한다.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
class ReorderableLineListTest {

    @get:Rule
    val compose = createComposeRule()

    private val rows = listOf("첫째 줄", "둘째 줄", "셋째 줄")

    /** 줄 하나를 그리고, 순서를 바꾸면 그 사실을 saved에 남긴다 */
    private fun showList(saved: MutableList<List<String>>) {
        compose.setContent {
            var items by mutableStateOf(rows)
            KtmyrWidgetTheme {
                Column(Modifier.fillMaxWidth().background(KtmyrTheme.colors.bg)) {
                    ReorderableLineList(
                        items = items,
                        keyOf = { it },
                        onReorder = { keys ->
                            saved += keys
                            items = keys
                        },
                    ) { title, rowModifier, handle ->
                        Column(rowModifier) {
                            Text(title)
                            handle()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `손잡이를 아래로 이동하면 그 줄이 한 칸 내려간다`() {
        val saved = mutableListOf<List<String>>()
        showList(saved)
        // 첫 줄의 손잡이(맨 위 줄이라 "아래로 이동"만 있다)
        compose.onAllNodesWithContentDescription("순서 바꾸기")[0]
            .performCustomAccessibilityActionWithLabel("아래로 이동")
        compose.waitForIdle()
        assertEquals(listOf(listOf("둘째 줄", "첫째 줄", "셋째 줄")), saved)
    }

    @Test
    fun `맨 아래 줄의 손잡이에는 아래로 이동이 없다`() {
        val saved = mutableListOf<List<String>>()
        showList(saved)
        val handles = compose.onAllNodesWithContentDescription("순서 바꾸기")
        // 맨 위 줄: 아래로 이동 / 가운데: 둘 다 / 맨 아래: 위로 이동만
        handles[2].performCustomAccessibilityActionWithLabel("위로 이동")
        compose.waitForIdle()
        assertEquals(listOf(listOf("첫째 줄", "셋째 줄", "둘째 줄")), saved)
    }

    @Test
    fun `바꾼 순서를 다시 위로 되돌리면 처음 순서로 저장된다`() {
        val saved = mutableListOf<List<String>>()
        showList(saved)
        compose.onAllNodesWithContentDescription("순서 바꾸기")[0]
            .performCustomAccessibilityActionWithLabel("아래로 이동")
        compose.waitForIdle()
        // 이제 두 번째 줄이 처음에 있던 '첫째 줄'이라 위로 이동이 있다
        compose.onAllNodesWithContentDescription("순서 바꾸기")[1]
            .performCustomAccessibilityActionWithLabel("위로 이동")
        compose.waitForIdle()
        assertEquals(
            listOf(
                listOf("둘째 줄", "첫째 줄", "셋째 줄"),
                listOf("첫째 줄", "둘째 줄", "셋째 줄"),
            ),
            saved,
        )
    }
}
