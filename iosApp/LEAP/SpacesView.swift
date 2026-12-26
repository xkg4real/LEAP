import SwiftUI

struct SpacesView: View {
    var body: some View { Page {}.brandBar() }
}

struct SpaceDetail: View {
    let key: String
    var body: some View { Page {}.spaceBar("공간") }
}
