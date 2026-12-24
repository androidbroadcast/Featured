import UIKit
import SwiftUI
import FeaturedSampleApp

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        #if DEBUG
        return DebugViewControllerKt.DebugViewController()
        #else
        return MainViewControllerKt.MainViewController()
        #endif
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
            .preferredColorScheme(.light)
    }
}
