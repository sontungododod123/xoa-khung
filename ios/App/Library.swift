import Photos
import SwiftUI
import XoaKhungCore

/// Ảnh có khung tìm thấy trong thư viện. Kích thước và `insets` tính trên ảnh hiển thị đúng chiều; lúc lưu app sẽ đo lại.
struct Framed: Identifiable, Hashable {
    let id: String
    let width: Int
    let height: Int
    let insets: Insets
    var ratio: CGFloat { min(max(CGFloat(width) / CGFloat(height), 0.4), 2.5) }
}

/// Tìm ảnh có khung trong cả thư viện. Kết quả được nhớ lại nên lần sau chỉ phải xem ảnh mới.
@MainActor @Observable
final class Library {
    /// `insets` = nil: đã xem, không có khung. `done`: đã xóa khung rồi, hoặc là ảnh do app lưu. `copy`: bản sạch thay được ảnh gốc.
    private struct Seen: Codable {
        var modified: Date?
        var width = 0, height = 0
        var insets: Insets?
        var done = false
        var copy: String?
    }
    private struct Memory: Codable { var format: Int; var seen: [String: Seen] }
    private struct Row { let asset: PHAsset; var id: String { asset.localIdentifier } }

    /// Tăng số này mỗi khi bộ dò khung thay đổi.
    private nonisolated static let format = 1
    private nonisolated static let file = URL.applicationSupportDirectory.appending(path: "library.json")

    private(set) var access = PhotoLibrary.access
    private(set) var progress: (done: Int, total: Int)?
    /// Đã quét xong ít nhất một lần từ lúc mở app.
    private(set) var scanned = false
    /// Ảnh có khung chưa xử lý, mới nhất đứng trước.
    private(set) var framed: [Framed] = []
    /// Ảnh gốc đã có bản sạch nằm trong máy, nên dọn đi được.
    private(set) var spare: Set<String> = []

    @ObservationIgnored private var seen: [String: Seen] = [:]
    @ObservationIgnored private var loaded = false
    @ObservationIgnored private var running: Task<Void, Never>?

    var canRead: Bool { access == .authorized || access == .limited }

    func ask() async {
        access = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        scan()
    }

    func scanIfAllowed(busy: Bool) {
        access = PhotoLibrary.access
        if canRead, !busy, progress == nil { scan() }
    }

    /// Xem các ảnh chưa xem lần nào. Đang quét thì chờ rồi chỉ xem phần còn lại.
    func scan() {
        let before = running
        running = Task {
            await before?.value
            await scanOnce()
        }
    }

    /// Kéo lưới xuống để tìm ảnh mới ngay.
    func rescan() async { scan(); await running?.value }

    private func scanOnce() async {
        access = PhotoLibrary.access
        guard canRead else { framed = []; return }
        await recall()
        let rows = await Task.detached(priority: .userInitiated) { Self.query() }.value
        let order = Dictionary(uniqueKeysWithValues: rows.enumerated().map { ($1.id, $0) })
        // Chỉ thấy một phần thư viện thì ảnh vắng mặt chưa chắc đã bị xóa.
        if access == .authorized { seen = seen.filter { order[$0.key] != nil } }

        let fresh = rows.filter { row in seen[row.id].map { !$0.done && $0.modified != row.asset.modificationDate } ?? true }
        fresh.forEach { seen[$0.id] = nil }
        let waiting = rows.compactMap { row in seen[row.id].flatMap { Self.framed(row.id, $0) } }
        if waiting != framed { framed = waiting }
        spare = Set(rows.lazy.map(\.id).filter { id in self.seen[id]?.copy.map { order[$0] != nil } ?? false })

        if !fresh.isEmpty {
            progress = (0, fresh.count)
            var count = 0
            await withTaskGroup(of: (String, Seen?).self) { group in
                var next = fresh.makeIterator()
                func feed() { if let row = next.next() { group.addTask(priority: .utility) { (row.id, await Self.inspect(row.asset)) } } }
                for _ in 0..<min(4, max(1, ProcessInfo.processInfo.activeProcessorCount / 2)) { feed() }
                for await (id, result) in group {
                    feed()
                    count += 1
                    progress = (count, fresh.count)
                    guard let result, seen[id]?.done != true else { continue } // vừa được xóa khung trong lúc chờ tới lượt
                    seen[id] = result
                    if let found = Self.framed(id, result) {
                        let at = order[id]!
                        framed.insert(found, at: framed.firstIndex { order[$0.id, default: 0] > at } ?? framed.endIndex)
                    }
                    if count % 500 == 0 { await remember() } // app có thể bị tắt giữa chừng
                }
            }
            progress = nil
            await remember()
        }
        scanned = true
    }

    private static func framed(_ id: String, _ s: Seen) -> Framed? {
        guard !s.done, let insets = s.insets else { return nil }
        return Framed(id: id, width: s.width, height: s.height, insets: insets)
    }

    /// Ảnh gốc của `saved` đã có bản sạch: không gợi ý nữa.
    func finish(_ saved: Saved) {
        seen[saved.id] = Seen(done: true)
        guard let id = saved.original else { return }
        withAnimation(.snappy) { framed.removeAll { $0.id == id } }
        if !saved.lossy { spare.insert(id) }
        seen[id] = Seen(modified: seen[id]?.modified, done: true, copy: saved.lossy ? nil : saved.id)
    }

    /// Trả về số ảnh đã chuyển đi, 0 nếu người dùng không đồng ý.
    func trash(_ ids: [String]) async -> Int {
        guard await PhotoLibrary.trash(ids) else { return 0 }
        spare.subtract(ids)
        return ids.count
    }

    private func recall() async {
        if loaded { return }
        let old = await Task.detached { (try? Data(contentsOf: Self.file)).flatMap { try? JSONDecoder().decode(Memory.self, from: $0) } }.value
        loaded = true
        // Bộ dò đã đổi thì xem lại từ đầu, nhưng vẫn nhớ ảnh nào đã xử lý.
        if let old { seen.merge(old.format == Self.format ? old.seen : old.seen.filter(\.value.done)) { now, _ in now } }
    }

    func remember() async {
        await recall()
        let memory = Memory(format: Self.format, seen: seen)
        await Task.detached {
            try? FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
            try? JSONEncoder().encode(memory).write(to: Self.file, options: .atomic)
        }.value
    }

    private nonisolated static func query() -> [Row] {
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        // Ảnh màn hình có thanh trên/dưới giống hệt khung.
        options.predicate = NSPredicate(format: "NOT ((mediaSubtypes & %d) != 0)", PHAssetMediaSubtype.photoScreenshot.rawValue)
        var rows: [Row] = []
        PHAsset.fetchAssets(with: .image, options: options).enumerateObjects { asset, _, _ in if asset.playbackStyle != .imageAnimated { rows.append(Row(asset: asset)) } }
        return rows
    }

    /// nil nếu chưa xem được (ảnh trên iCloud mà máy không có bản nào đủ rõ): lần sau xem lại.
    private nonisolated static func inspect(_ asset: PHAsset) async -> Seen? {
        var small: CGImage?
        if let data = await PhotoLibrary.data(of: asset, network: false) {
            small = ImageFile(data)?.small(1200)
            if small == nil { return Seen(modified: asset.modificationDate) } // tệp hỏng
        } else {
            small = await PhotoLibrary.preview(of: asset, 1200)
        }
        guard let small, max(small.width, small.height) >= 500 || max(asset.pixelWidth, asset.pixelHeight) < 500 else { return nil }
        var seen = Seen(modified: asset.modificationDate, width: asset.pixelWidth, height: asset.pixelHeight)
        if let found = autoreleasepool(invoking: { Engine.shared.obvious(raster: small.raster()) }) {
            seen.insets = Insets(found).scaled(Double(asset.pixelWidth) / Double(small.width))
        }
        return seen
    }
}
