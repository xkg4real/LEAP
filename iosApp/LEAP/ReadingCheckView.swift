import SwiftUI

/// 공용 코어가 아이폰에서도 안드로이드처럼 읽는지 눈으로 확인하는 개발용 화면.
struct ReadingCheckView: View {
    private let rows = Example.all.map { example in
        (example: example, reading: PaymentReader.read(app: Example.app, title: Example.app, body: example.body))
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(rows, id: \.example.id) { row in
                        ReadingRow(example: row.example, reading: row.reading)
                    }
                } header: {
                    Text("지어낸 알림 \(rows.count)건")
                } footer: {
                    Text("개발 확인용 화면입니다. 실제 알림을 읽지 않고, 아무것도 저장하거나 보내지 않습니다.")
                }
            }
            .navigationTitle("알림 읽기 확인")
        }
    }
}

private struct ReadingRow: View {
    let example: Example
    let reading: Reading?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            summary
            Text(status)
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Text(example.body)
                .font(.footnote)
                .foregroundStyle(.secondary)
                .padding(.top, 4)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }

    /// 큰 글자에서는 이름과 금액을 위아래로 놓아 잘리지 않게 한다.
    private var summary: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 12))
        return layout {
            Text(reading?.merchant ?? "기록하지 않음")
                .foregroundStyle(reading == nil ? .secondary : .primary)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let reading {
                Text(reading.price)
                    .monospacedDigit()
            }
        }
        .font(.headline)
    }

    private var status: String {
        switch reading?.kind {
        case .paid: "결제"
        case .cancelled: "승인 취소"
        case .partlyCancelled: "부분 취소"
        case nil: example.note
        }
    }
}

#Preview {
    ReadingCheckView()
}
