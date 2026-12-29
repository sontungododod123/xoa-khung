import CoreMotion
import SwiftUI

/// Buổi trong ngày: lời chào và màu của phong cảnh minh họa đi theo nhau.
enum Daytime: Int, CaseIterable {
    case morning, noon, afternoon, night

    static var now: Daytime {
        switch Calendar.current.component(.hour, from: .now) { case 4...10: .morning; case 11...13: .noon; case 14...17: .afternoon; default: .night }
    }
    var greeting: String { ["Chào buổi sáng", "Chào buổi trưa", "Chào buổi chiều", "Chào buổi tối"][rawValue] }
    /// Trời trên, trời dưới, mặt trời, đồi xa, đồi giữa, đồi gần.
    var colors: [Color] { Self.palettes[rawValue] }
    private static let palettes: [[Color]] = [
        [0xEBC4A6, 0xF6E3CF, 0xD9734E, 0xB9BFA6, 0x7F907A, 0x3D4F45],
        [0xA5C6CC, 0xE9EDDD, 0xF0B95A, 0xABC09B, 0x6E8F72, 0x345443],
        [0xDE8E68, 0xF7D6AB, 0xC74A2B, 0xC7A488, 0x8B735E, 0x483E37],
        [0x1E2540, 0x655F82, 0xF4E8CB, 0x59627E, 0x39435F, 0x1D2437],
    ].map { $0.map { Color($0) } }
}

private let stars: [CGPoint] = [(0.10, 0.14), (0.22, 0.30), (0.34, 0.10), (0.46, 0.24), (0.55, 0.08), (0.50, 0.40), (0.84, 0.12), (0.91, 0.30), (0.16, 0.44)].map { CGPoint(x: $0.0, y: $0.1) }

extension GraphicsContext {
    /// `rise`: 0 mặt trời còn dưới chân đồi, 1 đã lên hết. `tilt`: máy nghiêng, lớp gần trôi nhiều hơn lớp xa.
    func landscape(_ r: CGRect, _ time: Daytime, rise: CGFloat = 1, tilt: CGPoint = .zero) {
        let (x, y, w, h) = (r.minX, r.minY, r.width, r.height)
        let c = time.colors
        fill(Path(r), with: .linearGradient(Gradient(colors: [c[0], c[1]]), startPoint: CGPoint(x: x, y: y), endPoint: CGPoint(x: x, y: y + h * 0.75)))
        if time == .night {
            for (i, s) in stars.enumerated() {
                circle(CGPoint(x: x + w * s.x - tilt.x * w * 0.01, y: y + h * s.y), h * (0.006 + CGFloat(i % 3) * 0.002), c[2].opacity((0.35 + Double(i % 3) * 0.2) * min(1, max(0, rise))))
            }
        }
        let orb = CGPoint(x: x + w * (0.70 - tilt.x * 0.03), y: y + h * (mix(0.86, 0.36, rise) + tilt.y * 0.03))
        fill(Path(ellipseIn: CGRect(x: orb.x - h * 0.3, y: orb.y - h * 0.3, width: h * 0.6, height: h * 0.6)),
             with: .radialGradient(Gradient(colors: [c[2].opacity(0.34), c[2].opacity(0)]), center: orb, startRadius: 0, endRadius: h * 0.3))
        circle(orb, h * 0.13, c[2])
        if time == .night {
            let crater = c[1].opacity(0.22)
            circle(CGPoint(x: orb.x - h * 0.04, y: orb.y - h * 0.03), h * 0.028, crater)
            circle(CGPoint(x: orb.x + h * 0.045, y: orb.y + h * 0.01), h * 0.018, crater)
            circle(CGPoint(x: orb.x - h * 0.01, y: orb.y + h * 0.06), h * 0.022, crater)
        }
        func hill(_ color: Color, _ depth: CGFloat, _ first: CGFloat, _ p: [CGFloat]) {
            // Vẽ dư hai bên để khi trôi theo độ nghiêng không hở mép.
            let dx = x - tilt.x * w * depth, dy = y + (1 - rise) * h * depth * 3 + tilt.y * h * depth, spare = w * 0.12
            var path = Path()
            path.move(to: CGPoint(x: dx - spare, y: y + h * 1.2))
            path.addLine(to: CGPoint(x: dx - spare, y: dy + h * first)); path.addLine(to: CGPoint(x: dx, y: dy + h * first))
            for i in stride(from: 0, to: p.count, by: 4) { path.addQuadCurve(to: CGPoint(x: dx + w * p[i + 2], y: dy + h * p[i + 3]), control: CGPoint(x: dx + w * p[i], y: dy + h * p[i + 1])) }
            path.addLine(to: CGPoint(x: dx + w + spare, y: dy + h * p[p.count - 1])); path.addLine(to: CGPoint(x: dx + w + spare, y: y + h * 1.2))
            path.closeSubpath()
            fill(path, with: .color(color))
        }
        hill(c[3], 0.04, 0.60, [0.18, 0.38, 0.40, 0.56, 0.70, 0.78, 1, 0.50])
        hill(c[4], 0.08, 0.78, [0.25, 0.56, 0.52, 0.72, 0.78, 0.86, 1, 0.66])
        hill(c[5], 0.13, 0.92, [0.30, 0.76, 0.58, 0.88, 0.80, 0.98, 1, 0.84])
    }

    /// Phong cảnh nằm gọn trong hình `shape`.
    func landscape(in shape: Path, _ time: Daytime, rise: CGFloat = 1, tilt: CGPoint = .zero) {
        var inside = self
        inside.clip(to: shape)
        inside.landscape(shape.boundingRect, time, rise: rise, tilt: tilt)
    }
}

/// Độ nghiêng của máy so với tư thế đang cầm. Máy nằm yên thì giá trị đứng yên, không vẽ lại gì.
@MainActor @Observable
final class Tilt {
    private(set) var value = CGPoint.zero
    @ObservationIgnored private let sensor = CMMotionManager()
    @ObservationIgnored private var rest: CGPoint?

    func start() {
        guard sensor.isDeviceMotionAvailable, !sensor.isDeviceMotionActive, !UIAccessibility.isReduceMotionEnabled else { return }
        sensor.deviceMotionUpdateInterval = 1 / 60
        sensor.startDeviceMotionUpdates(to: .main) { [weak self] motion, _ in
            guard let motion else { return }
            MainActor.assumeIsolated { self?.move(CGPoint(x: motion.gravity.x, y: -motion.gravity.y)) }
        }
    }
    func stop() { sensor.stopDeviceMotionUpdates(); rest = nil }

    private func move(_ now: CGPoint) {
        let from = rest ?? now
        rest = CGPoint(x: mix(from.x, now.x, 0.02), y: mix(from.y, now.y, 0.02)) // cầm kiểu khác một lúc thì đó là tư thế cân bằng mới
        let aim = CGPoint(x: min(1, max(-1, (now.x - from.x) * 2.2)), y: min(1, max(-1, (now.y - from.y) * 2.2)))
        let step = CGPoint(x: (aim.x - value.x) * 0.14, y: (aim.y - value.y) * 0.14)
        if hypot(step.x, step.y) > 0.002 { value = CGPoint(x: value.x + step.x, y: value.y + step.y) }
    }
}

/// Tấm ảnh nhỏ bị cắt rời dải khung. Chạm vào để xem lại.
struct CutIllustration: View {
    var start = true
    var time = Daytime.now
    @State private var plays = 0
    @State private var snip = 0
    @State private var tilt = Tilt()
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Film(length: 2.7, start: start, take: plays) { seconds in
            // Nửa đầu là quét, tới 0,42 thì cắt, sau đó dải khung rơi.
            let t = seconds < 1.3 ? phase(seconds, 0.12, 1.3) * 0.42 : 0.42 + phase(seconds, 1.3, 2.7) * 0.58
            Canvas { c, size in draw(c, size, t, tilt.value) }
        }
        .contentShape(.rect)
        .onTapGesture { plays += 1 }
        .task(id: plays) {
            guard plays > 0 else { return }
            try? await Task.sleep(for: .seconds(1.3))
            if !Task.isCancelled { snip += 1 }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: snip)
        .onAppear { tilt.start() }.onDisappear { tilt.stop() }
        .accessibilityElement().accessibilityLabel("Hình minh họa: dải khung watermark bị cắt rời khỏi tấm ảnh")
    }

    private func draw(_ c: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ tilt: CGPoint) {
        let scan = easeInOut(phase(t, 0.10, 0.40)), fall = land(phase(t, 0.42, 0.86))
        let rise = plays > 0 ? 1 : land(phase(t, 0, 0.36))
        let w = min(size.width * 0.80, size.height * 1.05), photoH = w * 0.62, barH = w * 0.15
        let left = (size.width - w) / 2
        let top = mix(size.height * 0.5 - (photoH + barH) / 2, size.height * 0.03, easeInOut(phase(t, 0.42, 0.8)))
        let radius = w * 0.035
        // Cắt xong tấm ảnh nảy nhẹ lên vì hết bị dải khung kéo xuống.
        let kick = phase(t, 0.42, 0.50) - phase(t, 0.50, 0.66)
        var all = c
        all.translateBy(x: size.width / 2, y: size.height / 2)
        all.rotate(by: .degrees(-tilt.x * 2.2 * min(1, max(0, fall))))
        all.translateBy(x: -size.width / 2, y: -size.height / 2)

        var bar = all
        bar.translateBy(x: left + w * 0.02 * fall - tilt.x * w * 0.03 * fall, y: top + photoH + barH * 0.85 * fall)
        bar.rotate(by: .degrees((6.5 - tilt.x * 3) * fall))
        drawBar(bar, CGSize(width: w, height: barH), radius, min(1, max(0, fall)))

        let foot = radius * 0.4 * min(1, max(0, fall))
        let photo = CGRect(x: left, y: top - kick * size.height * 0.012, width: w, height: photoH)
        all.landscape(in: UnevenRoundedRectangle(topLeadingRadius: radius, bottomLeadingRadius: foot, bottomTrailingRadius: foot, topTrailingRadius: radius).path(in: photo), time, rise: rise, tilt: tilt)

        // Đường quét đi xuống rồi dừng đúng ranh giới, sau đó mờ đi khi dải khung rời ra.
        let glow = phase(t, 0.08, 0.14) - phase(t, 0.44, 0.56)
        if glow > 0 {
            let y = mix(top, top + photoH, scan), tail = min(photoH * 0.22, y - top)
            c.fill(Path(CGRect(x: left, y: y - tail, width: w, height: tail)), with: .linearGradient(Gradient(colors: [.clay.opacity(0), .clay.opacity(0.28 * glow)]), startPoint: CGPoint(x: 0, y: y - tail), endPoint: CGPoint(x: 0, y: y)))
            c.fill(Path(roundedRect: CGRect(x: left - w * 0.05, y: y - 1.25, width: w * 1.1, height: 2.5), cornerRadius: 1.25), with: .color(.clay.opacity(glow)))
        }
    }

    private func drawBar(_ c: GraphicsContext, _ s: CGSize, _ radius: CGFloat, _ off: CGFloat) {
        let top = radius * 0.4 * off
        let shape = UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: radius, bottomTrailingRadius: radius, topTrailingRadius: top).path(in: CGRect(origin: .zero, size: s))
        c.fill(shape, with: .color(.card)); c.stroke(shape, with: .color(.edge), lineWidth: 1)
        func strip(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ alpha: Double) {
            c.fill(Path(roundedRect: CGRect(x: s.width * x, y: s.height * y, width: s.width * w, height: s.height * h), cornerRadius: s.height * h / 2), with: .color(.ink.opacity(alpha)))
        }
        strip(0.05, 0.30, 0.27, 0.17, 0.85); strip(0.05, 0.60, 0.17, 0.10, 0.35)
        for (i, dot) in Color.frameDots.enumerated() {
            let at = CGPoint(x: s.width * (0.72 + CGFloat(i) * 0.065), y: s.height * 0.38)
            c.circle(at, s.height * 0.12, dot)
            if scheme == .dark { c.circle(at, s.height * 0.12, .white.opacity(0.16)) }
        }
        strip(0.70, 0.64, 0.24, 0.10, 0.35)
    }
}

/// Lưới ảnh nhỏ với đường quét chạy qua; tấm nào có khung thì dải khung sáng lên. `clean`: không còn tấm nào có khung.
struct Searching: View {
    let running: Bool
    var clean = false
    @Environment(\.accessibilityReduceMotion) private var still
    private let gap: CGFloat = 10

    var body: some View {
        ZStack {
            // Ảnh nhỏ nằm ở lớp riêng: đường quét chạy thì chỉ vẽ lại phần sáng, không vẽ lại mười hai phong cảnh.
            Canvas { c, size in
                tiles(size) { tile, i, bar in
                    c.fill(Path(roundedRect: tile.insetBy(dx: -0.5, dy: -0.5), cornerRadius: 7.5), with: .color(.line))
                    c.fill(Path(roundedRect: tile, cornerRadius: 7), with: .color(.card))
                    var inner = tile.insetBy(dx: 3, dy: 3)
                    if framed(i) { inner.size.height -= bar }
                    c.landscape(in: Path(roundedRect: inner, cornerRadius: 5), Daytime.allCases[(i * 3 + i / 4) % 4])
                }
            }
            TimelineView(.animation(paused: !running || still)) { time in
                let beat = time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 4.4) / 2.2
                let at = running && !still ? CGFloat(beat < 1 ? beat : 2 - beat) : 0.62
                Canvas { c, size in
                    let y = size.height * at, h = (size.height - gap * 2) / 3
                    tiles(size) { tile, i, bar in
                        guard framed(i) else { return }
                        let lit = min(1, max(running ? 0.22 : 0.85, 1 - abs(y - tile.maxY) / (h * 1.1)))
                        c.fill(Path(roundedRect: CGRect(x: tile.minX + 3, y: tile.maxY - bar, width: tile.width - 6, height: bar - 3), cornerRadius: 3), with: .color(.clay.opacity(lit)))
                    }
                    if running {
                        c.fill(Path(CGRect(x: 0, y: y - h, width: size.width, height: h)), with: .linearGradient(Gradient(colors: [.clay.opacity(0), .clay.opacity(0.18)]), startPoint: CGPoint(x: 0, y: y - h), endPoint: CGPoint(x: 0, y: y)))
                        c.fill(Path(roundedRect: CGRect(x: 0, y: y - 1.25, width: size.width, height: 2.5), cornerRadius: 1.25), with: .color(.clay))
                    }
                }
            }
        }
        .frame(width: 228, height: 176)
        .accessibilityElement().accessibilityLabel(running ? "Đang tìm ảnh có khung" : "").accessibilityHidden(!running)
    }

    private func framed(_ i: Int) -> Bool { !clean && (i % 5 == 1 || i == 10) }
    private func tiles(_ size: CGSize, _ draw: (CGRect, Int, CGFloat) -> Void) {
        let w = (size.width - gap * 3) / 4, h = (size.height - gap * 2) / 3
        for i in 0..<12 { draw(CGRect(x: CGFloat(i % 4) * (w + gap), y: CGFloat(i / 4) * (h + gap), width: w, height: h), i, h * 0.24) }
    }
}

/// Một chồng ảnh tách thành hai bản, bản gốc và bản sạch, rồi dấu tích đóng xuống.
struct KeepIllustration: View {
    var start = true
    var body: some View {
        Film(length: 1.6, start: start) { t in
            Canvas { c, size in
                let part = land(phase(t, 0.1, 0.8))
                let w = min(size.width * 0.52, size.height * 0.66), h = w * 0.74
                func sheet(_ dx: CGFloat, _ dy: CGFloat, _ turn: Double, framed: Bool) {
                    var c = c
                    c.translateBy(x: size.width / 2 + dx, y: size.height / 2 + dy); c.rotate(by: .degrees(turn))
                    let border = w * 0.035, foot = framed ? h * 0.20 : border
                    let box = CGRect(x: -w / 2, y: -h / 2, width: w, height: h)
                    let shape = Path(roundedRect: box, cornerRadius: w * 0.05)
                    c.fill(shape, with: .color(.card)); c.stroke(shape, with: .color(.edge), lineWidth: 1)
                    let inner = CGRect(x: box.minX + border, y: box.minY + border, width: w - border * 2, height: h - border - foot)
                    c.landscape(in: Path(roundedRect: inner, cornerRadius: w * 0.03), .now)
                    guard framed else { return }
                    c.fill(Path(roundedRect: CGRect(x: inner.minX, y: box.maxY - foot * 0.62, width: w * 0.26, height: foot * 0.24), cornerRadius: foot * 0.12), with: .color(.ink.opacity(0.8)))
                    for (i, dot) in Color.frameDots.enumerated() { c.circle(CGPoint(x: inner.maxX - w * 0.045 * CGFloat(3 - i) - foot * 0.14, y: box.maxY - foot * 0.5), foot * 0.14, dot) }
                }
                sheet(-w * 0.36 * part, -h * 0.20 * part, -7 * part, framed: true)
                sheet(w * 0.34 * part, h * 0.24 * part, 5 * part, framed: false)
                let stamp = land(phase(t, 0.85, 1.25))
                if stamp > 0 {
                    var c = c
                    c.opacity = min(1, stamp)
                    let at = CGPoint(x: size.width / 2 + w * 0.80, y: size.height / 2 + h * 0.66), r = w * 0.13 * mix(1.7, 1, stamp)
                    c.circle(at, r * 1.18, .card); c.circle(at, r, .clay)
                    c.tick(at, r, phase(t, 1.06, 1.46), .onClay)
                }
            }
        }
        .accessibilityElement().accessibilityLabel("Hình minh họa: bản gốc và bản đã xóa khung nằm cạnh nhau")
    }
}
