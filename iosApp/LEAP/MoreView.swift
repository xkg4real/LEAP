import SwiftUI

struct MoreView: View {
    var body: some View { Page {}.brandBar() }
}

struct ActivityLog: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("활동 기록") }
}

struct PrivacyView: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("개인정보 보호") }
}

struct PolicyView: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("개인정보 처리방침") }
}
