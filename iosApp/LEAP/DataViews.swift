import SwiftUI

struct DataView: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("데이터 관리") }
}

struct BackupSheet: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("백업 만들기") }
}

struct RestoreSheet: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("백업에서 되살리기") }
}

/// 기록 파일을 열지 못한 첫 화면.
struct UnreadableView: View {
    var body: some View { Page {} }
}
