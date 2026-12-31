import QuickLook
import SwiftUI

struct HomeView: View {
    @Bindable var model: AppModel
    let space: Namespace.ID
    @State private var photos = false
    @State private var files = false
    @State private var viewing: URL?
    @State private var album: [URL] = []
    @State private var shared: Shared?
    @State private var time = Daytime.now
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.scenePhase) private var scene
    @Environment(\.dynamicTypeSize) private var letters

    var body: some View {
        GeometryReader { box in
            let short = height == .compact
            ScrollView {
                let layout = short ? AnyLayout(HStackLayout(alignment: .center, spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
                layout {
                    VStack(alignment: .leading, spacing: 6) {
                        CutIllustration(start: model.opened, time: time)
                            .frame(height: short ? 124 : min(310, max(150, box.size.height * 0.40))).frame(maxWidth: 380).frame(maxWidth: .infinity)
                            .appear(0, model.opened)
                        Text(time.greeting).font(.serif(.largeTitle)).foregroundStyle(Color.ink).appear(2, model.opened)
                        Text("Đưa ảnh có khung vào, nhận lại đúng tấm ảnh gốc bên trong.").foregroundStyle(Color.soft).lineSpacing(2).appear(3, model.opened)
                    }
                    .padding(.horizontal, 24).frame(maxWidth: 560)
                    if !short { Spacer(minLength: 20) }
                    VStack(alignment: .leading, spacing: 14) {
                        if case .available(let release) = model.update { NewVersion(release: release).transition(.scale(0.9).combined(with: .opacity)) }
                        LibraryCard(model: model).appear(4, model.opened)
                        if !model.recent.isEmpty { recent.appear(5, model.opened).transition(.opacity) }
                    }
                    .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 560)
                }
                .frame(maxWidth: .infinity, minHeight: box.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .safeAreaInset(edge: .top, spacing: 0) { header }
        .safeAreaInset(edge: .bottom, spacing: 0) { composer.appear(6, model.opened) }
        .background(Color.paper)
        .toolbar(.hidden, for: .navigationBar)
        .pickers(model, photos: $photos, files: $files)
        .quickLookPreview($viewing, in: album)
        .sheet(item: $shared) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]).ignoresSafeArea() }
        .onChange(of: scene) { if scene == .active { time = .now } }
    }

    private var header: some View {
        HStack {
            Text("Xóa Khung").font(.serif(.title2)).foregroundStyle(Color.ink)
            Spacer()
            Button { model.path.append(.settings) } label: {
                Image(systemName: "gearshape").font(.system(size: 19, weight: .medium)).foregroundStyle(Color.ink).frame(width: 44, height: 44).glass(.circle).contentShape(.circle)
            }
            .buttonStyle(.press(0.9)).accessibilityLabel("Cài đặt")
        }
        .padding(.leading, 24).padding(.trailing, 16).padding(.top, 4).padding(.bottom, 6)
        .appear(1, model.opened)
    }

    /// Mở ảnh vừa bấm; vuốt ngang để xem các ảnh đã lưu còn lại.
    private func view(_ id: String) async {
        let ids = model.recent
        album = await PhotoLibrary.export(ids)
        if album.count != ids.count { album = await PhotoLibrary.export([id]) } // có ảnh không chép ra được thì chỉ mở đúng tấm này
        viewing = album.count == ids.count ? ids.firstIndex(of: id).map { album[$0] } : album.first
    }

    private var recent: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Đã lưu gần đây").font(.footnote.weight(.medium)).foregroundStyle(Color.soft).padding(.leading, 8)
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(model.recent, id: \.self) { id in
                        Button { Task { await view(id) } } label: {
                            Thumb(id: id, side: 100).frame(width: 68, height: 68).clipShape(.rect(cornerRadius: 14))
                        }
                        .buttonStyle(.press(0.92)).accessibilityLabel("Mở ảnh đã lưu")
                        .contextMenu {
                            Button("Xem", systemImage: "eye") { Task { await view(id) } }
                            Button("Chia sẻ", systemImage: "square.and.arrow.up") { Task { shared = Shared(urls: await PhotoLibrary.export([id])) } }
                        } preview: { Thumb(id: id, side: 320).frame(width: 320, height: 320) }
                        .scrollTransition { view, at in view.scaleEffect(1 - abs(at.value) * 0.2).opacity(1 - abs(at.value) * 0.6) }
                    }
                }.padding(.horizontal, 8)
            }.scrollIndicators(.hidden).padding(.horizontal, -8)
        }
    }

    /// Khung chọn ảnh ở đáy màn hình: vùng chạm chính của cả ứng dụng.
    private var composer: some View {
        // Xoay ngang thì gộp thành một hàng, không thì che mất nửa trang chủ.
        let short = height == .compact, title = Text("Chọn ảnh cần xóa khung").foregroundStyle(Color.soft)
        return VStack(alignment: .leading, spacing: 16) {
            if !short { title }
            HStack(spacing: 8) {
                if short { title.padding(.trailing, 8) }
                chip("Thư viện", "photo.on.rectangle") { photos = true }
                chip("Tệp", "folder") { files = true }
                Spacer()
                Image(systemName: "plus").font(.system(size: 20, weight: .semibold)).foregroundStyle(Color.onClay)
                    .symbolEffect(.bounce, value: photos).frame(width: 48, height: 48).background(Color.clay, in: .circle)
            }
        }
        .padding(.leading, 20).padding(.trailing, 12).padding(.top, short ? 10 : 18).padding(.bottom, short ? 10 : 12)
        .overlay { RoundedRectangle(cornerRadius: 30).stroke(Color.line, lineWidth: 1).allowsHitTesting(false) }
        .glass(.rect(cornerRadius: 30), interactive: true)
        .contentShape(.rect(cornerRadius: 30))
        .onTapGesture { photos = true }
        .matchedTransitionSource(id: "pick", in: space) { $0.clipShape(.rect(cornerRadius: 30)) }
        .pull(.top, stays: true) { photos = true } // vuốt khung lên cũng mở thư viện
        .frame(maxWidth: 560).padding(.horizontal, 14).padding(.top, 6).padding(.bottom, 8)
        .accessibilityElement(children: .contain)
    }

    private func chip(_ label: String, _ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            // Chữ cỡ lớn thì bỏ biểu tượng để tên nút không bị cụt.
            Group { if letters.isAccessibilitySize { Text(label) } else { Label(label, systemImage: icon) } }.font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.6).foregroundStyle(Color.ink).padding(.horizontal, 14).frame(minHeight: 44).background(Color.tray, in: .capsule)
        }.buttonStyle(.press(0.94))
    }
}

/// iPhone không cho app tự cài đè, nên báo bằng một thẻ bấm được chứ không chặn việc đang làm.
private struct NewVersion: View {
    let release: Release
    var body: some View {
        Link(destination: URL(string: "\(repo)/releases/latest")!) {
            HStack(spacing: 14) {
                Image(systemName: "arrow.down.circle.fill").font(.title2).foregroundStyle(Color.clay)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Có bản \(release.name)").font(.headline).foregroundStyle(Color.onClayTint)
                    Text(release.notes).font(.subheadline).foregroundStyle(Color.onClayTint.opacity(0.85)).lineLimit(2).multilineTextAlignment(.leading)
                }
                Spacer(minLength: 0)
            }.padding(14).background(Color.clayTint, in: .rect(cornerRadius: 22))
        }.buttonStyle(.press(0.98)).accessibilityHint("Mở trang tải bản mới")
    }
}

/// Lối vào tính năng quét ở trang chủ; cũng là chỗ xem lại việc đang chạy nền.
struct LibraryCard: View {
    let model: AppModel
    private var library: Library { model.library }
    private var running: Saver.Running? { model.saver.hidden ? model.saver.running : nil }
    private var done: Saver.Done? { model.saver.hidden ? model.saver.done : nil }

    private var text: (title: String, detail: String) {
        if let running { return ("Đang xóa khung \(running.done.pretty) trên \(running.total.pretty)", remaining(running).map { $0.prefix(1).uppercased() + $0.dropFirst() } ?? "Bấm để xem tiến độ") }
        if let done { return ("Đã xóa khung \(done.saved.count.pretty) ảnh", "Bấm để xem kết quả") }
        let find = "Tìm ảnh có khung trong máy", all = "Quét cả thư viện rồi xóa một lượt"
        if !library.canRead { return (find, all) }
        if let p = library.progress, p.total > 20 { return ("Đang tìm ảnh có khung", "Đã xem \(p.done.pretty) trên \(p.total.pretty) ảnh") }
        if !library.framed.isEmpty { return ("Có \(library.framed.count.pretty) ảnh còn khung", "Xem lại rồi xóa một lượt") }
        if library.access == .limited { return (find, "Mới xem được các ảnh bạn chọn") }
        return (find, library.scanned ? "Không còn ảnh nào có khung" : all)
    }
    private var share: Double? {
        if let running { return Double(running.done) / Double(running.total) }
        if let p = library.progress, p.total > 20 { return Double(p.done) / Double(p.total) }
        return nil
    }

    var body: some View {
        Button {
            if model.saver.hidden, model.saver.state != nil { withAnimation(.settle) { model.saver.hidden = false } } else { model.path.append(.scan) }
        } label: {
            VStack(spacing: 12) {
                HStack(spacing: 14) {
                    if !library.framed.isEmpty, running == nil, done == nil { Pile(ids: library.framed.prefix(3).map(\.id)).transition(.scale(0.5).combined(with: .opacity)) }
                    else {
                        Image(systemName: done == nil ? "photo.badge.magnifyingglass" : "checkmark").font(.system(size: 21, weight: .medium)).foregroundStyle(Color.onClayTint)
                            .contentTransition(.symbolEffect(.replace)).frame(width: 52, height: 52).background(Color.clayTint, in: .rect(cornerRadius: 15)).transition(.scale(0.5).combined(with: .opacity))
                    }
                    VStack(alignment: .leading, spacing: 3) {
                        Text(text.title).font(.headline).foregroundStyle(Color.ink).rolling(text.title)
                        Text(text.detail).font(.subheadline).foregroundStyle(Color.soft).rolling(text.detail)
                    }.multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.soft)
                }
                if let share { WaveProgress(value: share).transition(.opacity) }
            }
            .padding(14).background(Color.tray, in: .rect(cornerRadius: 24))
            .animation(.settle, value: share == nil).animation(.settle, value: library.framed.isEmpty)
        }.buttonStyle(.press(0.98))
    }

    /// Ba tấm ảnh mới nhất xếp chồng lệch nhau.
    private struct Pile: View {
        let ids: [String]
        @State private var spread = 0.0
        var body: some View {
            ZStack {
                ForEach(Array(ids.enumerated()), id: \.element) { i, id in
                    Thumb(id: id, side: 60).frame(width: 34, height: 42).clipShape(.rect(cornerRadius: 8))
                        .overlay { RoundedRectangle(cornerRadius: 8).stroke(Color.card, lineWidth: 1.5) }
                        .rotationEffect(.degrees(Double(i - 1) * 9 * spread)).offset(x: Double(i - 1) * 6 * spread)
                }
            }
            .frame(width: 52, height: 52)
            .onAppear { withAnimation(.bouncy2.delay(0.15)) { spread = 1 } }
        }
    }
}
