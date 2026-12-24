package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** 라이선스 전문은 assets의 `이름-LICENSE.txt`에 있다. 1.0에 넣을 Play Integrity에는 Google의 별도 약관이 적용되므로 배포할 때 더한다. */
internal val licenses = listOf(
    Triple("Apache", "AndroidX, Jetpack Compose, Kotlin", "앱 화면과 실행에 쓰는 라이브러리 · Apache License 2.0"),
    Triple("Pretendard", "Pretendard", "서체 · SIL Open Font License 1.1"),
    Triple("Lucide", "Lucide", "아이콘 · ISC License"),
    Triple("LobeHub", "LobeHub Icons", "ChatGPT 로고 원본 · MIT License"),
    Triple("SimpleIcons", "Simple Icons", "서비스 로고 원본 · CC0 1.0"),
)

/** 80자에 맞춰 끊은 줄을 문단으로 다시 잇는다. */
internal fun paragraphs(text: String) =
    text.trim().split(Regex("\\n\\s*\\n")).map { it.trim().replace(Regex("\\s*\\n\\s*"), " ") }

@Composable
internal fun LicenseScreen(c: Concept) {
    val chosen = licenses.find { it.first == c.route.id }
    if (chosen == null) {
        Title("오픈소스 라이선스")
        Gap(12)
        Note("LEAP에 포함한 서체, 아이콘과 라이브러리예요. 상표와 로고의 권리는 각 회사에 있으며 LEAP과 제휴했다는 뜻이 아니에요.")
        Gap(12)
        for ((id, name, use) in licenses) LineItem(name, use) { c.open(Page.LICENSES, id) }
        return
    }
    val context = LocalContext.current
    val text = remember(chosen) { paragraphs(context.assets.open("${chosen.first}-LICENSE.txt").bufferedReader().use { it.readText() }) }
    Title(chosen.second)
    SelectionContainer {
        Column {
            for (part in text) {
                Gap(12)
                Text(part, color = ink, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
