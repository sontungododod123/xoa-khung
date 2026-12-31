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

    /// Kéo từ chỗ này sang chỗ kia, tính theo phần của màn hình.
    private func drag(_ from: (CGFloat, CGFloat), _ to: (CGFloat, CGFloat)) {
        app.coordinate(withNormalizedOffset: CGVector(dx: from.0, dy: from.1)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: to.0, dy: to.1)), withVelocity: 500, thenHoldForDuration: 0.1)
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

        // Vuốt ngang bỏ chọn cả dải, vuốt lại thì chọn lại; vuốt dọc vẫn là cuộn.
        let all = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Xóa khung' AND label ENDSWITH 'ảnh'")).firstMatch, full = all.label
        drag((0.2, 0.24), (0.85, 0.26)); sleep(1); shot("vuot-bo-chon")
        XCTAssertNotEqual(all.label, full, "vuốt ngang phải bỏ chọn ảnh")
        drag((0.2, 0.24), (0.85, 0.26)); sleep(1)
        XCTAssertEqual(all.label, full, "vuốt lại phải chọn lại đủ")
        drag((0.5, 0.7), (0.5, 0.4)); sleep(1); shot("cuon-luoi")
        XCTAssertEqual(all.label, full, "cuộn dọc không được đổi lựa chọn")
        drag((0.5, 0.4), (0.5, 0.75)); sleep(2)
        let tile = app.buttons.matching(identifier: "Ảnh có khung").element(boundBy: 3), wide = tile.frame.width
        tile.pinch(withScale: 1.8, velocity: 2); sleep(1); shot("luoi-to")
        let big = tile.frame.width
        XCTAssertGreaterThan(big, wide * 1.2, "xòe hai ngón thì ảnh phải to ra")
        tile.pinch(withScale: 0.5, velocity: -2); sleep(1); shot("luoi-nho")
        XCTAssertLessThan(tile.frame.width, big * 0.8, "chụm hai ngón thì ảnh phải nhỏ lại")
        XCTAssertEqual(all.label, full, "chụm hai ngón không được đổi lựa chọn")
        app.buttons["Ảnh có khung"].firstMatch.press(forDuration: 1); sleep(1); shot("nhan-giu-xem-truoc")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.85)).tap(); sleep(1)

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
        tap("Hoàn tác"); sleep(1)
        XCTAssertEqual(summary.label, before, "hoàn tác phải về đúng vết cắt trước khi kéo")
        tap("Làm lại"); sleep(1)
        XCTAssertNotEqual(summary.label, before)
        app.images["Ảnh gốc còn khung"].firstMatch.pinch(withScale: 2.5, velocity: 3); sleep(1); shot("chinh-tay-phong-to")
        tap("Hủy"); sleep(1); shot("huy-chinh-tay")
        app.images["Ảnh sau khi xóa khung"].firstMatch.swipeDown(); sleep(2); shot("vuot-xuong-dong")
        XCTAssert(app.navigationBars["Ảnh có khung"].exists, "vuốt ảnh xuống phải quay về lưới")
        app.buttons["Xem và chỉnh ảnh này"].firstMatch.tap(); sleep(3)
        app.images["Ảnh sau khi xóa khung"].firstMatch.doubleTap(); sleep(1); shot("phong-to")
        app.images["Ảnh sau khi xóa khung"].firstMatch.doubleTap(); sleep(1)
        tap("Lưu ảnh"); sleep(1)
        XCTAssert(app.staticTexts["Đã lưu 1 ảnh"].waitForExistence(timeout: 30)); sleep(1); shot("da-luu-1"); sleep(2)
        drag((0.5, 0.75), (0.5, 0.97)); sleep(2); shot("ve-luoi")
        XCTAssertFalse(app.staticTexts["Đã lưu 1 ảnh"].exists, "kéo bảng kết quả xuống phải đóng nó")

        XCTAssert(all.waitForExistence(timeout: 10)); all.tap()
        sleep(1); shot("dang-luu")
        drag((0.5, 0.6), (0.5, 0.95)); sleep(1); shot("thu-nho")
        let progress = app.buttons["Xem tiến độ"].firstMatch
        if progress.exists { progress.tap() } else { // máy nhanh quá, đã xong trong lúc thu nhỏ
            app.navigationBars.buttons.firstMatch.tap(); sleep(2)
            app.buttons.containing(NSPredicate(format: "label CONTAINS 'Đã xóa khung'")).firstMatch.tap()
        }
        XCTAssert(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Đã lưu'")).firstMatch.waitForExistence(timeout: 120)); sleep(2); shot("da-luu-het")
        tap("Xong"); sleep(2); shot("het-anh-khung")
        if !app.buttons["Cài đặt"].exists { app.navigationBars.buttons.firstMatch.tap() }
        sleep(3); shot("trang-chu-sau-luu")
        tap("Mở ảnh đã lưu"); sleep(3); shot("xem-anh-da-luu")
        app.swipeLeft(); sleep(2); shot("xem-anh-ke-tiep")
    }

    func test3CaiDatVaNenToi() {
        launch(["-welcomed", "YES", "-theme", "2"])
        sleep(4); shot("toi-trang-chu")
        tap("Cài đặt"); sleep(1); shot("toi-cai-dat")
        app.swipeUp(); sleep(1); shot("toi-cai-dat-duoi")
        app.buttons.containing(NSPredicate(format: "label CONTAINS 'Thao tác vuốt chạm'")).firstMatch.tap(); sleep(1); shot("thao-tac-vuot-cham")
        app.navigationBars.buttons.firstMatch.tap(); sleep(1)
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
        tap("Bỏ ảnh này khỏi danh sách"); sleep(1); shot("bo-anh")
        XCTAssert(app.navigationBars["Xóa khung"].exists)
        tap("Hoàn tác")
        XCTAssert(app.navigationBars["Ảnh 2 trên 2"].waitForExistence(timeout: 5), "hoàn tác phải đưa ảnh về chỗ cũ")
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
