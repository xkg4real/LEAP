package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.automation.PayeeCategory

private val PayeeCategory.picture get() = when (this) {
    PayeeCategory.AI -> R.drawable.pay_ai
    PayeeCategory.VIDEO -> R.drawable.pay_video
    PayeeCategory.MUSIC -> R.drawable.pay_music
    PayeeCategory.BOOK -> R.drawable.pay_book
    PayeeCategory.GAME -> R.drawable.pay_game
    PayeeCategory.TICKET -> R.drawable.pay_ticket
    PayeeCategory.CLOUD -> R.drawable.pay_cloud
    PayeeCategory.SHOPPING -> R.drawable.pay_shopping
    PayeeCategory.GROCERY -> R.drawable.pay_grocery
    PayeeCategory.CONVENIENCE -> R.drawable.pay_convenience
    PayeeCategory.CAFE -> R.drawable.pay_cafe
    PayeeCategory.DINING -> R.drawable.pay_dining
    PayeeCategory.DELIVERY -> R.drawable.pay_delivery
    PayeeCategory.FASHION -> R.drawable.pay_fashion
    PayeeCategory.BEAUTY -> R.drawable.pay_beauty
    PayeeCategory.HOME -> R.drawable.pay_home
    PayeeCategory.ELECTRONICS -> R.drawable.pay_electronics
    PayeeCategory.KIDS -> R.drawable.pay_kids
    PayeeCategory.PET -> R.drawable.pay_pet
    PayeeCategory.HOBBY -> R.drawable.pay_hobby
    PayeeCategory.SPORTS -> R.drawable.pay_sports
    PayeeCategory.TRANSIT -> R.drawable.pay_transit
    PayeeCategory.CAR -> R.drawable.pay_car
    PayeeCategory.TRAVEL -> R.drawable.pay_travel
    PayeeCategory.HEALTH -> R.drawable.pay_health
    PayeeCategory.WASH -> R.drawable.pay_wash
    PayeeCategory.TELECOM -> R.drawable.pay_telecom
    PayeeCategory.UTILITY -> R.drawable.pay_utility
    PayeeCategory.INSURANCE -> R.drawable.pay_insurance
    PayeeCategory.FINANCE -> R.drawable.pay_finance
    PayeeCategory.EDUCATION -> R.drawable.pay_education
    PayeeCategory.GIVING -> R.drawable.pay_giving
    PayeeCategory.BUSINESS -> R.drawable.pay_business
    PayeeCategory.OTHER -> R.drawable.pay_other
}

/**
 * 결제처 앞에 놓는 그림. 이름은 공용 코어의 `payeeMark`가 고른다. 그림은 pictograms/build.py가 만들므로 직접 고치지 않는다.
 * 허락받지 않은 회사의 로고는 넣지 않는다. 근거는 docs/brand-services.md에 있다.
 */
private val pictures = PayeeCategory.entries.associate { it.mark to it.picture } + ("brand-figma" to R.drawable.brand_figma)

internal fun picture(name: String) = pictures[name]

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
    "done" -> R.drawable.ic_done
    else -> R.drawable.ic_receipt
}
