import SwiftUI
import Testing
@testable import LEAP

@MainActor
struct PrivacyCoverTests {
    @Test func sharingAlwaysHidesRecordsEvenDuringThePermissionPrompt() {
        for phase in [ScenePhase.active, .inactive, .background] {
            for asking in [true, false] {
                let cover = PrivacyCover(phase: phase, askingPermission: asking)
                #expect(cover.mode(sharing: true, locked: false) == .sharing)
                #expect(cover.mode(sharing: true, locked: true) == .sharing)
                #expect(cover.mode(sharing: false, locked: true) == .hidden)
            }
        }
    }

    @Test func endingSharingInTheAppSwitcherKeepsTheRecordsCovered() {
        for asking in [true, false] {
            let background = PrivacyCover(phase: .background, askingPermission: asking)
            let inactive = PrivacyCover(phase: .inactive, askingPermission: asking)
            let active = PrivacyCover(phase: .active, askingPermission: asking)
            #expect(background.mode(sharing: false, locked: false) == .hidden)
            #expect(inactive.mode(sharing: false, locked: false) == (asking ? .visible : .hidden))
            #expect(active.mode(sharing: false, locked: false) == .visible)
        }
    }
}
