import ImageIO
import Photos
import XCTest
@testable import XoaKhung

/// Đường đi của một tấm ảnh trên iPhone: đọc, xoay, tìm khung, cắt, ghi lại. Lõi dò khung và cắt JPEG đã có bài thử riêng ở Core.
final class PhotoTests: XCTestCase {
    /// Thư mục ảnh do build.sh tạo; máy ảo đọc được ổ đĩa của máy Mac.
    private let folder = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../out/photos").standardizedFileURL
    private func file(_ name: String) throws -> URL { try XCTUnwrap(FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).first { $0.deletingPathExtension().lastPathComponent == name }, name) }
    private func open(_ name: String) async throws -> Photo { try await Photo.open(.file(file(name))) }

    private func pixels(_ image: CGImage) -> [UInt8] {
        var bytes = [UInt8](repeating: 0, count: image.width * image.height * 4)
        let c = CGContext(data: &bytes, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        c.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        return bytes
    }
    private func farthest(_ a: CGImage, _ b: CGImage, _ name: String) -> Int {
        XCTAssertEqual([a.width, a.height], [b.width, b.height], name)
        return zip(pixels(a), pixels(b)).reduce(0) { max($0, abs(Int($1.0) - Int($1.1))) }
    }

    func testVungCatDungChoOMoiHuong() throws {
        // Ảnh nhỏ mỗi điểm một màu: sai một phép xoay là lệch ngay.
        let w = 12, h = 8
        var bytes = [UInt8](repeating: 255, count: w * h * 4)
        for i in 0..<(w * h) { bytes[i * 4] = UInt8(i % w * 20); bytes[i * 4 + 1] = UInt8(i / w * 30); bytes[i * 4 + 2] = 90 }
        let c = CGContext(data: &bytes, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        let image = c.makeImage()!
        for turn in 1...8 {
            let data = NSMutableData()
            let to = CGImageDestinationCreateWithData(data, "public.png" as CFString, 1, nil)!
            CGImageDestinationAddImage(to, image, [kCGImagePropertyOrientation: turn] as CFDictionary)
            XCTAssert(CGImageDestinationFinalize(to))
            let file = try XCTUnwrap(ImageFile(data as Data))
            XCTAssertEqual(file.orientation, turn)
            // Chuẩn để so: cách hệ thống tự xoay ảnh.
            let source = CGImageSourceCreateWithData(data, nil)!
            let system = try XCTUnwrap(CGImageSourceCreateThumbnailAtIndex(source, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 12] as CFDictionary))
            XCTAssertEqual([file.width, file.height], [system.width, system.height])
            XCTAssertLessThanOrEqual(farthest(try XCTUnwrap(file.small(100)), system, "hướng \(turn)"), 2)
            let part = CGRect(x: 2, y: 1, width: 4, height: 5)
            XCTAssertLessThanOrEqual(farthest(try XCTUnwrap(file.region(part)), try XCTUnwrap(system.cropping(to: part)), "vùng, hướng \(turn)"), 2)
        }
    }

    func testTimDungKhung() async throws {
        for (name, want) in [("trang", Insets(bottom: 256)), ("den", Insets(bottom: 248)), ("bonphia", Insets(left: 64, top: 64, right: 64, bottom: 320)), ("xoay6", Insets(bottom: 256)), ("xoay8", Insets(bottom: 256)), ("xoay3", Insets(bottom: 256)), ("heic", Insets(bottom: 220)), ("png", Insets(bottom: 110)), ("sach", Insets()), ("sach2", Insets())] {
            let photo = try await open(name)
            XCTAssertEqual(photo.detected, want, name)
        }
    }

    func testCatJpegKhongNenLai() async throws {
        for name in ["trang", "den", "bonphia", "xoay6", "xoay8", "xoay3"] {
            let photo = try await open(name)
            let made = try photo.encode(photo.detected, .auto, keepMetadata: true)
            XCTAssertEqual(made.method, .untouched, name)
            let out = try XCTUnwrap(ImageFile(made.data))
            let plan = photo.plan(photo.detected, .auto)
            XCTAssertEqual([out.width, out.height], [photo.size(of: plan).0, photo.size(of: plan).1], name)
            // Từng điểm ảnh phải y như ảnh gốc, trừ sai số làm tròn khi giải nén ở mép khối màu.
            let at = CGRect(x: 0, y: 0, width: out.width, height: out.height)
            let shift = photo.detected
            let same = try XCTUnwrap(photo.file.region(at.offsetBy(dx: CGFloat(shift.left + (photo.file.orientation == 1 ? plan.trimmed : 0)), dy: CGFloat(shift.top))))
            if plan.trimmed == 0 { XCTAssertLessThanOrEqual(farthest(try XCTUnwrap(out.region(at)).cropping(to: at.insetBy(dx: 16, dy: 16))!, same.cropping(to: at.insetBy(dx: 16, dy: 16))!, name), 3, name) }
            XCTAssertNotNil(out.properties[kCGImagePropertyGPSDictionary], name)
            let clean = try photo.encode(photo.detected, .auto, keepMetadata: false)
            XCTAssertNil(ImageFile(clean.data)?.properties[kCGImagePropertyGPSDictionary], name)
        }
    }

    func testHeicRaPngGiuHeMau() async throws {
        let photo = try await open("heic")
        let made = try photo.encode(photo.detected, .auto, keepMetadata: true)
        XCTAssertEqual(made.method, .png)
        let source = CGImageSourceCreateWithData(made.data as CFData, nil)!, image = CGImageSourceCreateImageAtIndex(source, 0, nil)!
        XCTAssertEqual([image.width, image.height], [3000, 2250])
        XCTAssertEqual(image.colorSpace?.name, CGColorSpace.displayP3)
        XCTAssertEqual(farthest(image, try XCTUnwrap(photo.file.region(CGRect(x: 0, y: 0, width: 3000, height: 2250))), "png"), 0)
        XCTAssertEqual(try photo.encode(photo.detected, .jpeg, keepMetadata: true).method, .jpeg)
    }

    func testLuuVaoThuVien() async throws {
        try XCTSkipUnless(PhotoLibrary.canRead, "máy ảo chưa cấp quyền ảnh")
        let photo = try await open("trang")
        let saved = try await PhotoLibrary.save(photo, photo.detected, .auto, keepMetadata: true)
        let asset = try XCTUnwrap(PhotoLibrary.asset(saved.id))
        XCTAssertEqual([asset.pixelWidth, asset.pixelHeight], [3000, 2256])
        XCTAssertEqual(asset.creationDate, photo.date)
        let data = await PhotoLibrary.data(of: asset, network: false)
        XCTAssertEqual(data, try photo.encode(photo.detected, .auto, keepMetadata: true).data, "app Ảnh phải giữ nguyên từng byte")
        XCTAssertEqual(PhotoLibrary.recent().first, saved.id)
    }

    func testThuGhi() async throws { // TẠM
        func parts(_ d: Data) -> [(Int, Int, Int)] {
            let b = [UInt8](d); var i = 2, all: [(Int, Int, Int)] = []
            while i + 4 < b.count, b[i] == 0xFF { let n = Int(b[i + 2]) << 8 | Int(b[i + 3]); all.append((Int(b[i + 1]), i, n)); if b[i + 1] == 0xDA { break }; i += 2 + n }
            return all
        }
        func show(_ d: Data) -> String { parts(d).map { String(format: "%02X@%d+%d", $0.0, $0.1, $0.2) }.joined(separator: " ") }
        let photo = try await open("trang"), made = try photo.encode(photo.detected, .auto, keepMetadata: true).data
        print("XK| goc \(made.count) ngay \(String(describing: photo.date)) | \(show(made))")
        for (name, date) in [("khong ngay", nil), ("dung ngay", photo.date), ("lech 1 gio", photo.date?.addingTimeInterval(3600))] as [(String, Date?)] {
            final class Box { var id = "" }; let box = Box()
            try await PHPhotoLibrary.shared().performChanges {
                let r = PHAssetCreationRequest.forAsset(), o = PHAssetResourceCreationOptions()
                o.uniformTypeIdentifier = "public.jpeg"
                r.addResource(with: .photo, data: made, options: o)
                if let date { r.creationDate = date }
                box.id = r.placeholderForCreatedAsset!.localIdentifier
            }
            let asset = PhotoLibrary.asset(box.id)!, got = await PhotoLibrary.data(of: asset, network: false)!
            let tail = zip(made.reversed(), got.reversed()).prefix { $0 == $1 }.count
            print("XK| \(name): \(got.count) ngay \(String(describing: asset.creationDate)) cuoi giong \(tail) | \(show(got))")
            if got != made { print("XK| \(name) dau: " + String(decoding: got.prefix(2600).map { $0 >= 32 && $0 < 127 ? $0 : 46 }, as: UTF8.self)); print("XK| goc dau: " + String(decoding: made.prefix(2600).map { $0 >= 32 && $0 < 127 ? $0 : 46 }, as: UTF8.self)) }
            print("XK| tep: " + PHAssetResource.assetResources(for: asset).map { "\($0.type.rawValue) \($0.originalFilename)" }.joined(separator: ", "))
        }
    }

    /// Cài qua Sideloadly thì mã app khác với mã ghi trong BGTaskScheduler: phải báo không được chứ không làm sập app.
    func testNgoaiLeKhongLamSapApp() {
        XCTAssertNotNil(XKGuard { NSException(name: .genericException, reason: "thử").raise() })
        XCTAssertNil(XKGuard {})
    }
}
