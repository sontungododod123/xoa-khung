import SwiftUI

struct SettingsView: View {
    @Bindable var model: AppModel
    @Namespace private var space

    var body: some View {
        Form {
            Group {
                Section("Ảnh lưu ra") {
                    choice(.auto, "Tự động", "Giữ nguyên dữ liệu JPEG khi có thể, còn lại lưu PNG. Không mất chất lượng.")
                    choice(.png, "Luôn PNG", "Giữ đủ từng điểm ảnh, tệp nặng hơn.")
                    choice(.jpeg, "Luôn JPEG", "Tệp nhẹ. Ảnh nào không cắt nguyên gốc được thì nén lại một lần ở mức nét nhất.")
                }
                Section("Riêng tư") {
                    Toggle(isOn: $model.stripMetadata) { labels("Xóa thông tin ẩn trong ảnh", "Bỏ vị trí chụp, thời gian và tên máy khỏi ảnh lưu ra.") }.tint(.clay)
                }
                Section("Giao diện") { themes }
                Section {
                    Button { Task { await model.checkUpdate(force: true) } } label: { row("arrow.triangle.2.circlepath", "Kiểm tra bản mới", updateText) }
                    if case .available(let r) = model.update { Link(destination: URL(string: "\(repo)/releases/latest")!) { row("arrow.down.circle", "Tải bản \(r.name)", "Cài đè bằng Sideloadly, ảnh và cài đặt giữ nguyên.") } }
                    ShareLink(item: URL(string: "\(repo)/releases/latest")!) { row("square.and.arrow.up", "Gửi ứng dụng cho người khác", "Trang tải bản iPhone và Android") }
                    Button { withAnimation(.smooth(duration: 0.5)) { model.path = []; model.welcomed = false } } label: { row("sparkles", "Xem lại giới thiệu", "Ba trang mở đầu của ứng dụng") }
                    Button { model.path = []; model.intro = true } label: { row("scissors", "Xem lại cảnh mở app", "Vết cắt xẻ đôi màn hình") }
                    Link(destination: URL(string: repo)!) { row("chevron.left.forwardslash.chevron.right", "Trang GitHub", "Mã nguồn và mọi bản đã phát hành") }
                } header: { Text("Ứng dụng") } footer: { Text("Xóa Khung \(AppModel.version)").frame(maxWidth: .infinity).padding(.top, 12) }
            }.listRowBackground(Color.card)
        }
        .scrollContentBackground(.hidden).background(Color.paper)
        .navigationTitle("Cài đặt").navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.selection, trigger: model.output)
        .sensoryFeedback(.selection, trigger: model.theme)
    }

    private var updateText: String {
        switch model.update {
        case .checking: "Đang kiểm tra"
        case .failed: "Chưa kiểm tra được. Bấm để thử lại khi có mạng."
        case .available(let r): "Có bản \(r.name)"
        default: "Đang dùng bản mới nhất, \(AppModel.version)"
        }
    }

    private var themes: some View {
        HStack(spacing: 0) {
            ForEach(ThemeMode.allCases, id: \.self) { mode in
                let on = model.theme == mode
                Text(mode.label).font(.subheadline.weight(.medium)).foregroundStyle(on ? Color.onClayTint : Color.ink).frame(maxWidth: .infinity, minHeight: 46)
                    .background { if on { RoundedRectangle(cornerRadius: 16).fill(Color.clayTint).matchedGeometryEffect(id: "theme", in: space) } }
                    .contentShape(.rect)
                    .onTapGesture(coordinateSpace: .global) { at in
                        if on { return }
                        mode.apply(from: at)
                        withAnimation(.settle) { model.theme = mode }
                    }
                    .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            }
        }
        .listRowInsets(.init(top: 6, leading: 6, bottom: 6, trailing: 6))
    }

    private func choice(_ value: Output, _ title: String, _ detail: String) -> some View {
        let on = model.output == value
        return Button { withAnimation(.snappy) { model.output = value } } label: {
            HStack(spacing: 14) {
                labels(title, detail)
                Spacer(minLength: 0)
                Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(on ? Color.clay : Color.edge).contentTransition(.symbolEffect(.replace))
            }.contentShape(.rect)
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }

    private func labels(_ title: String, _ detail: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).foregroundStyle(Color.ink)
            Text(detail).font(.subheadline).foregroundStyle(Color.soft).multilineTextAlignment(.leading)
        }.padding(.vertical, 2)
    }

    private func row(_ icon: String, _ title: String, _ detail: String) -> some View {
        HStack(spacing: 14) { Image(systemName: icon).foregroundStyle(Color.clay).frame(width: 26); labels(title, detail) }
    }
}
