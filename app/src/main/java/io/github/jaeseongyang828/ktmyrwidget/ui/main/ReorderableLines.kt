package io.github.jaeseongyang828.ktmyrwidget.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.jaeseongyang828.ktmyrwidget.R
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme

/**
 * 회선 목록을 손잡이(≡)로 끌어 순서를 바꾸는 목록 (v1.4.2 → v1.4.3 공통).
 *
 * v1.4.2에서는 회선 고르기 시트에만 있었는데, v1.4.3에서 설정 화면과 위젯 설정 화면도 같은 목록을 쓰도록
 * 이 파일로 떼어 냈다. 세 화면 모두 이 컴포저블에 줄 그리는 법만 넘기고, 드래그·자리 바꾸기·저장 요청은
 * 여기서 한 번만 구현한다.
 *
 * 줄 오른쪽 손잡이에만 드래그를 받아, 목록이 길어 스크롤이 필요할 때도 본문 스크롤과 부딪히지 않는다.
 * 손잡이를 끌면 그 줄이 손가락을 따라 움직이고(translationY), 이웃 줄 높이의 60%를 지나면 두 줄의 자리를
 * 바꾼다. 드래그가 끝나면 지금 순서를 회선 키 목록으로 [onReorder]에 넘겨 저장한다.
 *
 * @param items 회선 목록
 * @param keyOf 그 줄을 가리키는 키 ([io.github.jaeseongyang828.ktmyrwidget.data.lineKey])
 * @param onReorder 드래그가 끝났을 때 위에서부터의 키 목록
 * @param row 줄 하나를 그리는 법. [rowModifier]는 끌고 있는 줄을 손가락 따라 옮기는 데 쓰고(줄의 Modifier에
 *   그대로 넘긴다), [handle]은 줄 오른쪽 끝에 놓을 손잡이다
 */
@Composable
internal fun <T> ReorderableLineList(
    items: List<T>,
    keyOf: (T) -> String,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (item: T, rowModifier: Modifier, handle: @Composable () -> Unit) -> Unit,
) {
    // 목록이 바뀌면(새 조회·순서 저장) 화면 순서도 그 목록을 따른다
    val keys = remember(items) { items.map(keyOf).distinct() }
    val byKey = remember(items) { items.distinctBy(keyOf).associateBy(keyOf) }
    // 화면에 보이는 순서. 끌어서 자리를 바꾸면 바로 다시 그린다
    var order by remember(keys) { mutableStateOf(keys) }
    // 지금 끌고 있는 줄의 키와 손가락이 움직인 거리(px)
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    // 줄마다 실제로 그려진 높이. 큰 글자 설정에서도 자리를 바꾸는 기준이 맞게 한다
    val rowHeights = remember { mutableStateMapOf<String, Int>() }
    val fallbackHeight = with(LocalDensity.current) { LineRowHeight.toPx() }

    fun heightOf(key: String): Float = rowHeights[key]?.toFloat()?.takeIf { it > 0f } ?: fallbackHeight

    fun move(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices || from == to) return
        order = order.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    /** 화면 읽기(TalkBack)의 "위로/아래로 이동" — 자리를 바꾸고 바로 저장까지 요청한다(v1.4.3) */
    fun moveAndSave(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices || from == to) return
        move(from, to)
        onReorder(order)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        order.forEachIndexed { index, itemKey ->
            val item = byKey[itemKey] ?: return@forEachIndexed
            val dragging = draggingKey == itemKey
            // 줄마다 고정된 정체성을 준다: 자리를 바꿔도 끌고 있던 줄의 제스처가 끊기지 않는다
            key(itemKey) {
                row(
                    item,
                    Modifier
                        .heightIn(min = LineRowHeight)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                        .onGloballyPositioned { rowHeights[itemKey] = it.size.height },
                ) {
                    DragHandle(
                        index = index,
                        lastIndex = order.lastIndex,
                        dragging = dragging,
                        onMove = ::moveAndSave,
                        modifier = Modifier.pointerInput(itemKey) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    draggingKey = itemKey
                                    dragOffset = 0f
                                },
                                onDragEnd = {
                                    draggingKey = null
                                    dragOffset = 0f
                                    onReorder(order)
                                },
                                onDragCancel = {
                                    draggingKey = null
                                    dragOffset = 0f
                                },
                                onVerticalDrag = { change, amount ->
                                    // 손잡이에서 받은 움직임은 목록 스크롤로 넘기지 않는다
                                    change.consume()
                                    dragOffset += amount
                                    val from = order.indexOf(itemKey)
                                    if (from < 0) return@detectVerticalDragGestures
                                    val threshold = heightOf(itemKey) * SwapThreshold
                                    if (dragOffset >= threshold && from < order.lastIndex) {
                                        order = order.toMutableList().also { it.add(from + 1, it.removeAt(from)) }
                                        dragOffset -= heightOf(itemKey)
                                    } else if (dragOffset <= -threshold && from > 0) {
                                        order = order.toMutableList().also { it.add(from - 1, it.removeAt(from)) }
                                        dragOffset += heightOf(itemKey)
                                    }
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

/** 회선 줄 하나의 최소 높이. 끌어서 자리를 바꿀 때 기준으로 쓴다 (실제 높이는 그려진 값을 잰다) */
internal val LineRowHeight = 64.dp

/** 손가락이 줄 높이의 이 비율만큼 움직이면 이웃 줄과 자리를 바꾼다 (절반보다 조금 크게: 바꾼 직후 되돌아가지 않게) */
private const val SwapThreshold = 0.6f

/**
 * 회선 순서를 바꾸는 손잡이(≡). 이 영역에서만 위아래 끌기를 받는다.
 * 화면 읽기(TalkBack)에서는 "위로 이동"·"아래로 이동" 동작으로도 순서를 바꿀 수 있게 한다.
 */
@Composable
private fun DragHandle(
    index: Int,
    lastIndex: Int,
    dragging: Boolean,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KtmyrTheme.colors
    val actions = buildList {
        if (index > 0) add(CustomAccessibilityAction("위로 이동") { onMove(index, index - 1); true })
        if (index < lastIndex) add(CustomAccessibilityAction("아래로 이동") { onMove(index, index + 1); true })
    }
    Box(
        modifier
            .size(width = 40.dp, height = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (dragging) colors.stage else Color.Transparent)
            .semantics {
                contentDescription = "순서 바꾸기"
                customActions = actions
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_drag_handle), contentDescription = null,
            tint = if (dragging) colors.accent else colors.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 회선 목록 위에 붙이는 안내 한 줄. 회선이 둘 이상일 때만 보여 준다 */
@Composable
internal fun LineReorderHint(modifier: Modifier = Modifier) {
    Text(
        "오른쪽 ≡ 를 위아래로 끌면 순서를 바꿀 수 있어요",
        fontSize = 12.sp, lineHeight = 17.sp, color = KtmyrTheme.colors.muted,
        modifier = modifier,
    )
}
