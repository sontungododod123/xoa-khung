import XCTest

/// Đi hết app như người dùng thật và chụp từng màn hình.
final class TourTests: XCTestCase {
    private var app: XCUIApplication!
    private var shots = 0

    override func setUp() { continueAfterFailure = false }

    private func launch(_ arguments: [String] = []) {
        app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
    }
    private func shot(_ name: String) {
        shots += 1
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = String(format: "%02d-%@", shots, name)
        picture.lifetime = .keepAlways
        add(picture)
    }
    private func tap(_ label: String, wait: TimeInterval = 10) {
        let button = app.buttons[label].firstMatch
        XCTAssert(button.waitForExistence(timeout: wait), "không thấy nút \(label)")
        button.tap()
    }

    /// Chỗ đó trên màn hình còn trắng: bảng chọn ảnh của hệ thống không cho bài thử đọc nội dung nên phải nhìn màu.
    private func blank(_ x: CGFloat, _ y: CGFloat) -> Bool {
        let screen = XCUIScreen.main.screenshot().image.cgImage!
        var dot = [UInt8](repeating: 0, count: 4)
        let c = CGContext(data: &dot, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        c.draw(screen.cropping(to: CGRect(x: CGFloat(screen.width) * x, y: CGFloat(screen.height) * y, width: 1, height: 1))!, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return dot[0] > 235 && dot[1] > 235 && dot[2] > 235
    }

    func test1LanDauMoApp() {
        launch(["-welcomed", "NO"])
        sleep(4); shot("gioi-thieu-1")
        tap("Tiếp tục"); sleep(2); shot("gioi-thieu-2")
        tap("Tiếp tục"); sleep(3); shot("gioi-thieu-3")
        tap("Bắt đầu"); sleep(4); shot("trang-chu")
        XCTAssert(app.buttons["Cài đặt"].exists)
    }

    func test2QuetSuaLuu() {
        launch(["-welcomed", "YES"])
        let card = app.buttons.containing(NSPredicate(format: "label CONTAINS 'ảnh còn khung'")).firstMatch
        if !card.waitForExistence(timeout: 15) { // lần đầu: đi qua màn xin quyền như người mới cài
            app.buttons.containing(NSPredicate(format: "label CONTAINS 'Tìm ảnh có khung'")).firstMatch.tap(); sleep(2); shot("xin-quyen")
            tap("Cho phép xem ảnh")
            let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
            let allow = system.alerts.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Full Access' OR label CONTAINS[c] 'đầy đủ'")).firstMatch
            XCTAssert(allow.waitForExistence(timeout: 15)); shot("bang-xin-quyen"); allow.tap()
            sleep(1); shot("dang-quet")
            app.navigationBars.buttons.firstMatch.tap()
        }
        XCTAssert(card.waitForExistence(timeout: 60)); sleep(3); shot("trang-chu-da-quet")
        card.tap(); sleep(3); shot("luoi-anh")

        app.buttons["Xem và chỉnh ảnh này"].firstMatch.tap(); sleep(1); shot("mo-anh"); sleep(3); shot("da-cat")
        app.images["Ảnh sau khi xóa khung"].firstMatch.press(forDuration: 1.2)
        tap("Xem ảnh gốc"); sleep(1); shot("anh-goc"); tap("Xem ảnh đã xóa khung")
        tap("Chỉnh tay"); sleep(1); shot("chinh-tay")
        for _ in 0..<3 { app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Thêm 1 pixel'")).firstMatch.tap() }
        shot("chinh-them-3px")
        let stage = app.images["Ảnh gốc còn khung"].firstMatch.frame
        let origin = app.coordinate(withNormalizedOffset: .zero)
        // Tính chỗ tay nắm cạnh dưới từ số ghi trên màn hình ("Cắt 179 px phía dưới, Ảnh lưu ra 2048 × 1533"); ảnh cách mép khung vẽ 32 điểm.
        let summary = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Cắt ' AND label CONTAINS 'Ảnh lưu ra'")).firstMatch, before = summary.label
        let n = before.split { !$0.isNumber }.compactMap { Double($0) }, cut = n[0], wide = n[1], tall = n[2] + cut
        let scale = min((stage.width - 64) / wide, (stage.height - 64) / tall)
        origin.withOffset(CGVector(dx: stage.midX, dy: stage.midY + (tall / 2 - cut) * scale)).press(forDuration: 0.1, thenDragTo: origin.withOffset(CGVector(dx: stage.midX, dy: stage.midY + 40)))
        sleep(1); shot("da-keo")
        XCTAssertNotEqual(summary.label, before, "kéo cạnh phải đổi số pixel cắt")
        tap("Tự tìm lại"); sleep(1); tap("Xong"); sleep(1)
        app.images["Ảnh sau khi xóa khung"].firstMatch.doubleTap(); sleep(1); shot("phong-to")
        app.images["Ảnh sau khi xóa khung"].firstMatch.doubleTap(); sleep(1)
        tap("Lưu ảnh"); sleep(1)
        XCTAssert(app.staticTexts["Đã lưu 1 ảnh"].waitForExistence(timeout: 30)); sleep(1); shot("da-luu-1"); sleep(2)
        tap("Xong"); sleep(2); shot("ve-luoi")

        let all = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Xóa khung' AND label ENDSWITH 'ảnh'")).firstMatch
        XCTAssert(all.waitForExistence(timeout: 10)); all.tap()
        sleep(1); shot("dang-luu")
        XCTAssert(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Đã lưu'")).firstMatch.waitForExistence(timeout: 120)); sleep(2); shot("da-luu-het")
        tap("Xong"); sleep(2); shot("het-anh-khung")
        app.navigationBars.buttons.firstMatch.tap(); sleep(3); shot("trang-chu-sau-luu")
        tap("Mở ảnh đã lưu"); sleep(3); shot("xem-anh-da-luu")
    }

    func test3CaiDatVaNenToi() {
        launch(["-welcomed", "YES", "-theme", "2"])
        sleep(4); shot("toi-trang-chu")
        tap("Cài đặt"); sleep(1); shot("toi-cai-dat")
        app.swipeUp(); sleep(1); shot("toi-cai-dat-duoi")
        app.swipeDown(); sleep(1)
        app.buttons["Sáng"].firstMatch.tap(); usleep(250_000); shot("doi-sang"); sleep(1); shot("cai-dat-sang")
        app.buttons["Theo máy"].firstMatch.tap(); sleep(1)
    }

    func test4ChonAnhBangTay() {
        launch(["-welcomed", "YES"])
        sleep(3); tap("Thư viện")
        for _ in 0..<60 where blank(0.83, 0.28) { sleep(1) }
        sleep(2); shot("bang-chon-anh")
        // Bảng chọn ảnh là của hệ thống nên chạm theo vị trí: hai ảnh có khung rồi dấu tích.
        for (x, y) in [(0.83, 0.28), (0.5, 0.44), (0.904, 0.165)] { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)).tap(); sleep(1) }
        XCTAssert(app.navigationBars["Ảnh 1 trên 2"].waitForExistence(timeout: 20)); sleep(4); shot("hai-anh")
        app.images["Ảnh sau khi xóa khung"].firstMatch.swipeLeft()
        XCTAssert(app.navigationBars["Ảnh 2 trên 2"].waitForExistence(timeout: 5)); sleep(3); shot("lat-anh")
    }

    func test5ChuToVaNgang() {
        launch(["-welcomed", "YES", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        sleep(4); shot("chu-to")
        app.terminate()
        XCUIDevice.shared.orientation = .landscapeLeft
        launch(["-welcomed", "YES"]); sleep(4); shot("ngang")
        XCUIDevice.shared.orientation = .portrait
    }
}
