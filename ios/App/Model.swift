import PhotosUI
import SwiftUI
import UserNotifications

let repo = "https://github.com/sontungododod123/xoa-khung"
/// Mỗi ảnh mở trong trình chỉnh được chép ra tệp tạm nên phải có giới hạn. Quét cả máy thì không giới hạn.
let maxPhotos = 50

enum Route: Hashable { case scan, editor, settings, tips }

@MainActor @Observable
final class PhotoItem: Identifiable {
    let source: PhotoSource
    var photo: Photo?
    var failed = false
    var insets = Insets()
    var adjusted = false
    /// Đã chạy hiệu ứng cắt khung lần đầu chưa.
    var revealed = false
    /// Các bước chỉnh tay, để hoàn tác và làm lại.
    var past: [Insets] = []
    var future: [Insets] = []
    @ObservationIgnored private var marked = Date.distantPast
    init(_ source: PhotoSource) { self.source = source }

    /// Ghi nhớ vết cắt trước khi đổi. `joining`: các lần bấm liền nhau gộp thành một bước.
    func mark(joining: Bool = false) {
        let quick = joining && !past.isEmpty && Date.now.timeIntervalSince(marked) < 0.8
        marked = .now
        if quick { return }
        past.append(insets)
        future = []
    }
    func undo() { if let last = past.popLast() { future.append(insets); insets = last; marked = .distantPast } }
    func redo() { if let next = future.popLast() { past.append(insets); insets = next; marked = .distantPast } }

    var usable: Bool { photo != nil && !insets.isEmpty }
}

struct Toast: Equatable {
    let id = UUID()
    let text: String
    var action: String?
    var run: () -> Void = {}
    static func == (a: Toast, b: Toast) -> Bool { a.id == b.id }
}

struct Release: Decodable { let code: Int, name: String, notes: String }
/// Bản phát hành chỉ dành cho iPhone thì phần chính của version.json vẫn là bản Android cũ.
private struct Manifest: Decodable { let ios: Release? }
enum UpdateState { case idle, checking, current, failed, available(Release) }

@MainActor @Observable
final class AppModel {
    let library = Library()
    let saver = Saver()

    // Cài đặt
    var theme = ThemeMode(rawValue: UserDefaults.standard.integer(forKey: "theme")) ?? .system { didSet { UserDefaults.standard.set(theme.rawValue, forKey: "theme") } }
    var output = Output(rawValue: UserDefaults.standard.integer(forKey: "output")) ?? .auto { didSet { UserDefaults.standard.set(output.rawValue, forKey: "output") } }
    var stripMetadata = UserDefaults.standard.bool(forKey: "strip") { didSet { UserDefaults.standard.set(stripMetadata, forKey: "strip") } }
    /// Đã xem màn giới thiệu, đã thấy mẹo nhấn giữ để so ảnh.
    var welcomed = UserDefaults.standard.bool(forKey: "welcomed") { didSet { UserDefaults.standard.set(welcomed, forKey: "welcomed") } }
    var hinted = UserDefaults.standard.bool(forKey: "hinted") { didSet { UserDefaults.standard.set(hinted, forKey: "hinted") } }

    /// Intro đang chạy; trang chủ chờ nó mở ra rồi mới xếp nội dung vào chỗ.
    var opened = false
    var intro = true
    var path: [Route] = [] { didSet { if oldValue.contains(.editor), !path.contains(.editor) { leftEditor() } } }
    private(set) var items: [PhotoItem] = []
    var current: PhotoItem.ID?
    private(set) var recent: [String] = []
    var toast: Toast?
    /// Ảnh tìm được khi quét mà người dùng bỏ chọn.
    var skipped: Set<String> = []
    private(set) var update = UpdateState.idle
    @ObservationIgnored private var decoding: Task<Void, Never>?
    @ObservationIgnored private var cleanup: Task<Void, Never>?

    var item: PhotoItem? { items.first { $0.id == current } ?? items.first }

    func refresh() {
        library.scanIfAllowed(busy: saver.running != nil)
        refreshRecent()
    }

    func refreshRecent() {
        Task {
            let found = await Task.detached { PhotoLibrary.recent() }.value
            if found != recent { withAnimation(.settle) { recent = found } }
        }
    }

    // MARK: Trình chỉnh

    func add(_ sources: [PhotoSource]) {
        if sources.isEmpty { return }
        let editing = path.last == .editor
        if !editing { cleanup?.cancel(); items = [] }
        let fresh = sources.prefix(maxPhotos - items.count).map(PhotoItem.init)
        if fresh.count < sources.count { toast = Toast(text: "Mỗi lần mở tối đa \(maxPhotos) ảnh, phần còn lại chưa được thêm.") }
        guard let first = fresh.first else { return }
        items += fresh
        current = first.id
        if !editing { path.append(.editor) }
        // Mỗi lần chỉ giải mã một ảnh để không ngốn RAM khi chọn cả loạt.
        let before = decoding
        decoding = Task {
            await before?.value
            for item in fresh where items.contains(where: { $0 === item }) {
                do {
                    let photo = try await Photo.open(item.source)
                    item.insets = photo.detected
                    item.photo = photo
                } catch { item.failed = true }
            }
        }
    }

    /// Ảnh do ứng dụng khác chia sẻ sang.
    func open(_ url: URL) {
        if saver.running != nil { saver.hidden = true } else { finishSaving() }
        add([.file(url)])
    }

    func remove(_ item: PhotoItem) {
        guard let at = items.firstIndex(where: { $0 === item }) else { return }
        if items.count == 1 { path.removeAll { $0 == .editor }; return }
        withAnimation(.settle) {
            items.remove(at: at)
            current = items[min(at, items.count - 1)].id
        }
        toast = Toast(text: "Đã bỏ 1 ảnh khỏi danh sách", action: "Hoàn tác") { [weak self] in
            guard let self, self.path.contains(.editor), self.items.count < maxPhotos else { return }
            withAnimation(.settle) { self.items.insert(item, at: min(at, self.items.count)); self.current = item.id }
        }
    }

    /// Rời trình chỉnh: nếu có chỉnh tay chưa lưu thì cho vài giây để quay lại, rồi mới dọn.
    private func leftEditor() {
        refreshRecent()
        let dirty = items.contains { $0.adjusted }
        if dirty { toast = Toast(text: "Đã bỏ các chỉnh sửa chưa lưu", action: "Mở lại") { [weak self] in self?.reopen() } }
        cleanup?.cancel()
        cleanup = Task {
            try? await Task.sleep(for: .seconds(dirty ? 7 : 1)) // ảnh còn đang bay về chỗ cũ, dọn ngay thì nó biến mất giữa đường
            if !Task.isCancelled { items = [] }
        }
    }

    private func reopen() {
        cleanup?.cancel()
        if !items.isEmpty, !path.contains(.editor) { path.append(.editor) }
    }

    func adjust(_ item: PhotoItem, _ insets: Insets) {
        item.insets = insets
        item.adjusted = true
    }

    /// Thả tay gần ranh giới thật thì hút vào đúng pixel. Trả về true nếu cạnh vừa dịch.
    func snap(_ item: PhotoItem, _ side: Side) async -> Bool {
        guard let photo = item.photo else { return false }
        let at = item.insets
        let edge = await Task.detached(priority: .userInitiated) { photo.snap(at, side) }.value
        guard let edge, item.insets == at, edge != at[side] else { return false }
        withAnimation(.settle) { item.insets = at.with(side, edge) }
        return true
    }

    func sameSize(_ item: PhotoItem) -> [PhotoItem] {
        guard let p = item.photo else { return [] }
        return items.filter { $0 !== item && $0.photo?.width == p.width && $0.photo?.height == p.height }
    }

    func applyToSameSize(_ item: PhotoItem) {
        let others = sameSize(item)
        others.forEach { $0.mark(); adjust($0, item.insets) }
        toast = Toast(text: "Đã áp dụng cho \(others.count) ảnh cùng cỡ")
    }

    var ready: [PhotoItem] { items.filter(\.usable) }

    // MARK: Lưu

    var selected: [Framed] { library.framed.filter { !skipped.contains($0.id) } }

    func save() { start(ready.map { SaveJob(source: $0.source, insets: $0.insets, photo: $0.photo) }) }
    func cleanSelected() { start(selected.map { SaveJob(source: .asset($0.id), insets: $0.insets) }) }

    private func start(_ jobs: [SaveJob]) {
        if saver.running != nil { toast = Toast(text: "Đang xóa khung loạt ảnh trước. Chờ xong rồi bấm lại nhé."); return }
        Task {
            guard await PhotoLibrary.allowSaving() else {
                toast = Toast(text: "App chưa được phép lưu vào app Ảnh.", action: "Mở Cài đặt", run: openSettings)
                return
            }
            saver.dismiss()
            withAnimation(.settle) { saver.start(jobs, library, output, keepMetadata: !stripMetadata) }
        }
    }

    /// Thu bảng tiến độ lại để làm việc khác.
    func saveInBackground() {
        guard saver.running != nil else { return } // vừa xong đúng lúc bấm: cứ để bảng kết quả hiện ra
        withAnimation(.settle) { saver.hidden = true }
        items.forEach { $0.adjusted = false } // đang được lưu rồi, không phải bỏ dở
        path.removeAll { $0 == .editor }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    func finishSaving() {
        guard let done = saver.done else { return }
        let sources = Set(done.saved.map(\.source))
        withAnimation(.settle) { saver.dismiss() }
        refreshRecent()
        guard path.contains(.editor) else { return }
        // Ảnh chưa lưu được thì ở lại để thử lần nữa.
        let left = items.filter { !sources.contains($0.source) }
        if left.isEmpty { items.forEach { $0.adjusted = false }; path.removeAll { $0 == .editor } }
        else { withAnimation(.settle) { items = left; current = left[0].id } }
    }

    /// Ảnh gốc của các ảnh vừa lưu mà giờ dọn đi được.
    func originals(_ done: Saver.Done) -> [String] { Array(Set(done.saved.compactMap(\.original).filter(library.spare.contains))) }

    func trash(_ ids: [String]) {
        Task {
            let n = await library.trash(ids)
            if n > 0 { toast = Toast(text: "Đã chuyển \(n) ảnh gốc vào mục Đã xóa gần đây. Khôi phục được trong 30 ngày.") }
        }
    }

    // MARK: Bản mới

    /// iPhone không cho app tự cài đè, nên chỉ báo có bản mới và mở trang tải.
    func checkUpdate(force: Bool = false) async {
        if case .checking = update { return }
        if case .idle = update {} else if !force { return }
        update = .checking
        do {
            var request = URLRequest(url: URL(string: "\(repo)/releases/latest/download/version.json")!)
            request.cachePolicy = .reloadIgnoringLocalCacheData
            let data = try await URLSession.shared.data(for: request).0, reader = JSONDecoder()
            let release = try reader.decode(Manifest.self, from: data).ios ?? reader.decode(Release.self, from: data)
            let mine = Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0
            withAnimation(.settle) { update = release.code > mine ? .available(release) : .current }
        } catch { update = .failed }
    }

    static let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
}

@MainActor func openSettings() { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) }
