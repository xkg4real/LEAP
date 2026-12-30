import Shared

/// 백업 파일을 잠글 비밀번호. 화면이 떠 있는 동안에만 쥐고 어디에도 적지 않는다.
struct BackupDraft: StepDraft {
    var password = ""
    /// 한 번 더 적은 것.
    var again = ""

    var isLong: Bool { password.utf16.count >= BackupFile.minPassword }
    /// 두 번 똑같이 적었다. 이때만 파일을 잠근다.
    var isSame: Bool { isLong && password == again }

    /// 차례로 물을 것. 비밀번호는 넘기지 않고 규칙에 맞는지만 알려 준다.
    var questions: [StepItem] {
        BackupQuestionsKt.backupQuestions(
            shortest: Int32(BackupFile.minPassword), chosen: isLong, matches: isSame,
            // 앞부분이 맞는 동안에는 아직 적는 중이다.
            differs: !password.hasPrefix(again)
        ).map { StepItem($0) }
    }

    /// 건너뛸 수 있는 질문이 없다.
    mutating func skip(_ key: String) {}
}
