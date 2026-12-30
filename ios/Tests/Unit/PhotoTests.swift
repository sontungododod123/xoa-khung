import CoreImage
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

    /// Tệp JPEG trừ phần thông tin ở đầu: iOS luôn thêm vài mục EXIF mặc định khi lưu vào thư viện.
    private func picture(_ jpeg: Data) -> Data {
        var i = 2
        while jpeg[i + 1] == 0xE0 || jpeg[i + 1] == 0xE1 { i += 2 + (Int(jpeg[i + 2]) << 8 | Int(jpeg[i + 3])) }
        return jpeg.subdata(in: i..<jpeg.count)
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
        XCTAssertEqual(picture(try XCTUnwrap(data)), picture(try photo.encode(photo.detected, .auto, keepMetadata: true).data), "app Ảnh phải giữ nguyên từng byte")
        XCTAssertEqual(PhotoLibrary.recent().first, saved.id)
    }

    /// Lớp HDR nằm ở cuối tệp: iOS viết lại phần thông tin rồi thì vẫn phải tìm ra nó.
    func testLuuGiuHDR() async throws {
        try XCTSkipUnless(PhotoLibrary.canRead, "máy ảo chưa cấp quyền ảnh")
        let base = try XCTUnwrap(CIImage(contentsOf: file("trang"))), space = CGColorSpace(name: CGColorSpace.displayP3)!
        let bright = base.applyingFilter("CIExposureAdjust", parameters: [kCIInputEVKey: 1.5])
        let url = FileManager.default.temporaryDirectory.appending(path: "hdr.jpg")
        try XCTUnwrap(CIContext().jpegRepresentation(of: base, colorSpace: space, options: [.hdrImage: bright])).write(to: url)
        let photo = try await Photo.open(.file(url))
        XCTAssert(photo.hasHDR, "ảnh mẫu phải có HDR")
        let saved = try await PhotoLibrary.save(photo, photo.detected, .auto, keepMetadata: true)
        XCTAssertEqual([saved.hdr, saved.lossy], [true, false])
        let data = await PhotoLibrary.data(of: try XCTUnwrap(PhotoLibrary.asset(saved.id)), network: false)
        XCTAssertEqual(ImageFile(try XCTUnwrap(data))?.hasGainMap, true, "iOS phải thấy lớp HDR trong ảnh đã lưu")
    }

    /// Cài qua Sideloadly thì mã app khác với mã ghi trong BGTaskScheduler: phải báo không được chứ không làm sập app.
    func testNgoaiLeKhongLamSapApp() {
        XCTAssertNotNil(XKGuard { NSException(name: .genericException, reason: "thử").raise() })
        XCTAssertNil(XKGuard {})
    }
}
