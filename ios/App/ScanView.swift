import PhotosUI
import SwiftUI

/// Mọi ảnh có khung trong máy; bỏ chọn tấm nào muốn giữ rồi xóa khung một lượt.
struct ScanView: View {
    @Bindable var model: AppModel
    let space: Namespace.ID
    @State private var photos = false
    @State private var entered = false
    @State private var limited = false
    /// Chụm hai ngón để đổi cỡ ảnh trong lưới: -1 nhỏ hơn, 1 to hơn mức thường.
    @AppStorage("gridZoom") private var zoom = 0
    @State private var pinched: CGFloat = 1
    /// Đang vuốt ngang để chọn: bắt đầu từ ảnh nào, trước đó đã bỏ chọn những ảnh nào, và lần vuốt này là chọn hay bỏ chọn.
    @State private var sweeping: (from: String, base: Set<String>, choose: Bool)?
    private var library: Library { model.library }
    private var busy: Bool { model.saver.running != nil }

    var body: some View {
        let chosen = model.selected.count
        Group {
            if !library.canRead {
                let denied = library.access == .denied || library.access == .restricted
                Notice(title: "Cho app xem thư viện ảnh", detail: "App sẽ tìm mọi ảnh có khung để bạn xóa một lượt. Việc tìm chạy ngay trên máy, ảnh không gửi đi đâu cả.", action: denied ? "Mở Cài đặt" : "Cho phép xem ảnh") {
                    if denied { openSettings() } else { Task { await library.ask() } }
                }
            } else if library.framed.isEmpty {
                if library.scanned, library.progress == nil {
                    Notice(title: library.access == .limited ? "Chưa thấy ảnh nào có khung" : "Không còn ảnh nào có khung", detail: "Nếu app bỏ sót tấm nào, bạn chọn tay tấm đó.", action: "Chọn ảnh", clean: true, more: banners) { photos = true }
                } else {
                    VStack(spacing: 28) { Searching(running: true); status(.center) }.padding(24).frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else { grid }
        }
        .background(Color.paper)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if chosen > 0 || busy {
                BigButton(busy ? "Xem tiến độ" : "Xóa khung \(chosen.pretty) ảnh") {
                    if busy { withAnimation(.settle) { model.saver.hidden = false } } else { model.cleanSelected() }
                }
                .frame(maxWidth: 520).padding(.horizontal, 20).padding(.top, 26).padding(.bottom, 10)
                .frame(maxWidth: .infinity)
                .background { LinearGradient(stops: [.init(color: .paper.opacity(0), location: 0), .init(color: .paper, location: 0.42)], startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.settle, value: chosen > 0)
        .navigationTitle("Ảnh có khung").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !library.framed.isEmpty {
                let all = chosen == library.framed.count
                Button(all ? "Bỏ chọn hết" : "Chọn hết") { withAnimation(.snappy) { model.skipped = all ? Set(library.framed.map(\.id)) : [] } }
            }
        }
        .sensoryFeedback(.selection, trigger: model.skipped)
        .pickers(model, photos: $photos)
        .onAppear { library.scanIfAllowed(busy: busy) }
        .background { if limited { LimitedPicker(shown: $limited) { library.scan() } } }
    }

    private func status(_ side: HorizontalAlignment) -> some View {
        VStack(alignment: side, spacing: 10) {
            let p = library.progress
            let text = p.map { "Đã xem \($0.done.pretty) trên \($0.total.pretty) ảnh, thấy \(library.framed.count.pretty) ảnh có khung" } ?? (library.framed.isEmpty ? "Đang tìm ảnh có khung" : "Phần tô màu sẽ bị cắt. Bấm hoặc vuốt ngang qua ảnh để bỏ chọn.")
            Text(text).font(.subheadline).foregroundStyle(Color.soft).monospacedDigit().rolling(text)
            if let p { WaveProgress(value: Double(p.done) / Double(p.total)).transition(.opacity) }
        }
        .frame(maxWidth: .infinity, alignment: Alignment(horizontal: side, vertical: .center)).animation(.settle, value: library.progress == nil)
    }

    private var banners: AnyView {
        AnyView(VStack(spacing: 8) {
            if library.access == .limited { banner("App mới chỉ xem được các ảnh bạn chọn. Bấm để chọn thêm.") { limited = true } }
            if !library.spare.isEmpty, !busy { banner("\(library.spare.count.pretty) ảnh gốc đã có bản sạch. Bấm để chuyển vào mục Đã xóa gần đây.") { model.trash(Array(library.spare)) } }
        })
    }

    private func banner(_ text: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text).font(.subheadline).foregroundStyle(Color.onClayTint).multilineTextAlignment(.leading)
                .padding(.horizontal, 16).padding(.vertical, 13).frame(maxWidth: .infinity, alignment: .leading).background(Color.clayTint, in: .rect(cornerRadius: 18))
        }.buttonStyle(.press(0.98)).transition(.opacity)
    }

    private var grid: some View {
        GeometryReader { box in
            let count = max(2, max(3, Int(box.size.width / 150)) - zoom), gap: CGFloat = 8, columns = self.columns(count)
            let width = (box.size.width - 32 - gap * CGFloat(count - 1)) / CGFloat(count)
            ScrollView {
                VStack(spacing: 12) {
                    status(.leading).padding(.horizontal, 8)
                    banners
                    HStack(alignment: .top, spacing: gap) {
                        ForEach(Array(columns.enumerated()), id: \.offset) { c, column in
                            LazyVStack(spacing: gap) {
                                ForEach(Array(column.enumerated()), id: \.element.id) { row, photo in
                                    Tile(photo: photo, on: !model.skipped.contains(photo.id), width: width) {
                                        withAnimation(.snappy) { if model.skipped.remove(photo.id) == nil { model.skipped.insert(photo.id) } }
                                    } open: { model.add([.asset(photo.id)]) }
                                    .matchedTransitionSource(id: photo.id, in: space) { $0.clipShape(.rect(cornerRadius: 14)) }
                                    // Lưới ảnh rơi vào lần lượt lúc mới mở; cuộn xuống sau đó thì không diễn lại.
                                    .modifier(Entrance(order: entered ? nil : row * count + c))
                                    .transition(.scale(0.7).combined(with: .opacity))
                                }
                            }.frame(width: width)
                        }
                    }
                    .contentShape(.rect)
                    .gesture(Sweep { step, at in sweep(step, hit(at, columns, width, gap)) })
                }
                .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 24)
                .animation(.settle, value: library.framed)
            }
            .refreshable { await library.rescan() }
            .simultaneousGesture(MagnifyGesture()
                .onChanged { pinch in
                    let k = pinch.magnification / pinched, next = min(1, max(-1, zoom + (k > 1.28 ? 1 : k < 0.78 ? -1 : 0)))
                    if k > 1.28 || k < 0.78 { pinched = pinch.magnification }
                    if next != zoom { withAnimation(.settle) { zoom = next } }
                }
                .onEnded { _ in pinched = 1 })
            .sensoryFeedback(.impact(weight: .light), trigger: zoom)
        }
        .task { try? await Task.sleep(for: .seconds(0.9)); entered = true }
    }

    /// Ảnh nằm dưới ngón tay, tính theo đúng cách xếp cột.
    private func hit(_ p: CGPoint, _ columns: [[Framed]], _ width: CGFloat, _ gap: CGFloat) -> String? {
        let c = Int(max(0, p.x) / (width + gap))
        guard columns.indices.contains(c) else { return nil }
        var y: CGFloat = 0
        for photo in columns[c] {
            y += width / photo.ratio + gap
            if p.y < y { return photo.id }
        }
        return nil
    }

    /// Chọn hoặc bỏ chọn cả dải từ ảnh đầu tới ảnh dưới ngón tay; vuốt lùi lại thì phần thừa trở về như cũ.
    private func sweep(_ step: Sweep.Step, _ id: String?) {
        switch step {
        case .began: sweeping = id.map { (from: $0, base: model.skipped, choose: model.skipped.contains($0)) }
        case .moved:
            guard let s = sweeping, let id, let a = library.framed.firstIndex(where: { $0.id == s.from }), let b = library.framed.firstIndex(where: { $0.id == id }) else { return }
            let range = Set(library.framed[min(a, b)...max(a, b)].map(\.id)), next = s.choose ? s.base.subtracting(range) : s.base.union(range)
            if next != model.skipped { withAnimation(.snappy) { model.skipped = next } }
        case .ended: sweeping = nil
        }
    }

    /// Xếp ảnh vào cột đang thấp nhất để các cột dài bằng nhau.
    private func columns(_ count: Int) -> [[Framed]] {
        var all = [[Framed]](repeating: [], count: count), heights = [CGFloat](repeating: 0, count: count)
        for photo in library.framed {
            let i = heights.indices.min { heights[$0] < heights[$1] }!
            all[i].append(photo)
            heights[i] += 1 / photo.ratio + 0.07
        }
        return all
    }

    private struct Entrance: ViewModifier {
        let order: Int?
        @State private var shown: Bool
        init(order: Int?) { self.order = order; _shown = State(initialValue: order == nil) }
        func body(content: Content) -> some View {
            content.opacity(shown ? 1 : 0).offset(y: shown ? 0 : 30)
                .onAppear { if !shown { withAnimation(.spring(duration: 0.55, bounce: 0.18).delay(Double(min(order ?? 0, 14)) * 0.035)) { shown = true } } }
        }
    }
}

/// Vuốt ngang qua lưới như trong app Ảnh. Vuốt dọc thì nhường cho cuộn, vuốt từ mép trái thì nhường cho quay lại.
/// Đã bắt đầu rồi thì đi hướng nào cũng được; tới gần mép trên hoặc dưới thì lưới tự cuộn.
private struct Sweep: UIGestureRecognizerRepresentable {
    enum Step { case began, moved, ended }
    let step: (Step, CGPoint) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Hand { Hand() }
    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.delegate = context.coordinator
        return pan
    }
    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let at = context.converter.localLocation
        switch pan.state {
        case .began:
            let moved = pan.translation(in: nil)
            step(.began, CGPoint(x: at.x - moved.x, y: at.y - moved.y))
            step(.moved, at)
        case .changed:
            step(.moved, at)
            context.coordinator.scroll(pan, at, step)
        default:
            context.coordinator.stop()
            step(.ended, at)
        }
    }

    @MainActor final class Hand: NSObject, UIGestureRecognizerDelegate {
        private var drift: Task<Void, Never>?
        func stop() { drift?.cancel(); drift = nil }

        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return false }
            let v = pan.velocity(in: nil)
            return abs(v.x) > abs(v.y) * 1.4 && pan.location(in: nil).x - pan.translation(in: nil).x > 28
        }
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { other is UIPanGestureRecognizer }

        func scroll(_ pan: UIPanGestureRecognizer, _ at: CGPoint, _ step: @escaping (Step, CGPoint) -> Void) {
            stop()
            var view = pan.view
            while let v = view, !(v is UIScrollView) { view = v.superview }
            guard let list = view as? UIScrollView, let room = list.window?.bounds.height else { return }
            let y = pan.location(in: nil).y, speed = y < 150 ? (y - 150) / 8 : y > room - 170 ? (y - room + 170) / 8 : 0
            if speed == 0 { return }
            drift = Task {
                var moved: CGFloat = 0
                while !Task.isCancelled {
                    let top = -list.adjustedContentInset.top, bottom = max(top, list.contentSize.height + list.adjustedContentInset.bottom - list.bounds.height)
                    let next = min(bottom, max(top, list.contentOffset.y + speed)), d = next - list.contentOffset.y
                    if d == 0 { return }
                    moved += d
                    list.contentOffset.y = next
                    step(.moved, CGPoint(x: at.x, y: at.y + moved))
                    try? await Task.sleep(for: .milliseconds(16))
                }
            }
        }
    }
}

/// Ảnh trong lưới: phần khung sẽ cắt được tô màu.
private struct Tile: View {
    let photo: Framed
    let on: Bool
    let width: CGFloat
    let toggle: () -> Void
    let open: () -> Void

    var body: some View {
        Button(action: toggle) {
            Thumb(id: photo.id, side: 150)
                .overlay { shade.opacity(on ? 1 : 0) }
                .opacity(on ? 1 : 0.42)
                .frame(width: width, height: width / photo.ratio)
                .background(Color.tray).clipShape(.rect(cornerRadius: 14))
                .overlay(alignment: .topTrailing) {
                    Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(.white).scaleEffect(on ? 1 : 0.1).opacity(on ? 1 : 0)
                        .frame(width: 25, height: 25).background(on ? Color.clay : .black.opacity(0.28), in: .circle).overlay { Circle().stroke(.white, lineWidth: 1.5) }.padding(7)
                }
        }
        .buttonStyle(.press(0.95))
        .accessibilityLabel("Ảnh có khung").accessibilityAddTraits(on ? .isSelected : []).accessibilityAction(named: "Xem và chỉnh", open)
        .overlay(alignment: .topLeading) {
            Button(action: open) {
                Image(systemName: "arrow.up.left.and.arrow.down.right").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 25, height: 25).background(.black.opacity(0.42), in: .circle).frame(width: 44, height: 44).contentShape(.rect)
            }.buttonStyle(.press(0.85)).accessibilityLabel("Xem và chỉnh ảnh này")
        }
        .contextMenu {
            Button("Xem và chỉnh", systemImage: "crop", action: open)
            Button(on ? "Bỏ chọn" : "Chọn", systemImage: on ? "circle" : "checkmark.circle", action: toggle)
        } preview: {
            // Nhấn giữ: xem ảnh lớn cùng phần sẽ cắt mà không rời lưới.
            let w = min(340, 460 * photo.ratio)
            Thumb(id: photo.id, side: 460).overlay { shade }.frame(width: w, height: w / photo.ratio)
        }
    }

    private var shade: some View { Shade(insets: photo.insets, width: photo.width, height: photo.height).fill(Color.clay.opacity(0.62), style: .init(eoFill: true)) }

    private struct Shade: Shape {
        let insets: Insets, width: Int, height: Int
        func path(in r: CGRect) -> Path {
            let kx = r.width / CGFloat(width), ky = r.height / CGFloat(height)
            var p = Path(r)
            p.addRect(CGRect(x: CGFloat(insets.left) * kx, y: CGFloat(insets.top) * ky, width: r.width - CGFloat(insets.left + insets.right) * kx, height: r.height - CGFloat(insets.top + insets.bottom) * ky))
            return p
        }
    }
}

/// Màn hình trống: nói rõ chuyện gì đang diễn ra và bấm gì tiếp.
private struct Notice: View {
    let title: String
    let detail: String
    let action: String
    var clean = false
    var more = AnyView(EmptyView())
    let run: () -> Void
    var body: some View {
        GeometryReader { box in
            ScrollView {
                VStack(spacing: 14) {
                    more
                    Spacer(minLength: 12)
                    Searching(running: false, clean: clean).appear(0).padding(.bottom, 14)
                    Text(title).font(.serif(.title)).foregroundStyle(Color.ink).appear(1)
                    Text(detail).foregroundStyle(Color.soft).lineSpacing(2).frame(maxWidth: 420).appear(2)
                    BigButton(action, fill: false, action: run).padding(.top, 10).appear(3)
                    Spacer(minLength: 12)
                }
                .multilineTextAlignment(.center).padding(.horizontal, 24).padding(.vertical, 8).frame(maxWidth: .infinity, minHeight: box.size.height)
            }.scrollBounceBehavior(.basedOnSize)
        }
    }
}

/// Bảng của hệ thống để cho app xem thêm ảnh khi người dùng chỉ cho xem một phần thư viện.
private struct LimitedPicker: UIViewControllerRepresentable {
    @Binding var shown: Bool
    let done: () -> Void
    func makeUIViewController(context: Context) -> UIViewController { UIViewController() }
    func updateUIViewController(_ host: UIViewController, context: Context) {
        guard shown else { return }
        DispatchQueue.main.async {
            guard shown else { return }
            shown = false
            PHPhotoLibrary.shared().presentLimitedLibraryPicker(from: host.view.window?.rootViewController ?? host) { _ in DispatchQueue.main.async(execute: done) }
        }
    }
}
