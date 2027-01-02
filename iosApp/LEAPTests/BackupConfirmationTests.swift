import Testing
@testable import LEAP

struct BackupConfirmationTests {
    /// 두 번 같게 적고 확인 화면에서 첫 비밀번호만 늘린 다음, 다시 적는 창을 닫았다.
    @Test func closingConfirmationAfterExtendingThePasswordShowsWhySavingIsBlocked() {
        var draft = BackupDraft(password: "example-1", again: "example-1")
        #expect(draft.isSame && draft.missingConfirmation == nil)

        draft.password += "2"
        #expect(!draft.isSame)
        // 다시 적는 동안에는 맞는 앞부분을 틀렸다고 하지 않는다.
        #expect(draft.questions.first { $0.key == "again" }?.problem == nil)
        let missing = draft.missingConfirmation
        #expect(missing?.key == "again")
        #expect(missing?.problem == "앞에 적은 비밀번호와 달라요.")
        #expect(missing?.answer == nil)

        draft.again = draft.password
        #expect(draft.isSame && draft.missingConfirmation == nil)
    }
}
