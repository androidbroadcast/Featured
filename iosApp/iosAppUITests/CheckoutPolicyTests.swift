import XCTest

final class CheckoutPolicyTests: XCTestCase {
    private let app = XCUIApplication()

    private func capture(_ name: String) {
        let frame = XCTAttachment(data: app.screenshot().pngRepresentation, uniformTypeIdentifier: "public.png")
        frame.name = name
        frame.lifetime = .keepAlways
        add(frame)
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

    func testOneInspectorForAllModules() {
        continueAfterFailure = false
        app.launchArguments.append("-checkoutLabUITest")
        app.launch()
        expect("Limit: 35")
        expect("Restricted preview")
        capture("Checkout lab")
        expect("Inspect feature flags").tap()
        let search = expect("Search flags")
        capture("Inspector")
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
