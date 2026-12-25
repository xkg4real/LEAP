package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.followup.subscriptionServices

/**
 * 다른 회사의 로고 대신 보여 줄 이름의 첫 글자. 첫 글자가 같은 서비스는 두 글자로 구별한다.
 * 허락받지 않은 로고는 넣지 않는다. 근거는 docs/brand-services.md에 있다.
 */
private val initials = subscriptionServices.associate { service ->
    val same = subscriptionServices.count { it.name.first() == service.name.first() }
    service.id to service.name.take(if (same > 1) 2 else 1)
}

internal fun initials(id: String) = initials[id]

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
