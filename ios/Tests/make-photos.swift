// Tạo ảnh thử cho máy ảo: phong cảnh có hạt, bọc khung kiểu máy ảnh, đủ loại tệp và hướng xoay. Không dùng ảnh thật vì kho này công khai.
import CoreGraphics
import CoreText
import Foundation
import ImageIO

let out = URL(fileURLWithPath: CommandLine.arguments[1])
let sRGB = CGColorSpace(name: CGColorSpace.sRGB)!
let p3 = CGColorSpace(name: CGColorSpace.displayP3)!

func color(_ h: UInt32) -> CGColor { CGColor(colorSpace: sRGB, components: [CGFloat(h >> 16 & 255) / 255, CGFloat(h >> 8 & 255) / 255, CGFloat(h & 255) / 255, 1])! }

func picture(_ w: Int, _ h: Int, sides: Int, bar: Int, paper: UInt32, seed: Int, space: CGColorSpace) -> CGImage {
    let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    let photo = CGRect(x: sides, y: bar, width: w - sides * 2, height: h - bar - sides)
    let skies: [(UInt32, UInt32, UInt32)] = [(0x3F6E9A, 0xE8C9A0, 0x24402F), (0xA04A38, 0xF2C27A, 0x33241F), (0x4C8C8A, 0xDCE8D0, 0x1F4A3A), (0x2A3358, 0x8C6F96, 0x161B30)]
    let sky = skies[seed % skies.count]
    c.saveGState(); c.clip(to: photo)
    c.drawLinearGradient(CGGradient(colorsSpace: sRGB, colors: [color(sky.0), color(sky.1)] as CFArray, locations: nil)!, start: CGPoint(x: 0, y: photo.maxY), end: CGPoint(x: 0, y: photo.midY * 0.7), options: [.drawsAfterEndLocation])
    c.setFillColor(color(0xF6E3B8)); c.fillEllipse(in: CGRect(x: photo.minX + photo.width * 0.62, y: photo.minY + photo.height * 0.6, width: photo.height * 0.14, height: photo.height * 0.14))
    var rnd = UInt64(seed + 1) &* 0x9E3779B97F4A7C15
    func random() -> CGFloat { rnd ^= rnd << 13; rnd ^= rnd >> 7; rnd ^= rnd << 17; return CGFloat(rnd % 10000) / 10000 }
    for layer in 0..<3 {
        c.setFillColor(color(sky.2).copy(alpha: 0.35 + CGFloat(layer) * 0.32)!)
        c.move(to: CGPoint(x: photo.minX, y: photo.minY))
        for i in 0...24 { c.addLine(to: CGPoint(x: photo.minX + photo.width * CGFloat(i) / 24, y: photo.minY + photo.height * (0.42 - CGFloat(layer) * 0.11 + (random() - 0.5) * 0.1))) }
        c.addLine(to: CGPoint(x: photo.maxX, y: photo.minY)); c.fillPath()
    }
    for _ in 0..<(w * h / 260) { // hạt, để ảnh không phẳng như hình vẽ
        c.setFillColor(CGColor(gray: random() > 0.5 ? 1 : 0, alpha: 0.10))
        c.fill(CGRect(x: photo.minX + (photo.width * random()).rounded(), y: photo.minY + (photo.height * random()).rounded(), width: 3, height: 3))
    }
    c.restoreGState()
    if sides + bar > 0 {
        c.setFillColor(color(paper))
        c.fill(CGRect(x: 0, y: 0, width: w, height: bar)); c.fill(CGRect(x: 0, y: h - sides, width: w, height: sides))
        c.fill(CGRect(x: 0, y: 0, width: sides, height: h)); c.fill(CGRect(x: w - sides, y: 0, width: sides, height: h))
        func text(_ s: String, _ size: CGFloat, _ x: CGFloat, _ y: CGFloat, _ g: CGFloat) {
            let line = CTLineCreateWithAttributedString(NSAttributedString(string: s, attributes: [.init(kCTFontAttributeName as String): CTFontCreateWithName("Helvetica-Bold" as CFString, size, nil), .init(kCTForegroundColorAttributeName as String): CGColor(gray: paper > 0x800000 ? g : 1 - g, alpha: 1)]))
            c.textPosition = CGPoint(x: x, y: y); CTLineDraw(line, c)
        }
        let b = CGFloat(bar), m = CGFloat(max(sides, w / 24))
        text("CAMERA 14", b * 0.2, m, b * 0.52, 0.1); text("23mm f/1.6 1/250s ISO100", b * 0.13, m, b * 0.26, 0.5)
        for (i, dot) in [0xE9B99F, 0xC6613F, 0x8C9A84, 0x3D4F45].enumerated() { c.setFillColor(color(UInt32(dot))); c.fillEllipse(in: CGRect(x: CGFloat(w) - m - b * 0.2 * CGFloat(i + 1), y: b * 0.42, width: b * 0.15, height: b * 0.15)) }
    }
    return c.makeImage()!
}

/// Xoay điểm ảnh ngược lại để khi máy đọc thẻ hướng thì ảnh hiện đúng chiều.
func stored(_ image: CGImage, _ orientation: Int) -> CGImage {
    if orientation == 1 { return image }
    let side = orientation >= 5, w = side ? image.height : image.width, h = side ? image.width : image.height
    let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: image.colorSpace!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    let (W, H) = (CGFloat(w), CGFloat(h))
    switch orientation {
    case 3: c.concatenate(.init(-1, 0, 0, -1, W, H))
    case 6: c.concatenate(.init(0, 1, -1, 0, W, 0))
    case 8: c.concatenate(.init(0, -1, 1, 0, 0, H))
    default: fatalError()
    }
    c.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
    return c.makeImage()!
}

struct Kind { let name: String, w: Int, h: Int, sides: Int, bar: Int, paper: UInt32; var type = "public.jpeg"; var turn = 1; var p3 = false }
var all = [
    Kind(name: "trang", w: 3000, h: 2512, sides: 0, bar: 256, paper: 0xFFFFFF),
    Kind(name: "den", w: 2400, h: 3456, sides: 0, bar: 248, paper: 0x101010),
    Kind(name: "bonphia", w: 3120, h: 2656, sides: 64, bar: 320, paper: 0xFFFFFF),
    Kind(name: "xoay6", w: 2256, h: 3264, sides: 0, bar: 256, paper: 0xFFFFFF, turn: 6),
    Kind(name: "xoay8", w: 3008, h: 2512, sides: 0, bar: 256, paper: 0xFFFFFF, turn: 8),
    Kind(name: "xoay3", w: 3008, h: 2512, sides: 0, bar: 256, paper: 0x101010, turn: 3),
    Kind(name: "heic", w: 3000, h: 2470, sides: 0, bar: 220, paper: 0xFFFFFF, type: "public.heic", p3: true),
    Kind(name: "png", w: 1500, h: 1235, sides: 0, bar: 110, paper: 0xFFFFFF, type: "public.png"),
    Kind(name: "sach", w: 2400, h: 1800, sides: 0, bar: 0, paper: 0),
    Kind(name: "sach2", w: 1800, h: 2400, sides: 0, bar: 0, paper: 0, type: "public.heic"),
]
for i in 0..<14 { let tall = i % 3 == 0; all.append(Kind(name: "loat\(i)", w: tall ? 1536 : 2048, h: tall ? 2224 : 1712, sides: 0, bar: 176, paper: i % 4 == 1 ? 0x101010 : 0xFFFFFF)) }

try! FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
for (i, k) in all.enumerated() {
    let image = stored(picture(k.w, k.h, sides: k.sides, bar: k.bar, paper: k.paper, seed: i, space: k.p3 ? p3 : sRGB), k.turn)
    let ext = ["public.jpeg": "jpg", "public.heic": "heic", "public.png": "png"][k.type]!
    let to = CGImageDestinationCreateWithURL(out.appendingPathComponent("\(k.name).\(ext)") as CFURL, k.type as CFString, 1, nil)!
    CGImageDestinationAddImage(to, image, [
        kCGImagePropertyOrientation: k.turn, kCGImageDestinationLossyCompressionQuality: 0.93,
        kCGImagePropertyExifDictionary: [kCGImagePropertyExifDateTimeOriginal: "2026:0\(1 + i % 9):15 1\(i % 10):30:00", kCGImagePropertyExifISOSpeedRatings: [100]],
        kCGImagePropertyTIFFDictionary: [kCGImagePropertyTIFFMake: "Thu", kCGImagePropertyTIFFModel: "Camera 14"],
        kCGImagePropertyGPSDictionary: [kCGImagePropertyGPSLatitude: 21.0, kCGImagePropertyGPSLatitudeRef: "N", kCGImagePropertyGPSLongitude: 105.8, kCGImagePropertyGPSLongitudeRef: "E"],
    ] as CFDictionary)
    precondition(CGImageDestinationFinalize(to))
}
print("Đã tạo \(all.count) ảnh")
