import SwiftUI
import Testing
import UIKit
@testable import LEAP

@MainActor
struct ActionLayoutTests {
    /// 너비가 넉넉하면 한 줄에, 좁고 글자가 크면 두 줄에 놓는다. 각 단추의 누를 자리는 48pt 이상이다.
    private func checkPair(_ pair: some View) {
        func measure(_ width: CGFloat, _ size: DynamicTypeSize) -> CGSize {
            UIHostingController(rootView: pair.dynamicTypeSize(size))
                .sizeThatFits(in: CGSize(width: width, height: 1_000))
        }
        let beside = measure(320, .large)
        let stacked = measure(228, .accessibility3)
        #expect(beside.height >= 48 && beside.height < 96)
        #expect(stacked.height >= 96 && stacked.width <= 228.5)
    }

    @Test func goalAndIdeaActionsWrapAsAPair() {
        for (first, last) in [("진행 내역", "AI에게 묻기"), ("오늘은 숨기기", "점검 예약")] {
            checkPair(InlineActions {
                Button(first) {}
            } trailing: {
                Button(last) {}
            })
        }
    }

    @Test func cancellationActionsFitBeforeAndAfterChoosingAChannel() {
        for enabled in [false, true] {
            checkPair(CancelButtons {
                Button {} label: { Text("해지하기").frame(maxWidth: .infinity, maxHeight: .infinity) }
                    .buttonStyle(ChatButtonStyle(look: .filled))
                    .disabled(!enabled)
                Button {} label: { Text("그대로 두기").frame(maxWidth: .infinity, maxHeight: .infinity) }
                    .buttonStyle(ChatButtonStyle(look: .outlined))
            })
        }
    }

    @Test func failedRecordsUseTheErrorBandForBothMarkAndText() {
        let failure = CardBand(sign: .failed, text: "저장하지 못했어요").tones
        #expect(failure.fill == Palette.dangerWash)
        #expect(failure.mark == Palette.onDangerWash && failure.ink == Palette.onDangerWash)
    }
}
