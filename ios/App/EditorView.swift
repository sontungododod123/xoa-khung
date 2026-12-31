import SwiftUI

struct EditorView: View {
    @Bindable var model: AppModel
    @State private var adjusting = false
    @State private var original = false
    @State private var zoomed = false
    @State private var side = Side.bottom
    @State private var photos = false
    /// Vết cắt lúc bắt đầu chỉnh tay, để bấm Hủy thì trả lại.
    @State private var before: (insets: Insets, adjusted: Bool, steps: Int)?
    @Environment(\.verticalSizeClass) private var height

    private var index: Int { model.items.firstIndex { $0.id == model.item?.id } ?? 0 }
    private var title: String { adjusting ? "Chỉnh tay" : model.items.count > 1 ? "Ảnh \(index + 1) trên \(model.items.count)" : "Xóa khung" }

    var body: some View {
        let layout = height == .compact ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        layout {
            stage
            if let item = model.item {
                VStack(spacing: 0) {
                    Summary(item: item, output: model.output, adjusting: adjusting)
                    if adjusting, let photo = item.photo {
                        AdjustPanel(model: model, item: item, photo: photo, side: $side).transition(.opacity.combined(with: .move(edge: .bottom)))
                    } else { Filmstrip(model: model) { photos = true }.transition(.opacity) }
                    actions(item)
                }
                .frame(maxWidth: height == .compact ? 360 : 640)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.paper)
        .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let item = model.item {
                if adjusting {
                    ToolbarItem(placement: .cancellationAction) { Button("Hủy") { cancel(item) } }
                    ToolbarItemGroup(placement: .primaryAction) {
                        Button("Hoàn tác", systemImage: "arrow.uturn.backward") { withAnimation(.settle) { item.undo() } }.disabled(item.past.isEmpty)
                        Button("Làm lại", systemImage: "arrow.uturn.forward") { withAnimation(.settle) { item.redo() } }.disabled(item.future.isEmpty)
                    }
                } else if model.items.count > 1 {
                    ToolbarItem(placement: .primaryAction) { Button("Bỏ ảnh này khỏi danh sách", systemImage: "trash") { model.remove(item) } }
                }
            }
        }
        .navigationBarBackButtonHidden(adjusting)
        .onChange(of: model.current, initial: true) { original = false; zoomed = false; pickSide() }
        .onChange(of: model.item?.photo == nil) { pickSide() }
        .onChange(of: adjusting) { original = false }
        .sensoryFeedback(.selection, trigger: model.current)
        .pickers(model, photos: $photos)
    }

    private func adjust(_ item: PhotoItem) {
        before = (item.insets, item.adjusted, item.past.count)
        withAnimation(.settle) { adjusting = true }
    }

    private func cancel(_ item: PhotoItem) {
        if let before {
            item.adjusted = before.adjusted
            item.past = Array(item.past.prefix(before.steps))
            item.future = []
        }
        withAnimation(.settle) { if let before { item.insets = before.insets }; adjusting = false }
    }

    /// Chọn sẵn cạnh đang cắt nhiều nhất.
    private func pickSide() {
        guard let insets = model.item?.insets else { return }
        side = Side.allCases.max { insets[$0] < insets[$1] }.flatMap { insets[$0] > 0 ? $0 : nil } ?? .bottom
    }

    private var stage: some View {
        GeometryReader { box in
            ScrollView(.horizontal) {
                LazyHStack(spacing: 0) {
                    ForEach(model.items) { item in
                        let here = item.id == model.item?.id
                        Group {
                            if let photo = item.photo {
                                PhotoStage(model: model, item: item, photo: photo, active: here, adjusting: adjusting && here, original: original && here, side: $side, zoomed: $zoomed)
                            } else if item.failed {
                                ContentUnavailableView("Không đọc được ảnh này", systemImage: "photo.badge.exclamationmark", description: Text("Tệp có thể bị hỏng hoặc không phải ảnh."))
                            } else { Opening(source: item.source) }
                        }
                        .frame(width: box.size.width, height: box.size.height)
                    }
                }.scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging).scrollPosition(id: $model.current).scrollIndicators(.hidden)
            .scrollDisabled(adjusting || zoomed || model.items.count < 2)
        }
        .overlay(alignment: .bottom) { HoldHint(model: model, allowed: !adjusting && model.item?.revealed == true && model.item?.usable == true) }
        .clipped()
    }

    private func actions(_ item: PhotoItem) -> some View {
        let ready = model.ready.count
        return HStack(spacing: 10) {
            if !adjusting {
                SideButton("Chỉnh tay") { adjust(item) }.frame(maxWidth: 150).disabled(item.photo == nil).opacity(item.photo == nil ? 0.5 : 1)
                    .transition(.move(edge: .leading).combined(with: .opacity))
                Button { original.toggle() } label: {
                    Image(systemName: original ? "rectangle.righthalf.inset.filled" : "rectangle.lefthalf.inset.filled").font(.system(size: 19, weight: .medium)).contentTransition(.symbolEffect(.replace))
                        .foregroundStyle(original ? Color.onClayTint : Color.ink).frame(width: 54, height: 54)
                        .background(original ? Color.clayTint : .clear, in: .circle).overlay { Circle().stroke(original ? .clear : Color.edge) }.contentShape(.circle)
                }
                .buttonStyle(.press(0.92)).disabled(!item.usable).opacity(item.usable ? 1 : 0.5).sensoryFeedback(.selection, trigger: original)
                .accessibilityLabel(original ? "Xem ảnh đã xóa khung" : "Xem ảnh gốc").transition(.scale(0.6).combined(with: .opacity))
            }
            BigButton(adjusting ? "Xong" : ready > 1 ? "Lưu \(ready) ảnh" : "Lưu ảnh") { if adjusting { withAnimation(.settle) { adjusting = false } } else { model.save() } }
                .disabled(!adjusting && (ready == 0 || model.items.contains { $0.photo == nil && !$0.failed }))
        }
        .padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 10)
    }
}

/// Nói rõ sẽ cắt gì và ảnh lưu ra thế nào.
private struct Summary: View {
    let item: PhotoItem
    let output: Output
    let adjusting: Bool

    private var text: (String, String) {
        guard let photo = item.photo else { return item.failed ? ("Không đọc được ảnh", "Bỏ ảnh này rồi chọn ảnh khác.") : ("Đang tìm khung", "Chờ một chút.") }
        let i = item.insets, sides = Side.allCases.filter { i[$0] > 0 }
        if sides.isEmpty { return ("Chưa thấy khung trong ảnh này", adjusting ? "Kéo một cạnh trên ảnh vào tới mép khung." : "Bấm Chỉnh tay để tự chọn phần cần cắt.") }
        let title = sides.count == 4 ? "Cắt khung cả bốn phía" : "Cắt " + sides.reversed().map { "\(i[$0]) px phía \($0.label.lowercased())" }.joined(separator: ", ")
        let plan = photo.plan(i, output), (w, h) = photo.size(of: plan), own = i == photo.detected
        var detail = own && !photo.sure ? "App đoán chỗ này, bạn xem kỹ vết cắt trước khi lưu. " : own && photo.corner > 0 ? "Đã cắt sâu thêm \(photo.corner) px để bỏ góc bo tròn. " : ""
        detail += "Ảnh lưu ra \(w) × \(h). "
        switch plan.method {
        case .untouched: detail += (plan.hdr ? "Giữ nguyên dữ liệu gốc và HDR" : "Giữ nguyên dữ liệu JPEG gốc") + (plan.trimmed > 0 ? ", cắt sát thêm \(plan.trimmed) px để khỏi nén lại." : ", không nén lại.")
        case .png: detail += "Lưu PNG, giữ đủ từng điểm ảnh."
        case .jpeg: detail += "Lưu JPEG ở mức nét nhất."
        }
        return (title, detail)
    }

    var body: some View {
        let (title, detail) = text
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.headline).foregroundStyle(Color.ink).rolling(title)
            Text(detail).font(.subheadline).foregroundStyle(Color.soft).lineSpacing(1).rolling(detail)
        }
        .monospacedDigit().fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 24).padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
}

private struct AdjustPanel: View {
    let model: AppModel
    let item: PhotoItem
    let photo: Photo
    @Binding var side: Side
    @Namespace private var space
    private static let order: [Side] = [.top, .bottom, .left, .right]

    private func nudge(_ by: Int) {
        let value = photo.clamp(item.insets, side, item.insets[side] + by)
        if value == item.insets[side] { return }
        item.mark(joining: true)
        withAnimation(.snappy(duration: 0.2)) { model.adjust(item, item.insets.with(side, value)) }
    }

    var body: some View {
        VStack(spacing: 4) {
            HStack(spacing: 6) {
                step("minus", "Bớt 1 pixel phía \(side.label.lowercased())", -1)
                HStack(spacing: 0) {
                    ForEach(Self.order, id: \.self) { s in
                        let on = s == side
                        Button { withAnimation(.settle) { side = s } } label: {
                            VStack(spacing: 1) {
                                Text(s.label).font(.footnote)
                                Text("\(item.insets[s])").font(.subheadline.weight(.semibold)).monospacedDigit().rolling("\(item.insets[s])")
                            }
                            .foregroundStyle(on ? Color.onClayTint : Color.soft).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity, minHeight: 52).contentShape(.rect)
                            .background { if on { RoundedRectangle(cornerRadius: 15).fill(Color.clayTint).matchedGeometryEffect(id: "side", in: space) } }
                        }
                        .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                        .accessibilityAdjustableAction { side = s; nudge($0 == .increment ? 1 : -1) }
                    }
                }
                step("plus", "Thêm 1 pixel phía \(side.label.lowercased())", 1)
            }
            HStack(spacing: 20) {
                Button("Tự tìm lại") { item.mark(); withAnimation(.settle) { model.adjust(item, photo.detected) } }.disabled(item.insets == photo.detected)
                let same = model.sameSize(item).count
                if same > 0 { Button("Áp dụng cho \(same) ảnh cùng cỡ") { model.applyToSameSize(item) } }
            }.font(.subheadline.weight(.medium)).frame(minHeight: 44)
        }
        .padding(.horizontal, 16)
        .sensoryFeedback(.selection, trigger: side)
    }

    /// Nhấn giữ thì chạy liên tục.
    private func step(_ icon: String, _ label: String, _ by: Int) -> some View {
        Button { nudge(by) } label: { Image(systemName: icon).font(.system(size: 17, weight: .semibold)).foregroundStyle(Color.ink).frame(width: 48, height: 48).background(Color.tray, in: .circle) }
            .buttonStyle(.press(0.9)).buttonRepeatBehavior(.enabled).accessibilityLabel(label)
    }
}

private struct Filmstrip: View {
    let model: AppModel
    let addMore: () -> Void
    var body: some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(Array(model.items.enumerated()), id: \.element.id) { i, item in
                        let on = item.id == model.item?.id
                        Button { withAnimation(.smooth(duration: 0.35)) { model.current = item.id } } label: {
                            Group {
                                if let photo = item.photo { Color.tray.overlay { Image(decorative: photo.thumbnail, scale: 1).resizable().scaledToFill() }.clipped() }
                                else if let id = item.source.assetID, PhotoLibrary.canRead { Thumb(id: id, side: 60) }
                                else { Color.tray.overlay { if !item.failed { ProgressView() } } }
                            }
                            .frame(width: 46, height: 46).clipShape(.rect(cornerRadius: 10))
                            .overlay(alignment: .topTrailing) { if item.failed || item.photo != nil && item.insets.isEmpty { Circle().fill(Color.alert).frame(width: 9, height: 9).padding(3) } }
                            .padding(4).overlay { RoundedRectangle(cornerRadius: 14).stroke(Color.clay, lineWidth: on ? 2 : 0) }
                            .scaleEffect(on ? 1 : 0.88).animation(.bouncy2, value: on)
                        }
                        .buttonStyle(.press(0.92)).accessibilityLabel("Ảnh \(i + 1)").accessibilityAddTraits(on ? .isSelected : []).id(item.id)
                        .contextMenu { if model.items.count > 1 { Button("Bỏ khỏi danh sách", systemImage: "trash", role: .destructive) { model.remove(item) } } }
                        .transition(.scale(0.5).combined(with: .opacity))
                    }
                    if model.items.count < maxPhotos {
                        Button(action: addMore) { Image(systemName: "plus").font(.system(size: 17, weight: .medium)).foregroundStyle(Color.soft).frame(width: 46, height: 46).background(Color.tray, in: .rect(cornerRadius: 10)) }
                            .buttonStyle(.press(0.9)).accessibilityLabel("Thêm ảnh")
                    }
                }.padding(.horizontal, 24).padding(.vertical, 6)
            }
            .scrollIndicators(.hidden)
            .onChange(of: model.current) { if let id = model.current { withAnimation(.smooth) { reader.scrollTo(id, anchor: .center) } } }
        }
    }
}

/// Trong lúc đọc ảnh gốc: hiện ngay ảnh nhỏ ở đúng chỗ, một vệt sáng lướt qua lại.
private struct Opening: View {
    let source: PhotoSource
    @State private var image: UIImage?
    @Environment(\.accessibilityReduceMotion) private var still
    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().scaledToFit().overlay {
                    TimelineView(.animation(paused: still)) { time in
                        let at = time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.4) / 1.4 * 1.8 - 0.4
                        LinearGradient(stops: [.init(color: .white.opacity(0), location: at - 0.28), .init(color: .white.opacity(still ? 0 : 0.34), location: at), .init(color: .white.opacity(0), location: at + 0.28)], startPoint: .top, endPoint: .bottom)
                    }
                }.padding(14)
            } else { ProgressView().controlSize(.large) }
        }
        .accessibilityElement().accessibilityLabel("Đang mở ảnh")
        .task {
            guard let id = source.assetID else { return }
            for await next in PhotoLibrary.thumbnails(id, 700) { image = next }
        }
    }
}

/// Mẹo chỉ hiện đúng một lần, sau khi người dùng thấy ảnh đầu tiên được cắt.
private struct HoldHint: View {
    let model: AppModel
    let allowed: Bool
    @State private var shown = false
    var body: some View {
        Group {
            if shown {
                Label("Nhấn giữ ảnh để so với bản gốc", systemImage: "hand.tap").font(.subheadline.weight(.medium)).foregroundStyle(Color.ink)
                    .padding(.horizontal, 18).padding(.vertical, 11).glass(.capsule).padding(18).transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .allowsHitTesting(false)
        .task(id: allowed) {
            guard allowed, !model.hinted else { withAnimation(.settle) { shown = false }; return }
            try? await Task.sleep(for: .seconds(1.1))
            if Task.isCancelled { return }
            withAnimation(.bouncy2) { shown = true }
            model.hinted = true
            try? await Task.sleep(for: .seconds(5))
            withAnimation(.settle) { shown = false }
        }
    }
}
