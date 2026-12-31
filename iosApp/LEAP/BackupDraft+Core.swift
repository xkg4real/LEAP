import Shared

/// 백업 파일을 잠글 비밀번호. 화면이 떠 있는 동안에만 쥐고 어디에도 적지 않는다.
struct BackupDraft: StepDraft {
    var password = ""
    /// 한 번 더 적은 것.
    var again = ""

    var isLong: Bool { password.utf16.count >= BackupFile.minPassword }
    /// 두 번 똑같이 적었다. 이때만 파일을 잠근다.
    var isSame: Bool { isLong && password == again }

    /// 한 번 더 적는 중에는 앞부분까지 맞으면 기다린다.
    var questions: [StepItem] { questions(differs: !password.hasPrefix(again)) }

    /// 비밀번호 뒤에 글자를 더한 뒤 다시 적는 창을 닫으면 이전 답은 앞부분만 맞는다.
    /// 확인 화면에서는 두 값이 끝까지 같아야 한다.
    var missingConfirmation: StepItem? {
        guard isLong, !isSame else { return nil }
        return questions(differs: true).first(where: \.isMissing)
    }

    /// 비밀번호는 넘기지 않고 규칙에 맞는지만 알려 준다.
    private func questions(differs: Bool) -> [StepItem] {
        BackupQuestionsKt.backupQuestions(
            shortest: Int32(BackupFile.minPassword), chosen: isLong, matches: isSame, differs: differs
        ).map { StepItem($0) }
    }

    /// 건너뛸 수 있는 질문이 없다.
    mutating func skip(_ key: String) {}
}
