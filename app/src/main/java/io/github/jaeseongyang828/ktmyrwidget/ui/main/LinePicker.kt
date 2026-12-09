package io.github.jaeseongyang828.ktmyrwidget.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jaeseongyang828.ktmyrwidget.R
import io.github.jaeseongyang828.ktmyrwidget.data.UsageLine
import io.github.jaeseongyang828.ktmyrwidget.data.lineKey
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme

/**
 * 회선 목록에서 한 줄에 보여 줄 이름. 요금제 이름을 먼저 쓰고, 없으면 번호, 그것도 없으면 "회선"
 * (같은 요금제를 쓰는 회선이 둘이면 아래 줄의 번호로 구분한다).
 */
internal fun lineTitle(line: UsageLine): String =
    line.planName?.takeIf { it.isNotBlank() }
        ?: line.phoneMasked?.takeIf { it.isNotBlank() }
        ?: "회선"

/** 이름 아래 작은 줄: "010-12**-34** · 대표번호" (없는 값은 빼고) */
internal fun lineSubtitle(line: UsageLine): String {
    val title = lineTitle(line)
    return listOfNotNull(
        line.phoneMasked?.takeIf { it.isNotBlank() && it != title },
        "대표번호".takeIf { line.primary },
        "회선 인증 필요".takeIf { !line.authenticated },
    ).joinToString(" · ")
}

/**
 * 회선 하나를 고르는 줄. 누르면 그 회선으로 바꾼다.
 * 고른 회선은 테마 색 바탕과 체크 표시로 알리고, 화면 읽기에는 "선택됨"으로 읽힌다.
 *
 * @param trailing 오른쪽 끝에 덧붙일 것 (회선 순서를 바꾸는 손잡이, v1.4.2)
 */
@Composable
internal fun LineOption(
    line: UsageLine,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = KtmyrTheme.colors
    val subtitle = lineSubtitle(line)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.stage else colors.bg)
            .selectable(selected = selected, enabled = line.authenticated, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_phone), contentDescription = null, tint = colors.sub, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                lineTitle(line), fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_check), contentDescription = "선택됨", tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        trailing?.invoke()
    }
}

/**
 * 홈 화면에서 회선을 고르는 시트. 회선이 2개 이상일 때만 연다.
 * 고르면 바로 닫히고 그 회선의 사용량을 새로 가져온다.
 *
 * v1.4.2: 줄 오른쪽의 손잡이(≡)를 위아래로 끌어 회선 순서를 바꿀 수 있다. 바꾼 순서는 드래그가 끝날 때
 * [onReorder]로 넘겨 저장하고(회선 키 목록), 앱 화면·위젯 설정의 회선 목록이 모두 그 순서를 따른다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinePickerSheet(
    lines: List<UsageLine>,
    selectedSeq: String?,
    onPick: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = KtmyrTheme.colors
    // 저장된 선택이 목록에 없으면 첫 회선을 보고 있으므로 그것을 선택된 것으로 보여 준다
    val checked = lines.firstOrNull { it.seq == selectedSeq }?.seq ?: lines.firstOrNull()?.seq
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bg,
        contentColor = colors.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.line) },
    ) {
        LinePickerContent(
            lines = lines,
            checkedSeq = checked,
            onPick = onPick,
            onReorder = onReorder,
            modifier = Modifier.navigationBarsPadding(),
        )
    }
}

/**
 * 회선 고르기 시트의 내용. 시트(BottomSheet) 없이도 그릴 수 있게 떼어 두어, 화면 그림 테스트로
 * 손잡이 배치를 확인한다.
 */
@Composable
internal fun LinePickerContent(
    lines: List<UsageLine>,
    checkedSeq: String?,
    onPick: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KtmyrTheme.colors
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Text(
                "회선 선택", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, color = colors.text,
                modifier = Modifier.semantics { contentDescription = "회선 선택" },
            )
            Text(
                "사용량을 볼 회선을 골라 주세요", fontSize = 13.sp, lineHeight = 18.sp, color = colors.sub,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (lines.size > 1) {
                LineReorderHint(Modifier.padding(top = 2.dp))
            }
            Column(
                Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PickerLineList(
                    lines = lines,
                    checkedSeq = checkedSeq,
                    onPick = onPick,
                    onReorder = onReorder,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * 회선 고르기 시트의 회선 목록 (v1.4.2). 드래그·자리 바꾸기 로직은 세 화면이 함께 쓰는
 * [ReorderableLineList]에 있고(그 파일), 여기서는 고르는 줄([LineOption])에 손잡이를 붙인다.
 */
@Composable
private fun PickerLineList(
    lines: List<UsageLine>,
    checkedSeq: String?,
    onPick: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    ReorderableLineList(
        items = lines,
        keyOf = ::lineKey,
        onReorder = onReorder,
    ) { line, rowModifier, handle ->
        LineOption(
            line = line,
            selected = line.seq == checkedSeq,
            onClick = { onPick(line.seq) },
            modifier = rowModifier,
            trailing = handle,
        )
    }
}
