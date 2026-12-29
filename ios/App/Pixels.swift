import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers
import XoaKhungCore

enum Side: Int, CaseIterable, Codable {
    case left, top, right, bottom

    var vertical: Bool { self == .left || self == .right }
    var label: String { ["Trái", "Trên", "Phải", "Dưới"][rawValue] }
    var core: XoaKhungCore.Side { [XoaKhungCore.Side.left, .top, .right, .bottom][rawValue] }
}

/// Số pixel cần cắt ở mỗi cạnh.
struct Insets: Hashable, Codable {
    var left = 0, top = 0, right = 0, bottom = 0

    var isEmpty: Bool { left == 0 && top == 0 && right == 0 && bottom == 0 }
    var core: XoaKhungCore.Insets { .init(left: Int32(left), top: Int32(top), right: Int32(right), bottom: Int32(bottom)) }

    init(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
        (self.left, self.top, self.right, self.bottom) = (left, top, right, bottom)
    }
    init(_ core: XoaKhungCore.Insets, deeper: Int = 0) {
        self.init(left: Int(core.left) + deeper, top: Int(core.top) + deeper, right: Int(core.right) + deeper, bottom: Int(core.bottom) + deeper)
    }

    subscript(side: Side) -> Int {
        get { [left, top, right, bottom][side.rawValue] }
        set {
            switch side { case .left: left = newValue; case .top: top = newValue; case .right: right = newValue; case .bottom: bottom = newValue }
        }
    }
    func with(_ side: Side, _ value: Int) -> Insets { var copy = self; copy[side] = value; return copy }
    func scaled(_ k: Double) -> Insets { .init(left: Int(Double(left) * k), top: Int(Double(top) * k), right: Int(Double(right) * k), bottom: Int(Double(bottom) * k)) }
}

private let sRGB = CGColorSpace(name: CGColorSpace.sRGB)!

/// Một tệp ảnh đang mở. `width` x `height` là kích thước khi hiển thị đúng chiều.
final class ImageFile {
    let data: Data
    let type: UTType
    let orientation: Int
    let width: Int
    let height: Int
    private let source: CGImageSource
    private let index: Int
    private let stored: (width: Int, height: Int)

    init?(_ data: Data) {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary),
              let id = CGImageSourceGetType(source), let type = UTType(id as String) else { return nil }
        let index = CGImageSourceGetPrimaryImageIndex(source)
        guard let info = CGImageSourceCopyPropertiesAtIndex(source, index, nil) as? [CFString: Any],
              let w = info[kCGImagePropertyPixelWidth] as? Int, let h = info[kCGImagePropertyPixelHeight] as? Int, w > 0, h > 0 else { return nil }
        let turn = info[kCGImagePropertyOrientation] as? Int ?? 1
        self.data = data; self.type = type; self.source = source; self.index = index
        orientation = (1...8).contains(turn) ? turn : 1
        stored = (w, h)
        (width, height) = orientation >= 5 ? (h, w) : (w, h)
    }

    var properties: [CFString: Any] { CGImageSourceCopyPropertiesAtIndex(source, index, nil) as? [CFString: Any] ?? [:] }

    var hasGainMap: Bool {
        [kCGImageAuxiliaryDataTypeHDRGainMap, kCGImageAuxiliaryDataTypeISOGainMap].contains { CGImageSourceCopyAuxiliaryDataInfoAtIndex(source, index, $0) != nil }
    }

    /// Bản thu nhỏ theo bội của 2 như bản Android, đã xoay đúng chiều. Thu theo tỉ lệ lẻ sẽ làm nhòe ranh giới khung.
    func small(_ target: Int) -> CGImage? {
        var factor = 1
        while max(width, height) / factor > target, factor < 8 { factor *= 2 }
        let options = [kCGImageSourceSubsampleFactor: factor, kCGImageSourceShouldCacheImmediately: true] as CFDictionary
        if let image = CGImageSourceCreateImageAtIndex(source, index, options), factor == 1 || image.width < stored.width { return image.upright(orientation) }
        // Định dạng không thu nhỏ theo bội được.
        return CGImageSourceCreateThumbnailAtIndex(source, index, [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true, kCGImageSourceThumbnailMaxPixelSize: max(width, height) / factor,
        ] as CFDictionary)
    }

    private var full: CGImage?
    private let lock = NSLock()

    private func original() -> CGImage? {
        lock.withLock {
            if full == nil { full = CGImageSourceCreateImageAtIndex(source, index, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary) }
            return full
        }
    }

    /// Một vùng của ảnh gốc, tọa độ tính trên ảnh đã xoay đúng chiều.
    func region(_ display: CGRect) -> CGImage? { original()?.cropping(to: toStored(display, orientation, width, height))?.upright(orientation) }

    /// Cho lõi đọc từng vùng. Ảnh gốc chỉ được giải nén khi lõi cần tới.
    var reader: (KotlinInt, KotlinInt, KotlinInt, KotlinInt) -> Raster {
        { l, t, r, b in
            let rect = CGRect(x: l.intValue, y: t.intValue, width: r.intValue - l.intValue, height: b.intValue - t.intValue)
            return self.region(rect)?.raster() ?? blank(Int(rect.width), Int(rect.height))
        }
    }

    /// Bỏ bản giải nén để trả bộ nhớ.
    func rest() { lock.withLock { full = nil } }
}

private func blank(_ w: Int, _ h: Int) -> Raster { Engine.shared.raster(width: Int32(w), height: Int32(h), bgra: Data(count: w * h * 4)) }

/// Đổi một vùng trên ảnh hiển thị (w x h) về tọa độ trong tệp.
func toStored(_ r: CGRect, _ orientation: Int, _ w: Int, _ h: Int) -> CGRect {
    let (w, h) = (CGFloat(w), CGFloat(h))
    return switch orientation {
    case 2: CGRect(x: w - r.maxX, y: r.minY, width: r.width, height: r.height)
    case 3: CGRect(x: w - r.maxX, y: h - r.maxY, width: r.width, height: r.height)
    case 4: CGRect(x: r.minX, y: h - r.maxY, width: r.width, height: r.height)
    case 5: CGRect(x: r.minY, y: r.minX, width: r.height, height: r.width)
    case 6: CGRect(x: r.minY, y: w - r.maxX, width: r.height, height: r.width)
    case 7: CGRect(x: h - r.maxY, y: w - r.maxX, width: r.height, height: r.width)
    case 8: CGRect(x: h - r.maxY, y: r.minX, width: r.height, height: r.width)
    default: r
    }
}

extension CGImage {
    /// Xoay theo thẻ EXIF. Chỉ đổi chỗ các điểm ảnh, giữ nguyên hệ màu và độ sâu màu.
    func upright(_ orientation: Int) -> CGImage {
        if orientation == 1 { return self }
        let (w, h) = orientation >= 5 ? (height, width) : (width, height)
        let (W, H) = (CGFloat(w), CGFloat(h))
        let turn: CGAffineTransform = switch orientation {
        case 2: .init(-1, 0, 0, 1, W, 0)
        case 3: .init(-1, 0, 0, -1, W, H)
        case 4: .init(1, 0, 0, -1, 0, H)
        case 5: .init(0, -1, -1, 0, W, H)
        case 6: .init(0, -1, 1, 0, 0, H)
        case 7: .init(0, 1, 1, 0, 0, 0)
        default: .init(0, 1, -1, 0, W, 0)
        }
        let deep = bitsPerComponent > 8
        let own = colorSpace.flatMap { $0.model == .rgb && $0.supportsOutput ? $0 : nil }
        let solid = [.none, .noneSkipFirst, .noneSkipLast].contains(alphaInfo)
        let info = (solid ? CGImageAlphaInfo.noneSkipLast : .premultipliedLast).rawValue | (deep ? CGBitmapInfo.byteOrder16Little.rawValue : 0)
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: deep ? 16 : 8, bytesPerRow: 0, space: own ?? sRGB, bitmapInfo: info) else { return self }
        ctx.interpolationQuality = .none
        ctx.concatenate(turn)
        ctx.draw(self, in: CGRect(x: 0, y: 0, width: width, height: height))
        return ctx.makeImage() ?? self
    }

    func raster() -> Raster {
        let bytes = NSMutableData(length: width * height * 4)!
        if let ctx = CGContext(
            data: bytes.mutableBytes, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: sRGB,
            bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) {
            ctx.interpolationQuality = .none
            ctx.draw(self, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        return Engine.shared.raster(width: Int32(width), height: Int32(height), bgra: bytes as Data)
    }

    func fitting(_ side: CGFloat) -> CGImage {
        let k = side / CGFloat(max(width, height))
        if k >= 1 { return self }
        let (w, h) = (max(1, Int(CGFloat(width) * k)), max(1, Int(CGFloat(height) * k)))
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: sRGB, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return self }
        ctx.interpolationQuality = .high
        ctx.draw(self, in: CGRect(x: 0, y: 0, width: w, height: h))
        return ctx.makeImage() ?? self
    }
}
