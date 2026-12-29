import AppIntents
import UniformTypeIdentifiers

/// Dùng được trong app Phím tắt: nhận ảnh, trả lại ảnh đã xóa khung mà không cần mở app.
struct CleanPhotos: AppIntent {
    static let title: LocalizedStringResource = "Xóa khung ảnh"
    static let description = IntentDescription("Cắt khung watermark quanh ảnh, giữ nguyên chất lượng. Ảnh không có khung thì trả lại như cũ.")

    @Parameter(title: "Ảnh", supportedContentTypes: [.image]) var photos: [IntentFile]
    static var parameterSummary: some ParameterSummary { Summary("Xóa khung của \(\.$photos)") }

    func perform() async throws -> some IntentResult & ReturnsValue<[IntentFile]> {
        var out: [IntentFile] = []
        for file in photos {
            let place = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
            try file.data.write(to: place)
            defer { try? FileManager.default.removeItem(at: place) }
            let photo = try await Photo.open(.file(place))
            if photo.detected.isEmpty || !photo.sure { out.append(file); continue }
            let made = try photo.encode(photo.detected, .auto, keepMetadata: true)
            let name = (file.filename as NSString).deletingPathExtension
            out.append(IntentFile(data: made.data, filename: "\(name)_xoakhung.\(made.type == .png ? "png" : "jpg")", type: made.type))
        }
        return .result(value: out)
    }
}
