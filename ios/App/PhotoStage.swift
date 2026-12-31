import SwiftUI

/// Các con số đang chạy của khung vẽ, gộp lại để SwiftUI nội suy cùng lúc.
struct StageValues: VectorArithmetic {
    /// 0: thấy cả ảnh, 1: chỉ còn phần giữ lại.
    var cut = 0.0, scan = 0.0, handles = 0.0, zoom = 1.0, panX = 0.0, panY = 0.0
    var left = 0.0, top = 0.0, right = 0.0, bottom = 0.0

    static var zero: StageValues { .init(zoom: 0) }
    private static let fields: [WritableKeyPath<StageValues, Double>] = [\.cut, \.scan, \.handles, \.zoom, \.panX, \.panY, \.left, \.top, \.right, \.bottom]
    private func with(_ other: StageValues, _ join: (Double, Double) -> Double) -> StageValues {
        var out = self
        for f in Self.fields { out[keyPath: f] = join(self[keyPath: f], other[keyPath: f]) }
        return out
    }
    static func + (a: StageValues, b: StageValues) -> StageValues { a.with(b, +) }
    static func - (a: StageValues, b: StageValues) -> StageValues { a.with(b, -) }
    mutating func scale(by k: Double) { for f in Self.fields { self[keyPath: f] *= k } }
    var magnitudeSquared: Double { Self.fields.reduce(0) { $0 + self[keyPath: $1] * self[keyPath: $1] } }
}

/// Phép chiếu từ pixel ảnh gốc ra màn hình.
private struct Projection {
    let scale: CGFloat
    private let origin: CGPoint
    init(_ canvas: CGSize, _ photo: CGSize, _ v: StageValues) {
        let pad = mix(14, 32, v.handles)
        let room = CGSize(width: max(1, canvas.width - pad * 2), height: max(1, canvas.height - pad * 2))
        let keep = Self.keep(photo, v)
        let whole = min(room.width / photo.width, room.height / photo.height), kept = min(room.width / keep.width, room.height / keep.height)
        scale = mix(whole, kept, v.cut) * v.zoom
        let cx = mix(photo.width / 2, keep.midX, v.cut), cy = mix(photo.height / 2, keep.midY, v.cut)
        origin = CGPoint(x: canvas.width / 2 + v.panX - cx * scale, y: canvas.height / 2 + v.panY - cy * scale)
    }
    static func keep(_ photo: CGSize, _ v: StageValues) -> CGRect { CGRect(x: v.left, y: v.top, width: max(1, photo.width - v.left - v.right), height: max(1, photo.height - v.top - v.bottom)) }
    func callAsFunction(_ r: CGRect) -> CGRect { CGRect(x: origin.x + r.minX * scale, y: origin.y + r.minY * scale, width: r.width * scale, height: r.height * scale) }
    func back(_ p: CGPoint) -> CGPoint { CGPoint(x: (p.x - origin.x) / scale, y: (p.y - origin.y) / scale) }
}

/// Một tấm ảnh trong trình chỉnh: cảnh cắt khung, phóng to, nhấn giữ để so, kéo cạnh.
struct PhotoStage: View {
    let model: AppModel
    let item: PhotoItem
    let photo: Photo
    let active: Bool
    let adjusting: Bool
    let original: Bool
    @Binding var side: Side
    @Binding var zoomed: Bool
    @State private var sharp: CGImage?
    @State private var v = StageValues()
    @State private var holding = false
    @State private var finger: CGPoint?
    /// Cạnh thứ hai khi kéo ở góc.
    @State private var also: Side?
    @State private var moved = false
    @State private var from = Insets()
    @State private var click = 0
    @State private var snapped = 0
    @Environment(\.accessibilityReduceMotion) private var still

    private var whole: Bool { adjusting || original || holding }
    private var size: CGSize { CGSize(width: photo.width, height: photo.height) }
    private var now: StageValues {
        var all = v
        (all.left, all.top, all.right, all.bottom) = (Double(item.insets.left), Double(item.insets.top), Double(item.insets.right), Double(item.insets.bottom))
        return all
    }

    var body: some View {
        GeometryReader { box in
            StageCanvas(v: now, image: sharp ?? photo.thumbnail, photo: size, sides: [side, also].compactMap { $0 }, finger: finger)
                .overlay { pad(box.size) }
        }
        .accessibilityElement().accessibilityAddTraits(.isImage).accessibilityLabel(whole ? "Ảnh gốc còn khung" : "Ảnh sau khi xóa khung")
        .task {
            let file = photo.file
            sharp = await Task.detached(priority: .userInitiated) { file.small(2400) }.value
        }
        .onAppear { if item.revealed { v.cut = whole ? 0 : 1 } }
        .task(id: active) { if active { await reveal() } else { reset() } }
        .onChange(of: whole) { if item.revealed { withAnimation(whole ? .spring(duration: 0.32) : .spring(duration: 0.5, bounce: 0.2)) { v.cut = whole ? 0 : 1 } } }
        .onChange(of: adjusting) {
            withAnimation(.settle) { v.handles = adjusting ? 1 : 0; (v.zoom, v.panX, v.panY) = (1, 0, 0) }
            zoomed = false
        }
        .sensoryFeedback(.selection, trigger: click)
        .sensoryFeedback(.impact(weight: .medium), trigger: snapped)
        .sensoryFeedback(.impact(weight: .medium), trigger: item.revealed) { _, now in now && !item.insets.isEmpty }
    }

    /// Lần đầu hiện ảnh: đường quét chạy xuống rồi khung rơi ra.
    private func reveal() async {
        guard !item.revealed else { return }
        if !item.insets.isEmpty, !still {
            try? await Task.sleep(for: .seconds(0.35)) // chờ ảnh bay vào chỗ
            withAnimation(.easeInOut(duration: 0.75)) { v.scan = 1 }
            try? await Task.sleep(for: .seconds(0.87))
            if Task.isCancelled { v.scan = 0; return }
        }
        item.revealed = true
        withAnimation(.spring(duration: 0.62, bounce: 0.2)) { v.cut = whole ? 0 : 1 }
        try? await Task.sleep(for: .seconds(0.7))
        v.scan = 0
    }

    private func reset() { (v.zoom, v.panX, v.panY) = (1, 0, 0); holding = false }

    private func pad(_ box: CGSize) -> some View {
        TouchPad(adjusting: adjusting, zoomed: v.zoom > 1.01) { p in
            grab(p, box)
        } drag: { shift, at, state in
            switch state {
            case .began: from = item.insets; moved = false
            case .changed:
                if finger == nil, hypot(shift.x, shift.y) < 6 { return }
                finger = at
                var next = from, clicked = false
                for s in [side, also].compactMap({ $0 }) {
                    var d = switch s { case .left: shift.x; case .right: -shift.x; case .top: shift.y; case .bottom: -shift.y }
                    // Kéo ở góc: tay lệch nhẹ sang bên thì chưa tính, để khỏi cắt lẹm cạnh không định cắt.
                    if also != nil { d = d > 0 ? max(0, d - 12) : min(0, d + 12) }
                    let value = photo.clamp(next, s, Int((CGFloat(from[s]) + d / Projection(box, size, now).scale).rounded()))
                    let last = item.insets[s], target = photo.detected[s]
                    if value != last, (last < target) != (value < target) || value == target { clicked = true }
                    next = next.with(s, value)
                }
                if next == item.insets { return }
                if clicked { click += 1 }
                if !moved { item.mark(); moved = true }
                model.adjust(item, next)
            case .ended:
                let changed = [side, also].compactMap { $0 }.filter { from[$0] != item.insets[$0] }
                (finger, also) = (nil, nil)
                Task { for s in changed { if await model.snap(item, s) { snapped += 1 } } }
            default: // ngón thứ hai đặt xuống để phóng to: trả vết cắt về chỗ cũ
                (finger, also) = (nil, nil)
                if moved { withAnimation(.settle) { item.insets = item.past.popLast() ?? from } }
            }
        } hold: { on in holding = on
        } pinch: { k, at in
            let next = min(10, max(0.8, v.zoom * k)), c = CGPoint(x: at.x - box.width / 2, y: at.y - box.height / 2)
            v.panX = (v.panX - c.x) * next / v.zoom + c.x
            v.panY = (v.panY - c.y) * next / v.zoom + c.y
            v.zoom = next
        } move: { d in
            let k = v.zoom > 1.01 ? 1 : 0.25 // chưa phóng to thì chỉ nhích nhẹ rồi bật về
            v.panX += d.x * k; v.panY += d.y * k
        } rest: { speed in
            var end = v
            end.zoom = min(8, max(1, v.zoom))
            let room = CGSize(width: box.width * (end.zoom - 1) / 2, height: box.height * (end.zoom - 1) / 2)
            end.panX = min(room.width, max(-room.width, v.panX + speed.x * 0.16))
            end.panY = min(room.height, max(-room.height, v.panY + speed.y * 0.16))
            withAnimation(.spring(duration: 0.5, bounce: 0)) { v = end }
            zoomed = end.zoom > 1.01
        } tap: { p in
            withAnimation(.settle) {
                if v.zoom > 1.01 { (v.zoom, v.panX, v.panY) = (1, 0, 0) } else { (v.zoom, v.panX, v.panY) = (3, (box.width / 2 - p.x) * 2, (box.height / 2 - p.y) * 2) }
            }
            zoomed = v.zoom > 1.01
        }
    }

    /// Bắt cạnh gần ngón tay nhất; sát góc thì bắt cả hai cạnh.
    private func grab(_ p: CGPoint, _ box: CGSize) -> Bool {
        let r = Projection(box, size, now)(Projection.keep(size, now))
        let x = min(abs(p.x - r.minX), abs(p.x - r.maxX)), y = min(abs(p.y - r.minY), abs(p.y - r.maxY))
        if min(x, y) > 44 { return false }
        let across: Side = x == abs(p.x - r.minX) ? .left : .right, down: Side = y == abs(p.y - r.minY) ? .top : .bottom
        side = x < y ? across : down
        also = max(x, y) <= 30 ? (x < y ? down : across) : nil
        return true
    }
}

private struct StageCanvas: View, Animatable {
    var v: StageValues
    let image: CGImage
    let photo: CGSize
    let sides: [Side]
    let finger: CGPoint?
    var animatableData: StageValues { get { v } set { v = newValue } }

    var body: some View {
        Canvas { c, size in
            let picture = c.resolve(Image(decorative: image, scale: 1).interpolation(.high))
            let view = Projection(size, photo, v)
            let full = CGRect(origin: .zero, size: photo), keep = Projection.keep(photo, v)
            /// Một phần ảnh, tính theo pixel ảnh gốc, có thể dịch và nghiêng.
            func piece(_ part: CGRect, _ shift: CGPoint = .zero, _ tilt: Double = 0, _ alpha: Double = 1) {
                if part.width < 0.5 || part.height < 0.5 { return }
                let r = view(part)
                var c = c
                c.opacity = alpha
                c.translateBy(x: r.minX + shift.x, y: r.minY + shift.y); c.rotate(by: .degrees(tilt)); c.translateBy(x: -r.minX, y: -r.minY)
                if part != full { c.clip(to: Path(r)) }
                c.draw(picture, in: view(full))
            }
            if v.cut <= 0.001 { piece(full) } else {
                // Bốn dải khung rời ra khỏi ảnh; dải dưới vừa rơi vừa nghiêng.
                let gone = min(1, max(0, v.cut)), alpha = 1 - gone * 1.15
                if alpha > 0 {
                    let far = min(size.width, size.height) * 0.35 * gone * gone
                    piece(CGRect(x: 0, y: 0, width: photo.width, height: keep.minY), CGPoint(x: 0, y: -far), 0, alpha)
                    piece(CGRect(x: 0, y: keep.minY, width: keep.minX, height: keep.height), CGPoint(x: -far, y: 0), 0, alpha)
                    piece(CGRect(x: keep.maxX, y: keep.minY, width: photo.width - keep.maxX, height: keep.height), CGPoint(x: far, y: 0), 0, alpha)
                    piece(CGRect(x: 0, y: keep.maxY, width: photo.width, height: photo.height - keep.maxY), CGPoint(x: 0, y: far * 1.6), 9 * gone, alpha)
                }
                piece(keep)
            }
            let edge = view(keep), all = view(full)
            if v.scan > 0, v.cut < 0.5 {
                let fade = min(1, max(0, 1 - v.cut * 4)), y = mix(all.minY, edge.maxY, v.scan), tail = min(120, y - all.minY)
                c.fill(Path(CGRect(x: all.minX, y: y - tail, width: all.width, height: tail)), with: .linearGradient(Gradient(colors: [.clay.opacity(0), .clay.opacity(0.3 * fade)]), startPoint: CGPoint(x: 0, y: y - tail), endPoint: CGPoint(x: 0, y: y)))
                c.fill(Path(CGRect(x: all.minX, y: y - 1.25, width: all.width, height: 2.5)), with: .color(.clay.opacity(fade)))
            }
            if v.handles > 0 { handles(c, size, all, edge) }
            if let finger { loupe(c, size, picture, view, keep, finger) }
        }
    }

    private func handles(_ c: GraphicsContext, _ size: CGSize, _ all: CGRect, _ edge: CGRect) {
        var c = c
        c.opacity = min(1, max(0, v.handles))
        var shade = Path(all)
        shade.addRect(edge)
        c.fill(shade, with: .color(.clay.opacity(0.34)), style: .init(eoFill: true))
        for s in Side.allCases {
            let a = CGPoint(x: s == .right ? edge.maxX : edge.minX, y: s == .bottom ? edge.maxY : edge.minY)
            let b = CGPoint(x: s == .left ? edge.minX : edge.maxX, y: s == .top ? edge.minY : edge.maxY)
            func line(_ a: CGPoint, _ b: CGPoint, _ width: CGFloat, _ color: Color) { c.stroke(Path { $0.move(to: a); $0.addLine(to: b) }, with: .color(color), style: .init(lineWidth: width, lineCap: .round)) }
            let on = sides.contains(s), half: CGFloat = on ? 20 : 15
            line(a, b, on ? 2.5 : 1.5, .clay)
            // Đang phóng to thì tay nắm nằm giữa đoạn cạnh còn thấy được.
            let mid = CGPoint(x: middle(a.x, b.x, size.width), y: middle(a.y, b.y, size.height)), dx = s.vertical ? 0 : half, dy = s.vertical ? half : 0
            let p = CGPoint(x: mid.x - dx, y: mid.y - dy), q = CGPoint(x: mid.x + dx, y: mid.y + dy)
            line(p, q, 11, .paper); line(p, q, on ? 7 : 5, .clay)
        }
    }

    private func middle(_ a: CGFloat, _ b: CGFloat, _ room: CGFloat) -> CGFloat {
        let from = max(a, 12), to = min(b, room - 12)
        return from < to ? (from + to) / 2 : (a + b) / 2
    }

    /// Kính lúp đặt xa ngón tay, phóng to đúng chỗ cạnh đang kéo đi qua.
    private func loupe(_ c: GraphicsContext, _ size: CGSize, _ picture: GraphicsContext.ResolvedImage, _ view: Projection, _ keep: CGRect, _ finger: CGPoint) {
        let r: CGFloat = 62, margin: CGFloat = 14
        let center = CGPoint(x: finger.x > size.width / 2 ? r + margin : size.width - r - margin, y: finger.y > size.height / 2 ? r + margin : size.height - r - margin)
        let under = view.back(finger)
        let at = CGPoint(x: sides.contains(.left) ? keep.minX : sides.contains(.right) ? keep.maxX : min(keep.maxX, max(keep.minX, under.x)),
                         y: sides.contains(.top) ? keep.minY : sides.contains(.bottom) ? keep.maxY : min(keep.maxY, max(keep.minY, under.y)))
        let k = max(view.scale * 2, view.scale / v.zoom * 7)
        c.circle(center, r + 3, .paper)
        var glass = c
        glass.clip(to: Path(ellipseIn: CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)))
        glass.draw(picture, in: CGRect(x: center.x - at.x * k, y: center.y - at.y * k, width: photo.width * k, height: photo.height * k))
        for side in sides {
            let arm = side.vertical ? CGSize(width: 1.5, height: r * 2) : CGSize(width: r * 2, height: 1.5)
            glass.fill(Path(CGRect(x: center.x - arm.width / 2, y: center.y - arm.height / 2, width: arm.width, height: arm.height)), with: .color(.clay))
        }
        c.stroke(Path(ellipseIn: CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)), with: .color(.clay), lineWidth: 2)
    }
}

/// Lớp nhận cử chỉ. Dùng thẳng bộ nhận cử chỉ của UIKit để khi kéo cạnh hoặc đang phóng to thì lật trang và vuốt về phải nhường.
private struct TouchPad: UIViewRepresentable {
    let adjusting: Bool
    let zoomed: Bool
    /// Chạm xuống `point`: có bắt được cạnh nào không.
    let grab: (CGPoint) -> Bool
    let drag: (_ moved: CGPoint, _ at: CGPoint, UIGestureRecognizer.State) -> Void
    let hold: (Bool) -> Void
    let pinch: (CGFloat, CGPoint) -> Void
    let move: (CGPoint) -> Void
    let rest: (_ speed: CGPoint) -> Void
    let tap: (CGPoint) -> Void

    func makeCoordinator() -> Hand { Hand(self) }
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isMultipleTouchEnabled = true
        context.coordinator.attach(to: view)
        return view
    }
    func updateUIView(_ view: UIView, context: Context) { context.coordinator.update(self) }

    final class Hand: NSObject, UIGestureRecognizerDelegate {
        private var pad: TouchPad
        private let edge = UILongPressGestureRecognizer(), press = UILongPressGestureRecognizer(), pinch = UIPinchGestureRecognizer(), pan = UIPanGestureRecognizer(), twice = UITapGestureRecognizer()
        private var down = CGPoint.zero
        init(_ pad: TouchPad) { self.pad = pad }

        func attach(to view: UIView) {
            edge.minimumPressDuration = 0
            press.minimumPressDuration = 0.18
            pan.maximumNumberOfTouches = 2
            twice.numberOfTapsRequired = 2
            for (g, action) in [(edge, #selector(onEdge)), (press, #selector(onPress)), (pinch, #selector(onPinch)), (pan, #selector(onPan)), (twice, #selector(onTwice))] as [(UIGestureRecognizer, Selector)] {
                g.addTarget(self, action: action)
                g.delegate = self
                view.addGestureRecognizer(g)
            }
            update(pad)
        }

        func update(_ next: TouchPad) {
            pad = next
            for (g, on) in [(edge, next.adjusting), (press, !next.adjusting && !next.zoomed), (pinch, true), (twice, true)] as [(UIGestureRecognizer, Bool)] where g.isEnabled != on { g.isEnabled = on }
        }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool { g === edge ? pad.grab(touch.location(in: g.view)) : true }
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool { g === pan ? pad.zoomed || pad.adjusting || pinch.state == .began || pinch.state == .changed : true }
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { [g, other].contains(pinch) && [g, other].allSatisfy { $0 === pinch || $0 === pan || $0 === edge } }
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { other.view !== g.view && (g === edge || g === pinch || g === pan && (pad.zoomed || pad.adjusting)) }

        @objc private func onEdge() {
            let at = edge.location(in: edge.view)
            if edge.state == .began { down = at }
            pad.drag(CGPoint(x: at.x - down.x, y: at.y - down.y), at, edge.state)
        }
        @objc private func onPress() {
            switch press.state { case .began: pad.hold(true); case .changed: break; default: pad.hold(false) }
        }
        @objc private func onPinch() {
            if pinch.state == .began, edge.state == .began || edge.state == .changed { edge.isEnabled = false; edge.isEnabled = true } // thôi kéo cạnh để phóng to
            if pinch.state == .changed, pinch.numberOfTouches > 1 { pad.pinch(pinch.scale, pinch.location(in: pinch.view)); pinch.scale = 1 }
            if pinch.state == .ended || pinch.state == .cancelled { pad.rest(.zero) }
        }
        @objc private func onPan() {
            let moved = pan.translation(in: pan.view)
            pan.setTranslation(.zero, in: pan.view)
            if pan.state == .changed { pad.move(moved) }
            if pan.state == .ended || pan.state == .cancelled { pad.rest(pan.velocity(in: pan.view)) }
        }
        @objc private func onTwice() { pad.tap(twice.location(in: twice.view)) }
    }
}
