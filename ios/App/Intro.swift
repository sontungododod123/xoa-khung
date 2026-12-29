import SwiftUI

/// Mở app: khung hình đầu trùng khít màn khởi động của hệ thống, dải khung ghép vào ảnh, đường quét chạy qua,
/// rồi vết cắt xẻ đôi cả màn hình để lộ trang chủ. Chạm vào thì bỏ qua. Nét vẽ khớp với hình LaunchMark trong Assets.
struct Intro: View {
    /// Trang chủ bắt đầu lộ ra; diễn xong.
    let onOpen: () -> Void
    let onEnd: () -> Void
    private static let cut: CGFloat = 0.78, open: CGFloat = 0.94, end: CGFloat = 1.56
    @State private var began: Date?
    @State private var skipped = false
    @State private var snip = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(paused: began == nil)) { time in
            let now = began.map { CGFloat(time.date.timeIntervalSince($0)) } ?? 0
            Canvas(rendersAsynchronously: false) { c, size in draw(c, size, max(0, now)) }
        }
        .ignoresSafeArea()
        .contentShape(.rect)
        .onTapGesture { if let began, Date.now.timeIntervalSince(began) < Self.open { skipped = true } }
        .task(id: skipped) {
            if still { onOpen(); withAnimation(.easeOut(duration: 0.3)) { onEnd() }; return }
            if skipped { began = .now - Self.open } else {
                try? await Task.sleep(for: .milliseconds(60)) // để khung hình đầu lên màn hình đã
                began = .now
                guard await wait(Self.cut) else { return }
                snip = true
                guard await wait(Self.open - Self.cut) else { return }
            }
            onOpen()
            guard await wait(Self.end - Self.open) else { return }
            onEnd()
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: snip)
        .accessibilityHidden(true)
    }

    private func wait(_ seconds: CGFloat) async -> Bool { (try? await Task.sleep(for: .seconds(seconds))) != nil }

    private func draw(_ c: GraphicsContext, _ size: CGSize, _ now: CGFloat) {
        func p(_ from: CGFloat, _ to: CGFloat) -> CGFloat { phase(now, from, to) }
        let k: CGFloat = 288 / 108
        let origin = CGPoint(x: size.width / 2 - 54 * k, y: size.height / 2 - 54 * k)
        let cut = origin.y + 61 * k
        let open = leave(p(Self.open, Self.end))
        let attach = land(p(0.13, 0.43)), fall = p(Self.cut, Self.open + 0.26)
        func art(_ c: GraphicsContext) -> GraphicsContext { var c = c; c.translateBy(x: origin.x, y: origin.y); c.scaleBy(x: k, y: k); return c }

        // Nửa dưới rơi xuống và nghiêng đi, y như dải khung của tấm ảnh.
        var low = c
        low.translateBy(x: 0, y: cut + (size.height - cut) * 1.35 * open); low.rotate(by: .degrees(9 * open)); low.translateBy(x: 0, y: -cut)
        low.fill(Path(CGRect(x: -size.width * 0.3, y: cut, width: size.width * 1.6, height: size.height * 1.2)), with: .color(.launch))
        var bar = art(low)
        bar.opacity = 1 - p(Self.cut + 0.09, Self.open + 0.2)
        bar.translateBy(x: 32 - attach + 2 * fall, y: 70 - 5 * attach + 30 * fall * fall)
        bar.rotate(by: .degrees(mix(11, 0, attach) + 16 * fall)); bar.translateBy(x: -32, y: -70)
        bar.fill(UnevenRoundedRectangle(bottomLeadingRadius: 4, bottomTrailingRadius: 4, style: .circular).path(in: CGRect(x: 33, y: 66, width: 44, height: 12)), with: .color(.cream))
        bar.fill(Path(CGRect(x: 38, y: 70.5, width: 16, height: 3)), with: .color(.launch))
        bar.circle(CGPoint(x: 65.2, y: 72), 1.7, .launch); bar.circle(CGPoint(x: 70.2, y: 72), 1.7, .launch)
        let shown = p(0.26, 0.7)
        var name = low
        name.opacity = shown
        name.draw(Text("Xóa Khung").font(.serif(.largeTitle)).foregroundStyle(Color.cream), at: CGPoint(x: size.width / 2, y: origin.y + (99 + 6 * (1 - easeInOut(shown))) * k))

        // Nửa trên kéo tấm ảnh đi lên.
        var high = c
        high.translateBy(x: 0, y: -cut * 1.05 * open)
        high.fill(Path(CGRect(x: 0, y: 0, width: size.width, height: cut + 0.5)), with: .color(.launch))
        var print = art(high)
        print.translateBy(x: 0, y: -(p(Self.cut, Self.cut + 0.06) - p(Self.cut + 0.06, Self.open + 0.06)))
        print.fill(UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4, style: .circular).path(in: CGRect(x: 32, y: 29, width: 44, height: 32)), with: .color(.cream))
        print.circle(CGPoint(x: 64, y: 40), 5, Color(0xE9B99F))
        print.fill(Path { h in h.addLines([(32, 61), (32, 55), (44, 43), (55, 54), (61, 49), (76, 61)].map { CGPoint(x: $0.0, y: $0.1) }); h.closeSubpath() }, with: .color(Color(0x3D4F45)))

        // Tới đúng ranh giới thì đường quét vươn ra hết bề ngang: đó là chỗ màn hình sắp bị cắt.
        let glow = p(0.43, 0.5) - p(Self.cut, Self.cut + 0.12)
        if glow > 0 {
            let y = mix(origin.y + 27 * k, cut, easeInOut(p(0.43, Self.cut)))
            func line(_ color: Color, _ half: CGFloat) { c.fill(Path(CGRect(x: size.width / 2 - half, y: y - 1.25, width: half * 2, height: 2.5)), with: .color(color.opacity(glow))) }
            line(.cream, mix(26 * k, size.width, easeInOut(p(Self.cut - 0.11, Self.cut + 0.04))))
            line(.launch, 22 * k) // tấm ảnh cũng màu kem, nên đoạn đè lên ảnh phải đổi màu mới thấy
        }
    }
}
