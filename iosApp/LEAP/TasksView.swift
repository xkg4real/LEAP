import SwiftUI

struct TasksView: View {
    let first: String?
    var body: some View { Page {}.barTitle("점검 일정") }
}

struct TaskSheet: View {
    let start: TaskStart
    var body: some View { Page(isQuiet: true) {} }
}
