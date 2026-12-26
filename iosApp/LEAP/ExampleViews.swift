import SwiftUI

struct ScenariosView: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("체험 시나리오") }
}

struct PerksView: View {
    var body: some View { Page {}.barTitle("혜택") }
}

struct PerksInfo: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("혜택") }
}

struct BenefitDetail: View {
    let id: String
    var body: some View { Page {}.barTitle("혜택") }
}

struct SubscriptionDetail: View {
    let id: String
    var body: some View { Page {}.barTitle("구독 상세") }
}

struct BillDetail: View {
    let id: String
    var body: some View { Page {}.barTitle("고정비 상세") }
}
