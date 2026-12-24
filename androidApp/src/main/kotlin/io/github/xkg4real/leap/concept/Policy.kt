package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

internal const val POLICY_ASSET = "privacy-policy.md"

internal sealed interface PolicyBlock {
    data class Heading(val text: String, val main: Boolean) : PolicyBlock
    data class Notice(val text: String) : PolicyBlock
    data class Body(val text: String) : PolicyBlock
    data class Item(val mark: String, val text: String) : PolicyBlock

    /** 표의 한 줄. 휴대폰에서는 네 칸짜리 표를 읽을 수 없으므로 첫 칸을 제목으로 삼아 풀어 쓴다. */
    data class Entry(val title: String, val fields: List<Pair<String, String>>) : PolicyBlock
}

private val numbered = Regex("^([0-9]+\\.) (.+)")
private val rule = Regex(":?-+:?")

/** docs/privacy-policy.md에 쓰는 표기만 읽는다. 범용 Markdown 해석기가 아니다. */
internal fun policyBlocks(markdown: String): List<PolicyBlock> = buildList {
    var columns: List<String>? = null
    for (line in markdown.lineSequence().map { it.trim() }) {
        if (!line.startsWith("|")) columns = null
        val item = numbered.find(line)
        when {
            line.isEmpty() -> Unit
            line.startsWith("|") -> {
                val cells = line.removeSurrounding("|").split("|").map { it.trim() }
                val head = columns
                if (head == null) columns = cells
                else if (!cells.all(rule::matches)) add(PolicyBlock.Entry(cells.first(), head.drop(1).zip(cells.drop(1))))
            }
            line.startsWith("# ") -> add(PolicyBlock.Heading(line.drop(2), true))
            line.startsWith("## ") -> add(PolicyBlock.Heading(line.drop(3), false))
            line.startsWith("> ") -> add(PolicyBlock.Notice(line.drop(2)))
            line.startsWith("- ") -> add(PolicyBlock.Item("•", line.drop(2)))
            item != null -> add(PolicyBlock.Item(item.groupValues[1], item.groupValues[2]))
            else -> add(PolicyBlock.Body(line))
        }
    }
}

private val link = Regex("\\[([^]]+)]\\(([^)]+)\\)")

internal fun policyText(raw: String): AnnotatedString = buildAnnotatedString {
    // 앱에서는 주소를 그대로 보여 준다. 저장소 안의 상대 경로는 앱에서 열 수 없으므로 이름만 남긴다.
    val text = link.replace(raw) {
        val (label, target) = it.destructured
        if (target.startsWith("http")) "$label($target)" else label
    }
    text.split("**").forEachIndexed { index, part ->
        if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}

@Composable
internal fun PolicyScreen() {
    val context = LocalContext.current
    val blocks = remember(context) {
        policyBlocks(context.assets.open(POLICY_ASSET).bufferedReader().use { it.readText() })
    }
    val body = MaterialTheme.typography.bodyMedium
    for (block in blocks) when (block) {
        is PolicyBlock.Heading -> if (block.main) Title(block.text) else {
            Gap(28)
            Section(block.text)
        }
        is PolicyBlock.Notice -> {
            Gap(14)
            Text(policyText(block.text), color = danger, style = body)
        }
        is PolicyBlock.Body -> {
            Gap(12)
            Text(policyText(block.text), color = ink, style = body)
        }
        is PolicyBlock.Item -> {
            Gap(8)
            Row(Modifier.fillMaxWidth()) {
                Text(block.mark, color = muted, style = body)
                Gap(8)
                Text(policyText(block.text), Modifier.weight(1f), color = ink, style = body)
            }
        }
        is PolicyBlock.Entry -> {
            Gap(16)
            Column(Modifier.fillMaxWidth()) {
                Text(policyText(block.title), color = ink, style = MaterialTheme.typography.titleSmall)
                for ((name, value) in block.fields) {
                    Gap(4)
                    // 두 칸짜리 표는 제목과 내용만으로 뜻이 통한다.
                    val text = if (block.fields.size == 1) value else "**$name** $value"
                    Text(policyText(text), color = ink, style = body)
                }
            }
        }
    }
}
