package io.github.jaeseongyang828.ktmyrwidget.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.LoginStepHeader
import io.github.jaeseongyang828.ktmyrwidget.ui.onboarding.StepPosition
import io.github.jaeseongyang828.ktmyrwidget.ui.theme.KtmyrTheme

/**
 * 로그인 버튼 화면.
 *
 * 로그인은 앱 안의 순수 안드로이드 화면([LoginActivity])에서 한다. 이 화면은 그 화면을 여는 버튼 하나만 보여 준다.
 * (Compose 안에 WebView를 넣던 방식은 갤럭시에서 터치가 막혀서 v1.0.5에서 버렸다.)
 * 로그인 화면에서 뒤로 나오면 이 화면으로 돌아오고, 언제든 버튼을 다시 눌러 열 수 있다.
 */
@Composable
fun LoginButtonScreen(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    /** 첫 실행이면 단계 표시("1 / 4")와 뒤로 가기(환영 화면으로). 로그인이 풀려 다시 로그인할 때는 없다 */
    firstRun: Pair<StepPosition, () -> Unit>? = null,
) {
    val colors = KtmyrTheme.colors
    Column(modifier.fillMaxSize().background(colors.bg).padding(horizontal = 24.dp)) {
        if (firstRun != null) {
            LoginStepHeader(firstRun.first, onBack = firstRun.second, modifier = Modifier.padding(bottom = 16.dp))
        }
        Spacer(Modifier.height(if (firstRun != null) 8.dp else 32.dp))
        Text(
            "마이알뜰폰 계정으로\n로그인해 주세요",
            fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp, color = colors.text,
        )
        Text(
            "로그인 화면에서 아이디·비밀번호를 입력해요.\n비밀번호는 이 앱에 저장하지 않아요.",
            fontSize = 14.sp, lineHeight = 21.sp, color = colors.sub,
            modifier = Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onLogin,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text("마이알뜰폰 로그인하기", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "네이버 로그인·휴대폰 인증(PASS)도\n로그인 화면에서 그대로 할 수 있어요",
            fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        Spacer(Modifier.height(28.dp))
    }
}
