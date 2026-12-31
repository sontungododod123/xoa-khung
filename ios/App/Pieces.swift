import PhotosUI
import SwiftUI

extension Int { var pretty: String { formatted(.number.locale(Locale(identifier: "vi"))) } }

/// Ảnh nhỏ lấy từ thư viện, lấp đầy khung chứa.
struct Thumb: View {
    let id: String
    var side: CGFloat = 120
    @State private var image: UIImage?
    @Environment(\.displayScale) private var scale
    var body: some View {
        Color.tray
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill().transition(.opacity) } }
            .clipped().contentShape(.rect)
            .task(id: id) {
                for await next in PhotoLibrary.thumbnails(id, side * scale) {
                    if image == nil { withAnimation(.easeOut(duration: 0.28)) { image = next } } else { image = next }
                }
            }
    }
}

/// Thông báo ngắn thả xuống từ mép trên, chỗ camera của iPhone.
struct ToastBar: View {
    @Bindable var model: AppModel
    var body: some View {
        VStack {
            if let toast = model.toast {
                HStack(spacing: 14) {
                    Text(toast.text).font(.subheadline).foregroundStyle(Color.ink).fixedSize(horizontal: false, vertical: true)
                    if let action = toast.action {
                        Button(action) { model.toast = nil; toast.run() }.font(.subheadline.bold()).foregroundStyle(Color.clay).frame(minHeight: 32)
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 12)
                .glass(.rect(cornerRadius: 24))
                .padding(.horizontal, 20)
                .onTapGesture { model.toast = nil }
                .pull(.top) { model.toast = nil }
                .transition(.move(edge: .top).combined(with: .opacity).combined(with: .scale(scale: 0.8, anchor: .top)))
                .id(toast.id)
                .task {
                    AccessibilityNotification.Announcement(toast.text).post()
                    try? await Task.sleep(for: .seconds(toast.action == nil ? 3.6 : 6.5))
                    if !Task.isCancelled, model.toast == toast { model.toast = nil }
                }
            }
            Spacer()
        }
        .padding(.top, 6)
        .animation(.bouncy2, value: model.toast)
    }
}

/// Bảng chia sẻ của hệ thống.
struct ShareSheet: UIViewControllerRepresentable {
    let urls: [URL]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: urls, applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
struct Shared: Identifiable { let id = UUID(); let urls: [URL] }

/// Hai lối lấy ảnh dùng chung cho trang chủ, màn quét và trình chỉnh.
struct Pickers: ViewModifier {
    let model: AppModel
    @Binding var photos: Bool
    @Binding var files: Bool
    @State private var picked: [PhotosPickerItem] = []
    func body(content: Content) -> some View {
        content
            // .current: lấy đúng tệp gốc, không để hệ thống chuyển HEIC sang JPEG.
            .photosPicker(isPresented: $photos, selection: $picked, maxSelectionCount: maxPhotos, selectionBehavior: .ordered, matching: .images, preferredItemEncoding: .current, photoLibrary: .shared())
            .onChange(of: picked) {
                if picked.isEmpty { return }
                model.add(picked.map(PhotoSource.picked))
                picked = []
            }
            .fileImporter(isPresented: $files, allowedContentTypes: [.image], allowsMultipleSelection: true) { result in
                if case .success(let urls) = result { model.add(urls.map(PhotoSource.file)) }
            }
    }
}
extension View {
    func pickers(_ model: AppModel, photos: Binding<Bool>, files: Binding<Bool> = .constant(false)) -> some View { modifier(Pickers(model: model, photos: photos, files: files)) }
}
