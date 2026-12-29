import XCTest

final class CheckoutPolicyTests: XCTestCase {
    private let app = XCUIApplication()

    @discardableResult
    private func capture(_ name: String) -> XCUIScreenshot {
        let screenshot = app.screenshot()
        let frame = XCTAttachment(data: screenshot.pngRepresentation, uniformTypeIdentifier: "public.png")
        frame.name = name
        frame.lifetime = .keepAlways
        add(frame)
        return screenshot
    }

    private func element(_ label: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", label))
            .firstMatch
    }

    @discardableResult
    private func expect(_ label: String, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        let item = element(label)
        XCTAssertTrue(
            item.waitForExistence(timeout: 12), "Missing \(label)\n\(app.debugDescription)", file: file, line: line
        )
        return item
    }

    #if DEBUG
    @discardableResult
    private func reveal(_ label: String) -> XCUIElement {
        let item = element(label)
        for _ in 0..<4 where !item.isHittable {
            app.swipeUp()
        }
        return expect(label)
    }

    private func assertInspectorBackgroundReachesBothEdges(_ screenshot: XCUIScreenshot) throws {
        let image = try XCTUnwrap(screenshot.image.cgImage)
        let bytes = try XCTUnwrap(image.dataProvider?.data) as Data
        let bytesPerPixel = image.bitsPerPixel / 8
        func pixel(_ column: Int, _ row: Int) -> Data {
            let offset = row * image.bytesPerRow + column * bytesPerPixel
            return bytes.subdata(in: offset..<(offset + bytesPerPixel))
        }

        // Compare with the list margin, away from the clock, rounded corners and home indicator.
        let background = pixel(image.width / 50, image.height / 2)
        XCTAssertEqual(pixel(image.width / 4, 2), background)
        XCTAssertEqual(pixel(image.width / 4, image.height - 3), background)
    }

    func testFlagDetailsAndFeatureSelection() {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("Inspect feature flags").tap()
        expect("CheckoutFlags").tap()
        XCTAssertFalse(element("checkout.limit").exists)
        let search = expect("Search flags")
        search.tap()
        search.typeText("maxItems")
        expect("35 · Default").tap()
        expect("Flag details")
        reveal("Build default")
        reveal("Base default")
        reveal("size")
        reveal("getMaxItems()")
        capture("Flag details")
        expect("Close details").tap()
        expect("Clear search").tap()
        XCTAssertFalse(element("checkout.limit").exists)
        expect("All features").tap()
        expect("PromotionsFlags").tap()
        expect("promo.banner")
        XCTAssertFalse(element("ui.compact").exists)
    }

    func testEqualOverrideChangesOnlyTheLiveSource() {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("DEFAULT · build default 35")
        expect("Inspect feature flags").tap()
        let search = expect("Search flags")
        search.tap()
        search.typeText("checkout.limit")
        expect("Edit override").tap()
        app.buttons["Save"].tap()
        expect("35 · Override")
        expect("Close inspector").tap()
        expect("OVERRIDE · build default 35")
        expect("Freeze current limit").tap()
        expect("Snapshot: 35 · OVERRIDE")
        expect("Inspect feature flags").tap()
        expect("Reset all").tap()
        expect("Reset 1 override?")
        app.buttons["Reset"].tap()
        expect("Close inspector").tap()
        expect("DEFAULT · build default 35")
        expect("Snapshot: 35 · OVERRIDE")
    }

    func testBooleanSelectionReportAndUndo() {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("Inspect feature flags").tap()
        let search = expect("Search flags")
        search.tap()
        search.typeText("promo.banner")
        expect("false · Default").tap()
        expect("Flag details")
        reveal("Preview report").tap()
        expect("Review before copying")
        expect("Key · promo.banner")
        expect("Candidate · MISSING")
        app.buttons["Copy"].tap()
        expect("Edit override").tap()
        expect("Auto follows the resolver")
        let off = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Off")).firstMatch
        XCTAssertTrue(off.waitForExistence(timeout: 5))
        off.tap()
        app.buttons["Save"].tap()
        reveal("After reset")
        expect("Close details").tap()
        expect("false · Override")
        expect("Undo").tap()
        expect("false · Default")
    }

    func testSimulatedRecoveryLeavesAccountUnchanged() {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("Inspect feature flags").tap()
        expect("Offline lab").tap()
        expect("SIMULATED")
        reveal("42 · Remote")
        expect("Tools").tap()
        expect("Provider").tap()
        reveal("None observed")
        reveal("Refresh").tap()
        reveal("Refresh · Failure")
        app.buttons["Refresh"].tap()
        reveal("Refresh · Success")
        app.buttons["Done"].tap()
        reveal("70 · Remote")
        expect("Exit simulation").tap()
        expect("Close inspector").tap()
        expect("Limit: 35")
    }

    func testOneInspectorForAllModules() throws {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("Limit: 35")
        expect("Restricted preview")
        capture("Checkout lab")
        expect("Inspect feature flags").tap()
        let search = expect("Search flags")
        try assertInspectorBackgroundReachesBothEdges(capture("Inspector"))
        var previous = ""
        func find(_ key: String) {
            search.tap()
            search.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: previous.count) + key)
            previous = key
            expect(key)
        }
        for key in ["checkout.limit", "checkout.timeout", "checkout.factor", "checkout.title"] {
            find(key)
            expect("Edit override")
        }
        for key in ["checkout.enabled", "checkout.restricted", "ui.compact", "promo.banner"] {
            find(key)
            expect("Override \(key)").tap()
            expect(key == "checkout.restricted" ? "false · Override" : "true · Override")
        }
        expect("Close inspector").tap()
        expect("New checkout")
        expect("Standard access")
        expect("FEATURED   /   CHECKOUT")
        expect("Free shipping")
        capture("Debug overrides")
        expect("Inspect feature flags").tap()
        expect("Reset all").tap()
        expect("Reset 4 overrides?")
        app.buttons["Reset"].tap()
        expect("Close inspector").tap()
        expect("Classic checkout")
        expect("Restricted preview")
        expect("FEATURED   /   2.0")
        XCTAssertFalse(element("Free shipping").exists)
    }
    #else
    func testReleaseKeepsOnlyTheRolloutDynamic() {
        continueAfterFailure = false
        app.launch()
        expect("Limit: 35")
        expect("Standard access")
        XCTAssertFalse(element("Inspect feature flags").exists)
        XCTAssertFalse(element("Free shipping").exists)
        app.buttons["Refresh"].tap()
        expect("Limit: 42")
        expect("Free shipping")
        expect("Classic checkout")
        XCTAssertFalse(element("New checkout").exists)
        capture("Release rollout")
        app.buttons["Refresh"].tap()
        expect("Limit: 35")
        expect("FEATURED   /   2.0")
        XCTAssertFalse(element("Free shipping").exists)
        XCTAssertFalse(element("FEATURED   /   CHECKOUT").exists)
    }
    #endif
}
