import SwiftUI

/// Lớp phủ khi lưu: từng ảnh rơi mất khung, rồi màn kết với ảnh vừa in và pháo giấy.
struct SaveOverlay: View {
    let model: AppModel
    @State private var shared: Shared?
    @Environment(\.verticalSizeClass) private var height
    private var saver: Saver { model.saver }

    var body: some View {
        // Màn hình dọc: thẻ nằm sát đáy, vừa tầm ngón cái.
        ZStack(alignment: height == .compact ? .center : .bottom) {
            if let state = saver.state, !saver.hidden {
                Color.black.opacity(0.45).ignoresSafeArea().transition(.opacity)
                    .onTapGesture { model.finishSaving() }.accessibilityHidden(true)
                card(state).transition(.asymmetric(insertion: moved(0.92, 260), removal: moved(0.94, 320)))
                if let d = saver.done, !d.saved.isEmpty { Confetti().ignoresSafeArea().allowsHitTesting(false) }
            }
        }
        .animation(.spring(duration: 0.45, bounce: 0.24), value: saver.hidden)
        .sensoryFeedback(.success, trigger: saver.done?.saved.count) { _, now in (now ?? 0) > 0 }
        .sheet(item: $shared) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]).ignoresSafeArea() }
    }

    private func moved(_ scale: CGFloat, _ y: CGFloat) -> AnyTransition { .scale(scale: scale).combined(with: .opacity).combined(with: .offset(y: y)) }

    private func card(_ state: Saver.State) -> some View {
        VStack(spacing: 0) {
            if height != .compact { ZStack { picture(state) }.transition(.scale(0.85).combined(with: .opacity)).padding(.bottom, 18) }
            switch state {
            case .running(let r): running(r)
            case .done(let d): done(d)
            }
        }
        .padding(28).frame(maxWidth: height == .compact ? 380 : 460)
        .background(Color.paper, in: .rect(cornerRadius: 40))
        .overlay(alignment: .top) { if close != nil { Capsule().fill(Color.edge).frame(width: 38, height: 5).padding(.top, 10).transition(.opacity).accessibilityHidden(true) } }
        .contentShape(.rect(cornerRadius: 40))
        .shadow(color: .black.opacity(0.18), radius: 30, y: 12)
        .padding(.horizontal, 10).padding(.bottom, 4)
        .pull(.bottom, close)
        .accessibilityAddTraits(.isModal).accessibilityAction(.escape) { close?() }
    }

    /// Kéo thẻ xuống: đang chạy thì thu nhỏ, xong rồi thì đóng. Chỉ vài ảnh thì xong ngay nên không cần thu nhỏ.
    private var close: (() -> Void)? {
        if let r = saver.running { return r.total > 3 ? { model.saveInBackground() } : nil }
        return saver.done == nil ? nil : { model.finishSaving() }
    }

    @ViewBuilder private func picture(_ state: Saver.State) -> some View {
        switch state {
        case .running(let r):
            if r.total > 3 { CutLoop(latest: r.latest) } else { Ring(value: (Double(r.done) + 0.4) / Double(r.total)) }
        case .done(let d):
            if d.prints.isEmpty {
                Image(systemName: d.stopped ? "pause.circle" : "exclamationmark.circle").font(.system(size: 60, weight: .light)).foregroundStyle(Color.clay)
            } else { Finale(prints: d.prints) }
        }
    }

    @ViewBuilder private func running(_ r: Saver.Running) -> some View {
        Text("Đang xóa khung").font(.serif(.title)).foregroundStyle(Color.ink)
        let text = ["\(r.done.pretty) trên \(r.total.pretty) ảnh", remaining(r)].compactMap { $0 }.joined(separator: ", ")
        Text(text).font(.subheadline).foregroundStyle(Color.soft).monospacedDigit().rolling(text).padding(.top, 8)
        if r.total > 3 {
            WaveProgress(value: Double(r.done) / Double(r.total)).padding(.vertical, 20)
            HStack(spacing: 10) {
                SideButton("Dừng", action: saver.stop)
                BigButton("Thu nhỏ", action: model.saveInBackground)
            }
            Text(saver.longBackground ? "Bạn cứ rời app, tiến độ hiện ở màn hình khóa." : "Để app mở tới khi xong. Rời app lâu thì iPhone tạm dừng, mở lại sẽ chạy tiếp.")
                .font(.footnote).foregroundStyle(Color.soft).multilineTextAlignment(.center).padding(.top, 14)
        }
    }

    @ViewBuilder private func done(_ d: Saver.Done) -> some View {
        let n = d.saved.count, originals = model.originals(d)
        Text(n > 0 ? "Đã lưu \(n.pretty) ảnh" : d.stopped ? "Đã dừng" : "Chưa lưu được ảnh nào").font(.serif(.title)).foregroundStyle(Color.ink).multilineTextAlignment(.center)
        Text(lines(d, cleared: originals.isEmpty && d.saved.contains { $0.original != nil && !$0.lossy }).joined(separator: "\n"))
            .font(.subheadline).foregroundStyle(Color.soft).lineSpacing(2).multilineTextAlignment(.center).padding(.top, 8).padding(.bottom, 22).appear(2)
        HStack(spacing: 10) {
            // Gửi quá nhiều ảnh một lúc thì bảng chia sẻ rất chậm.
            if (1...50).contains(n), PhotoLibrary.canRead { SideButton("Chia sẻ") { Task { shared = Shared(urls: await PhotoLibrary.export(d.saved.map(\.id))) } } }
            BigButton("Xong", action: model.finishSaving)
        }.appear(3)
        if !originals.isEmpty {
            Button(originals.count == 1 ? "Xóa ảnh gốc" : "Xóa \(originals.count.pretty) ảnh gốc") { model.trash(originals) }
                .font(.subheadline.weight(.medium)).foregroundStyle(Color.clay).frame(minHeight: 44).padding(.top, 6).appear(4)
        }
    }

    private func lines(_ d: Saver.Done, cleared: Bool) -> [String] {
        let n = d.saved.count, lossy = d.saved.count(where: \.lossy), packed = d.saved.count { $0.method == .jpeg }
        var out: [String] = []
        if n > 0 {
            out.append("Ảnh ở app Ảnh" + (PhotoLibrary.access == .authorized ? ", album Xóa Khung" : "") + (cleared ? "." : ", bản gốc còn nguyên."))
            out.append(packed == n ? "Ảnh được nén JPEG ở mức nét nhất."
                : packed > 0 ? "\(packed) ảnh được nén JPEG ở mức nét nhất, còn lại giữ nguyên chất lượng."
                : d.saved.contains(where: \.hdr) ? "Không nén lại, giữ đủ chất lượng và HDR." : "Không nén lại, chất lượng giữ nguyên.")
        }
        if lossy > 0 { out.append("\(lossy) ảnh mất HDR hoặc video đi kèm, bạn nên giữ bản gốc.") }
        if d.stopped { out.append("Phần còn lại chạy tiếp lúc nào cũng được.") }
        if d.failed > 0 { out.append("\(d.failed) ảnh chưa lưu được. Kiểm tra dung lượng máy rồi lưu lại.") }
        return out
    }
}

private struct Ring: View {
    let value: Double
    var body: some View {
        Circle().stroke(Color.tray, lineWidth: 5)
            .overlay { Circle().trim(from: 0, to: min(1, value)).stroke(Color.clay, style: .init(lineWidth: 5, lineCap: .round)).rotationEffect(.degrees(-90)).animation(.smooth, value: value) }
            .frame(width: 74, height: 74).accessibilityHidden(true)
    }
}

/// Ảnh vừa xử lý: khung rời ra và rơi xuống. Ảnh tới nhanh hơn hiệu ứng thì bỏ bớt, để mỗi lần cắt luôn chạy trọn vẹn.
private struct CutLoop: View {
    let latest: Snippet?
    @State private var shown: Snippet?
    @State private var free = true
    var body: some View {
        ZStack {
            if let shown {
                Film(length: 0.8) { t in Canvas { c, size in draw(c, size, shown, easeInOut(phase(t, 0.16, 0.78))) } }.id(shown.id)
            } else { RoundedRectangle(cornerRadius: 14).fill(Color.tray).padding(.horizontal, 40) }
        }
        .frame(width: 220, height: 168).accessibilityHidden(true)
        .onChange(of: latest?.id, initial: true) { next() }
        .onChange(of: free) { next() }
        .task(id: shown?.id) {
            guard shown != nil else { return }
            try? await Task.sleep(for: .seconds(0.84))
            free = true
        }
    }
    private func next() { if free, let latest, latest.id != shown?.id { shown = latest; free = false } }

    private func draw(_ c: GraphicsContext, _ size: CGSize, _ s: Snippet, _ t: CGFloat) {
        let k = min(size.width / CGFloat(s.width), size.height / CGFloat(s.height)), w = CGFloat(s.width) * k, h = CGFloat(s.height) * k
        let full = CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h)
        let keep = CGRect(x: full.minX + CGFloat(s.insets.left) * k, y: full.minY + CGFloat(s.insets.top) * k, width: w - CGFloat(s.insets.left + s.insets.right) * k, height: h - CGFloat(s.insets.top + s.insets.bottom) * k)
        let picture = c.resolve(Image(decorative: s.image, scale: 1))
        // Mờ hẳn trước khi mảnh khung rơi tới dòng chữ bên dưới.
        let gone = max(0, 1 - t * 1.5), far = 34 * t * t
        func part(_ r: CGRect, _ dx: CGFloat, _ dy: CGFloat, _ tilt: Double, _ alpha: Double) {
            if r.width < 0.5 || r.height < 0.5 || alpha <= 0 { return }
            var c = c
            c.opacity = alpha
            c.translateBy(x: r.minX + dx, y: r.minY + dy); c.rotate(by: .degrees(tilt)); c.translateBy(x: -r.minX, y: -r.minY)
            c.clip(to: Path(r)); c.draw(picture, in: full)
        }
        part(CGRect(x: full.minX, y: full.minY, width: w, height: keep.minY - full.minY), 0, -far, 0, gone)
        part(CGRect(x: full.minX, y: keep.minY, width: keep.minX - full.minX, height: keep.height), -far, 0, 0, gone)
        part(CGRect(x: keep.maxX, y: keep.minY, width: full.maxX - keep.maxX, height: keep.height), far, 0, 0, gone)
        part(CGRect(x: full.minX, y: keep.maxY, width: w, height: full.maxY - keep.maxY), 0, far * 1.3, 8 * t, gone)
        part(keep, 0, 0, 0, 1)
    }
}

/// Màn kết: ba tấm ảnh sạch rơi xuống xòe ra như ảnh vừa in, rồi dấu tích đóng lên.
private struct Finale: View {
    let prints: [CGImage]
    var body: some View {
        Film(length: 0.95) { t in
            ZStack(alignment: .bottom) {
                ZStack {
                    ForEach(Array(prints.enumerated()), id: \.offset) { i, image in
                        let lean = CGFloat(i) - CGFloat(prints.count - 1) / 2, fall = land(phase(t, CGFloat(i) * 0.11, CGFloat(i) * 0.11 + 0.38))
                        // Thẻ đi theo dáng ảnh, cùng diện tích dù ảnh ngang hay dọc.
                        let stretch = sqrt(min(1.7, max(0.62, CGFloat(image.width) / CGFloat(image.height))))
                        Color.clear.overlay { Image(decorative: image, scale: 1).resizable().scaledToFill() }
                            .clipShape(.rect(cornerRadius: 8)).padding(5).frame(width: 112 * stretch, height: 112 / stretch)
                            .background(Color.card, in: .rect(cornerRadius: 12)).compositingGroup().shadow(color: .black.opacity(0.22), radius: 6, y: 3)
                            .scaleEffect(1.25 - 0.25 * fall)
                            .rotationEffect(.degrees(lean * 11 * fall + (1 - fall) * (i % 2 == 0 ? -24 : 20)))
                            .offset(x: lean * 46 * fall, y: -(1 - fall) * 190 + lean * lean * 7)
                            .opacity(min(1, max(0, fall * 2)))
                    }
                }.frame(maxWidth: .infinity, maxHeight: .infinity)
                Canvas { c, size in
                    let stamp = land(phase(t, 0.5, 0.7))
                    if stamp <= 0 { return }
                    var c = c
                    c.opacity = min(1, stamp)
                    let at = CGPoint(x: size.width / 2, y: size.height / 2), r = 22 * mix(1.9, 1, stamp)
                    c.circle(at, r * 1.18, .paper); c.circle(at, r, .clay); c.tick(at, r, phase(t, 0.64, 0.92), .onClay)
                }.frame(width: 100, height: 100).offset(y: 26)
            }
        }
        .frame(width: 230, height: 172).accessibilityHidden(true)
    }
}

/// Pháo giấy làm từ chính những mảnh khung vừa cắt: bung lên từ giữa rồi lả tả rơi. Diễn một lần, không chặn thao tác.
private struct Confetti: View {
    private struct Bit { let side = CGFloat.random(in: -1...1), force = CGFloat.random(in: 0.55...1.3), spin = Double.random(in: -450...450), long = CGFloat.random(in: 8...21), beat = CGFloat.random(in: 0...6) }
    @State private var bits = (0..<44).map { _ in Bit() }
    @Environment(\.accessibilityReduceMotion) private var still
    var body: some View {
        if !still {
            Film(length: 2.5) { seconds in
                Canvas { c, size in
                    let t = phase(seconds, 0.35, 2.45)
                    if t <= 0 || t >= 1 { return }
                    let drag = 1 - pow(1 - t, 3)
                    for (i, b) in bits.enumerated() {
                        var c = c
                        c.opacity = min(1, (1 - t) * 3)
                        c.translateBy(x: size.width / 2 + b.side * size.width * 0.62 * drag, y: size.height * (0.56 - b.force * 0.34 * drag + 0.95 * t * t))
                        c.rotate(by: .degrees(b.spin * t)); c.scaleBy(x: 1, y: cos(t * 9 + b.beat))
                        c.fill(Path(roundedRect: CGRect(x: -b.long / 2, y: -2.5, width: b.long, height: 5), cornerRadius: 1.5), with: .color(Color.frameDots[i % 4]))
                    }
                }
            }.accessibilityHidden(true)
        }
    }
}
