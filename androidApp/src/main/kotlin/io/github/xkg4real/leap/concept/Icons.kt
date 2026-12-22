package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import androidx.compose.ui.graphics.Color

internal data class BrandIcon(val resource: Int, val background: Color, val scale: Float)

// Native multicolour drawables, kept separate from tintable navigation and category icons.
private val brands = mapOf(
    "chatgpt" to BrandIcon(R.drawable.brand_chatgpt, Color.White, .73f),
    "netflix" to BrandIcon(R.drawable.brand_netflix, Color(0xFF080808), .67f),
    "spotify" to BrandIcon(R.drawable.brand_spotify, Color(0xFF10291E), .72f),
    "youtube" to BrandIcon(R.drawable.brand_youtube, Color(0xFFFFEDED), .72f),
    "claude" to BrandIcon(R.drawable.brand_claude, Color(0xFFFFEFE5), .71f),
    "hana" to BrandIcon(R.drawable.brand_hana, Color(0xFFE6F4F1), .64f),
)

internal fun brandIcon(name: String) = brands[name]

internal fun glyph(name: String) = when (name) {
    "home" -> R.drawable.ic_home
    "bank" -> R.drawable.ic_bank
    "income" -> R.drawable.ic_salary
    "savings" -> R.drawable.ic_savings
    "subs" -> R.drawable.ic_subs
    "fixed" -> R.drawable.ic_fixed
    "gift" -> R.drawable.ic_gift
    "more" -> R.drawable.ic_more
    "bell" -> R.drawable.ic_bell
    "next" -> R.drawable.ic_next
    "back" -> R.drawable.ic_back
    "down" -> R.drawable.ic_down
    "external" -> R.drawable.ic_external
    "check" -> R.drawable.ic_check
    "calendar" -> R.drawable.ic_calendar
    "shield" -> R.drawable.ic_shield
    "history" -> R.drawable.ic_history
    "eye" -> R.drawable.ic_eye
    "folder" -> R.drawable.ic_folder
    "help" -> R.drawable.ic_help
    "chat" -> R.drawable.ic_chat
    "goal" -> R.drawable.ic_goal
    "receipt" -> R.drawable.ic_receipt
    "mobile" -> R.drawable.ic_mobile
    "insurance" -> R.drawable.ic_insurance
    "power" -> R.drawable.ic_power
    "done" -> R.drawable.ic_done
    else -> R.drawable.ic_receipt
}
