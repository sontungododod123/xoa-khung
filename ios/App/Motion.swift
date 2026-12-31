import SwiftUI

extension Animation {
    static let bouncy2 = Animation.spring(duration: 0.42, bounce: 0.32)
    static let settle = Animation.spring(duration: 0.44, bounce: 0.12)
}

func mix(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }
func phase(_ t: CGFloat, _ from: CGFloat, _ to: CGFloat) -> CGFloat { min(1, max(0, (t - from) / (to - from))) }
func easeInOut(_ x: CGFloat) -> CGFloat { x < 0.5 ? 4 * x * x * x : 1 - pow(-2 * x + 2, 3) / 2 }
/// Lấy đà rồi vọt đi.
func leave(_ x: CGFloat) -> CGFloat { x * x * (1.6 * x - 0.6 * x * x) }
/// Rơi rồi nảy nhẹ một nhịp trước khi nằm yên.
func land(_ x: CGFloat) -> CGFloat { let c: CGFloat = 1.4, p = x - 1; return 1 + (c + 1) * p * p * p + c * p * p }

/// Nhấn thì lún xuống, nhả thì bật lại.
struct Press: ButtonStyle {
    var depth: CGFloat = 0.965
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? depth : 1)
            .opacity(configuration.isPressed ? 0.88 : 1)
            .animation(.bouncy2, value: configuration.isPressed)
    }
}
extension ButtonStyle where Self == Press { static func press(_ depth: CGFloat = 0.965) -> Press { Press(depth: depth) } }

/// Diễn một đoạn phim dài `length` giây rồi đứng yên hẳn, không vẽ thêm khung hình nào. Đổi `take` để diễn lại.
struct Film<Content: View>: View {
    let length: Double
    var start = true
    var take = 0
    @ViewBuilder let content: (_ seconds: CGFloat) -> Content
    private struct Key: Equatable { let start: Bool, take: Int }
    @State private var began: Date?
    @State private var shown: Key?
    @Environment(\.accessibilityReduceMotion) private var still

    private var key: Key { Key(start: start, take: take) }

    var body: some View {
        let over = start && (still || shown == key)
        TimelineView(.animation(paused: over || began == nil)) { time in
            content(over ? length : began.map { min(length, max(0, time.date.timeIntervalSince($0))) } ?? 0)
        }
        .task(id: key) {
            guard start else { began = nil; shown = nil; return }
            if shown == key { return } // quay lại từ màn hình khác thì không diễn lại
            began = .now
            try? await Task.sleep(for: .seconds(length))
            shown = key // rời đi giữa chừng cũng coi như xem xong
        }
    }
}

/// Trồi lên theo thứ tự `order` khi `start`.
struct Appear: ViewModifier {
    let order: Int
    let start: Bool
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        content
            .opacity(shown ? 1 : 0)
            .offset(y: shown || still ? 0 : 26)
            .onChange(of: start, initial: true) {
                if start, !shown { withAnimation(.spring(duration: 0.6, bounce: 0.16).delay(Double(order) * 0.055)) { shown = true } }
            }
    }
}
extension View {
    func appear(_ order: Int, _ start: Bool = true) -> some View { modifier(Appear(order: order, start: start)) }

    /// Kính của iOS 26; đời cũ hơn thì dùng nền mờ.
    @ViewBuilder func glass(_ shape: some Shape, tint: Color? = nil, interactive: Bool = false) -> some View {
        if #available(iOS 26, *) {
            glassEffect(.regular.tint(tint).interactive(interactive), in: shape)
        } else if let tint {
            background(tint, in: shape)
        } else {
            background(.regularMaterial, in: shape).overlay { shape.stroke(Color.line, lineWidth: 0.5) }
        }
    }

    /// Dòng chữ có số: từng chữ số lăn sang giá trị mới.
    func rolling(_ text: String) -> some View { contentTransition(.numericText()).animation(.snappy, value: text) }
}

/// Kéo cả tấm theo ngón tay về phía `edge`: đủ xa hoặc đủ nhanh thì gọi `action`, chưa đủ thì bật về. Kéo ngược hướng, hoặc không có `action`, thì chỉ nhích nặng tay.
struct Pull: ViewModifier {
    let edge: VerticalEdge
    /// Tấm này không biến mất sau khi kéo, nên chỉ đi theo một phần.
    var stays = false
    let action: (() -> Void)?
    @State private var y: CGFloat = 0
    @State private var armed = false
    @State private var left = false
    @GestureState private var touching = false
    private var sign: CGFloat { edge == .bottom ? 1 : -1 }

    func body(content: Content) -> some View {
        content.offset(y: y)
            .highPriorityGesture(DragGesture(minimumDistance: 12, coordinateSpace: .global)
                .updating($touching) { _, on, _ in on = true }
                .onChanged { drag in
                    let d = drag.translation.height * sign, along = d > 0 && action != nil
                    y = sign * (along ? d * (stays ? 0.4 : 1) : (d < 0 ? -1 : 1) * 26 * (1 - exp(-abs(d) / 130)))
                    armed = along && d > 90
                }
                .onEnded { drag in
                    guard let action, drag.translation.height * sign > 0, armed || drag.predictedEndTranslation.height * sign > 260 else { return }
                    left = !stays
                    action()
                })
            .onChange(of: touching) {
                if touching { return }
                armed = false
                if !left { withAnimation(.bouncy2) { y = 0 }; return }
                // Đang rời màn hình thì giữ nguyên chỗ; vì lẽ gì đó còn ở lại thì quay về.
                Task { try? await Task.sleep(for: .seconds(0.6)); left = false; withAnimation(.bouncy2) { y = 0 } }
            }
            .sensoryFeedback(.impact(weight: .light), trigger: armed) { _, now in now }
    }
}
extension View { func pull(_ edge: VerticalEdge, stays: Bool = false, _ action: (() -> Void)?) -> some View { modifier(Pull(edge: edge, stays: stays, action: action)) } }

/// Nút chính của mỗi màn hình.
struct BigButton: View {
    let label: String
    var fill = true
    let action: () -> Void
    @Environment(\.isEnabled) private var on
    init(_ label: String, fill: Bool = true, action: @escaping () -> Void) { self.label = label; self.fill = fill; self.action = action }
    var body: some View {
        Button(action: action) {
            Text(label).font(.headline).rolling(label).lineLimit(1).minimumScaleFactor(0.7)
                .foregroundStyle(on ? Color.onClay : Color.soft)
                .padding(.horizontal, 22).frame(maxWidth: fill ? .infinity : nil, minHeight: 54)
                .background(on ? Color.clay : Color.tray, in: .capsule).contentShape(.capsule)
        }.buttonStyle(.press())
    }
}

struct SideButton: View {
    let label: String
    let action: () -> Void
    init(_ label: String, action: @escaping () -> Void) { self.label = label; self.action = action }
    var body: some View {
        Button(action: action) {
            Text(label).font(.headline).foregroundStyle(Color.ink).lineLimit(1).minimumScaleFactor(0.7)
                .padding(.horizontal, 18).frame(maxWidth: .infinity, minHeight: 54).contentShape(.capsule)
                .overlay { Capsule().stroke(Color.edge) }
        }.buttonStyle(.press())
    }
}

/// Thanh tiến độ gợn sóng.
struct WaveProgress: View {
    let value: Double
    @Environment(\.accessibilityReduceMotion) private var still
    var body: some View {
        TimelineView(.animation(paused: still)) { time in
            Wave(value: value, shift: still ? 0 : time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 60) * 26)
                .animation(.smooth, value: value)
        }
        .frame(height: 12)
        .accessibilityElement().accessibilityLabel("Tiến độ").accessibilityValue("\(Int(value * 100)) phần trăm")
    }
    private struct Wave: View, Animatable {
        var value: Double
        let shift: Double
        var animatableData: Double { get { value } set { value = newValue } }
        var body: some View {
            Canvas { c, size in
                let mid = size.height / 2, end = 2 + (size.width - 4) * min(1, max(0, value))
                var track = Path()
                track.move(to: CGPoint(x: min(size.width - 2, end + 8), y: mid)); track.addLine(to: CGPoint(x: size.width - 2, y: mid))
                if value < 0.97 { c.stroke(track, with: .color(.line), style: .init(lineWidth: 4, lineCap: .round)) }
                var wave = Path()
                for x in stride(from: 2, through: max(2, end), by: 2) {
                    let calm = min(1, min(x - 2, end - x) / 14)
                    let at = CGPoint(x: x, y: mid + sin((x - shift) / 6) * 2.8 * max(0, calm))
                    if x == 2 { wave.move(to: at) } else { wave.addLine(to: at) }
                }
                c.stroke(wave, with: .color(.clay), style: .init(lineWidth: 4, lineCap: .round, lineJoin: .round))
            }
        }
    }
}

extension GraphicsContext {
    /// Dấu tích được viết ra dần theo `progress` trong vòng tròn bán kính `r`.
    func tick(_ at: CGPoint, _ r: CGFloat, _ progress: CGFloat, _ color: Color) {
        if progress <= 0 { return }
        var p = Path()
        p.move(to: CGPoint(x: at.x - r * 0.40, y: at.y + r * 0.04))
        p.addLine(to: CGPoint(x: at.x - r * 0.10, y: at.y + r * 0.32))
        p.addLine(to: CGPoint(x: at.x + r * 0.42, y: at.y - r * 0.26))
        stroke(p.trimmedPath(from: 0, to: progress), with: .color(color), style: .init(lineWidth: r * 0.14, lineCap: .round, lineJoin: .round))
    }
    func circle(_ at: CGPoint, _ r: CGFloat, _ color: Color) { fill(Path(ellipseIn: CGRect(x: at.x - r, y: at.y - r, width: r * 2, height: r * 2)), with: .color(color)) }
}
