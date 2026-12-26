import SwiftUI

struct GoalsView: View {
    var body: some View { Page {}.brandBar() }
}

/// 목표를 얼마나 채웠는지 보여 주는 막대와 글.
struct GoalBar: View {
    let goal: GoalRow
    var body: some View { Text(goal.summary).textStyle(.label) }
}

struct GoalReview: View {
    let id: String
    var body: some View { Page {}.barTitle("목표 검토") }
}

struct GoalPicker: View {
    var body: some View { Page {}.barTitle("목표 선택") }
}

struct GoalSheet: View {
    let id: String?
    let forPlan: Bool
    var body: some View { Page(isQuiet: true) {} }
}
