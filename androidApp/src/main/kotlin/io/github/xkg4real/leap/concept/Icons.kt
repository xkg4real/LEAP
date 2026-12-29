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

/** 앱이 정한 종류와 메뉴의 그림. 두 앱이 같은 이름에 같은 그림을 쓰도록 공용 코어의 [kindPictures]와 맞춘다. */
private val kinds = mapOf(
    "savings" to R.drawable.kind_savings,
    "bank" to R.drawable.kind_bank,
    "income" to R.drawable.kind_salary,
    "receipt" to R.drawable.kind_expense,
    "subs" to R.drawable.kind_subs,
    "goal" to R.drawable.kind_goal,
    "calendar" to R.drawable.kind_calendar,
    "deposit" to R.drawable.kind_deposit,
    "cma" to R.drawable.kind_cma,
    "invest" to R.drawable.kind_invest,
    "cash" to R.drawable.kind_cash,
    "loan" to R.drawable.kind_loan,
    "asset" to R.drawable.kind_asset,
    "transfer" to R.drawable.kind_transfer,
    "incoming" to R.drawable.kind_incoming,
    "outgoing" to R.drawable.kind_outgoing,
    "fixed" to R.drawable.kind_fixed,
    "together" to R.drawable.kind_together,
    "cap" to R.drawable.kind_cap,
    "task" to R.drawable.kind_task,
    "check" to R.drawable.kind_done,
    "history" to R.drawable.kind_history,
    "detect" to R.drawable.kind_detect,
    "search" to R.drawable.kind_search,
    "chat" to R.drawable.kind_chat,
    "bell" to R.drawable.kind_bell,
    "lock" to R.drawable.kind_lock,
    "gift" to R.drawable.kind_gift,
    "space" to R.drawable.kind_space,
    "storage" to R.drawable.kind_storage,
    "sample" to R.drawable.kind_sample,
    "guide" to R.drawable.kind_guide,
    "paste" to R.drawable.kind_paste,
)

/**
 * 목록 앞에 놓는 그림. 결제처의 이름은 공용 코어의 `payeeMark`가 고른다. 그림은 pictograms/build.py가 만들므로 직접 고치지 않는다.
 * 허락받지 않은 회사의 로고는 넣지 않는다. 근거는 docs/brand-services.md에 있다.
 */
private val pictures = PayeeCategory.entries.associate { it.mark to it.picture } + kinds + ("brand-figma" to R.drawable.brand_figma)

/** 모르는 이름에는 업종을 모르는 결제처와 같은 영수증 그림을 쓴다. */
internal fun picture(name: String) = pictures[name] ?: R.drawable.pay_other

/** 화면을 조작하는 자리에만 쓰는 선 아이콘. 목록 앞에는 [picture]의 그림을 쓴다. */
internal fun glyph(name: String) = when (name) {
    "home" -> R.drawable.ic_home
    "subs" -> R.drawable.ic_subs
    "chat" -> R.drawable.ic_chat
    "goal" -> R.drawable.ic_goal
    "more" -> R.drawable.ic_more
    "bell" -> R.drawable.ic_bell
    "next" -> R.drawable.ic_next
    "back" -> R.drawable.ic_back
    "down" -> R.drawable.ic_down
    "done" -> R.drawable.ic_done
    "check" -> R.drawable.ic_check
    "shield" -> R.drawable.ic_shield
    "external" -> R.drawable.ic_external
    else -> R.drawable.ic_receipt
}
