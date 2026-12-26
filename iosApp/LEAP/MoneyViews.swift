import SwiftUI

struct MonthView: View {
    var body: some View { Page {}.barTitle("정기지출") }
}

struct SubscriptionsView: View {
    let showsRecords: Bool
    var body: some View { Page {}.spaceBar("구독", asks: true) }
}

struct FixedView: View {
    var body: some View { Page {}.spaceBar("고정비", asks: true) }
}

struct BankView: View {
    var body: some View { Page {}.spaceBar("입출금", asks: true) }
}

/// 자산 공간의 내용. 바깥의 `Page`는 공간 상세가 만든다.
struct AssetSpace: View {
    var body: some View { EmptyView() }
}
