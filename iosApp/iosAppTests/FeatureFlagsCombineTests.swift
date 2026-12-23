import XCTest

// Xcode also builds this target when running only the Release UI tests.
// The shipping app deliberately keeps Swift testability disabled.
#if DEBUG
import Combine
@testable import iosApp

/// Tests for the Combine publisher bridge on FeatureFlags.
///
/// These tests use a custom stream provider so they do not require a live
/// KMP runtime. Each test exercises one observable behavior of
/// `FeatureFlags.publisher(for:)`.
final class FeatureFlagsCombineTests: XCTestCase {

    private var cancellables: Set<AnyCancellable> = []

    override func tearDown() {
        cancellables.removeAll()
        super.tearDown()
    }

    // MARK: - Helpers

    /// Builds a FeatureFlags whose stream immediately emits the given values and finishes.
    private func makeFlags<T>(emitting values: [T]) -> FeatureFlags {
        FeatureFlags(streamProvider: { _ in
            AsyncStream<Any> { continuation in
                for value in values {
                    continuation.yield(value as Any)
                }
                continuation.finish()
            }
        })
    }

    // MARK: - publisher(for:) exists and returns AnyPublisher


    func test_publisher_returnsAnyPublisher() {
        let flags = makeFlags(emitting: [20] as [Int])
        let flag = SampleParameter<Int>(key: "limit", defaultValue: 12)

        // The type annotation is the assertion: this line fails to compile
        // if publisher(for:) does not exist or returns the wrong type.
        let publisher: AnyPublisher<Int, Never> = flags.publisher(for: flag)

        XCTAssertNotNil(publisher)
    }

    // MARK: - Values are forwarded from AsyncStream to publisher


    func test_publisher_forwardsValueFromStream() {
        let exp = expectation(description: "receives value from stream")
        let flags = makeFlags(emitting: [20] as [Int])
        let flag = SampleParameter<Int>(key: "item_limit", defaultValue: 12)

        var received: [Int] = []

        flags.publisher(for: flag)
            .sink { value in
                received.append(value)
                exp.fulfill()
            }
            .store(in: &cancellables)

        waitForExpectations(timeout: 1.0)
        XCTAssertEqual(received, [20])
    }

    // MARK: - Multiple values are forwarded in order

    func test_publisher_forwardsMultipleValuesInOrder() {
        let exp = expectation(description: "receives all values")
        exp.expectedFulfillmentCount = 3

        let flags = makeFlags(emitting: [12, 30, 7] as [Int])
        let flag = SampleParameter<Int>(key: "limit", defaultValue: 12)

        var received: [Int] = []

        flags.publisher(for: flag)
            .sink { value in
                received.append(value)
                exp.fulfill()
            }
            .store(in: &cancellables)

        waitForExpectations(timeout: 1.0)
        XCTAssertEqual(received, [12, 30, 7])
    }

    // MARK: - Default value is used when cast fails

    func test_publisher_usesDefaultValueOnCastFailure() {
        let exp = expectation(description: "receives default value")

        // Stream emits a String but the flag expects Int — cast fails, default is used.
        let flags = FeatureFlags(streamProvider: { _ in
            AsyncStream<Any> { continuation in
                continuation.yield("not a number" as Any)
                continuation.finish()
            }
        })
        let flag = SampleParameter<Int>(key: "flag", defaultValue: 20)

        var received: [Int] = []

        flags.publisher(for: flag)
            .sink { value in
                received.append(value)
                exp.fulfill()
            }
            .store(in: &cancellables)

        waitForExpectations(timeout: 1.0)
        // cast returns defaultValue (true) when the raw value is not Int
        XCTAssertEqual(received, [20])
    }

    // MARK: - Cancellation stops the underlying Task

    /// Cancelling the subscription must stop the bridging Task, preventing leaks.
    func test_publisher_cancellationStopsTask() {
        let finishExp = expectation(description: "stream terminates after cancel")

        let flags = FeatureFlags(streamProvider: { _ in
            AsyncStream<Any> { continuation in
                continuation.onTermination = { _ in
                    finishExp.fulfill()
                }
                // Stream stays open; values arrive only after cancel in this test.
            }
        })

        let flag = SampleParameter<Int>(key: "persistent", defaultValue: 12)

        // Subscribe then immediately cancel by not retaining the AnyCancellable.
        flags.publisher(for: flag)
            .sink { _ in }
            .cancel()

        waitForExpectations(timeout: 1.0)
    }
}
#endif
