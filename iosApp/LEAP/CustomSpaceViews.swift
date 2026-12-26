import SwiftUI

struct CustomSpaceDetail: View {
    let id: String
    var body: some View { Page {}.barTitle("맞춤 공간") }
}

struct SpaceSheet: View {
    let id: String?
    var body: some View { Page(isQuiet: true) {} }
}

struct SavePlanSheet: View {
    let target: PlanTarget
    var body: some View { Page(isQuiet: true) {} }
}

/// 월급에서 뺀 항목과 남는 금액.
struct PlanTable: View {
    let plan: PlanValues
    var body: some View { ForEach(plan.rows) { ValueRow(title: $0.title, value: $0.price) } }
}
