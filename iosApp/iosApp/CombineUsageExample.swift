import Combine
import SwiftUI

/// Observe an integer parameter. Use the generated Kotlin getter for feature decisions.
final class ItemLimitViewModel: ObservableObject {
    @Published private(set) var maxItems: Int = 0

    private var subscription: AnyCancellable?

    func observe(flags: FeatureFlags, limit: SampleParameter<Int>) {
        subscription = flags.publisher(for: limit)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] value in self?.maxItems = value }
    }

    func stopObserving() {
        subscription = nil
    }
}

struct ItemLimitExampleView: View {
    @StateObject private var viewModel = ItemLimitViewModel()

    let flags: FeatureFlags
    let limit: SampleParameter<Int>

    var body: some View {
        Text("Item limit: \(viewModel.maxItems)")
            .onAppear { viewModel.observe(flags: flags, limit: limit) }
            .onDisappear { viewModel.stopObserving() }
    }
}
