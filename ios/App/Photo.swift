import CoreLocation
import Foundation
import ImageIO
import Photos
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import XoaKhungCore

enum Output: Int, CaseIterable { case auto, png, jpeg }

/// Cách phần ảnh giữ lại được ghi ra tệp.
enum SaveMethod { case untouched, png, jpeg }

/// `rect` tính trên ảnh trong tệp. `trimmed`: số pixel cắt sâu thêm ở mép trái/trên cho khớp lưới khối JPEG, nhờ đó khỏi nén lại.
struct Plan {
    var method: SaveMethod
    var rect: CGRect
    var trimmed = 0
    var hdr = false
}

/// Nơi người dùng lấy ảnh.
enum PhotoSource: Hashable {
    case asset(String)
    case picked(PhotosPickerItem)
    case file(URL)

    /// Số hiệu trong thư viện, nếu ảnh nằm trong đó.
    var assetID: String? {
        switch self { case .asset(let id): id; case .picked(let item): item.itemIdentifier; case .file: nil }
    }
}

struct PhotoError: LocalizedError {
    let errorDescription: String?
    init(_ text: String) { errorDescription = text }
}

/// Ảnh đã nhập và tìm khung xong.
final class Photo {
    let file: ImageFile
    let name: String
    let date: Date?
    let location: CLLocation?
    let source: PhotoSource
    /// Ảnh gốc trong thư viện mà app được phép đụng tới.
    let original: String?
    let hasVideo: Bool
    let hasHDR: Bool
    let sure: Bool
    let corner: Int
    /// Phần app tự cắt: khung, cộng thêm góc bo tròn nếu có.
    let detected: Insets
    let thumbnail: CGImage
    private let grids: [JpegGrid]
    private let inbox: URL

    var width: Int { file.width }
    var height: Int { file.height }

    private init(file: ImageFile, inbox: URL, source: PhotoSource, facts: Facts) throws {
        guard let small = file.small(2400) else { throw PhotoError("Không đọc được ảnh") }
        guard let frame = Engine.shared.locate(small: small.raster(), width: Int32(file.width), height: Int32(file.height), region: file.reader) else { throw PhotoError("Không đọc được ảnh") }
        file.rest()
        let jpeg = file.type == .jpeg ? Engine.shared.jpeg(file: file.data) : nil
        self.file = file; self.inbox = inbox; self.source = source
        (name, location, original) = (facts.name, facts.location, facts.original)
        // Ngày của ảnh trong thư viện là do người dùng thấy và sửa được; ngày của tệp rời chỉ là ngày chép tệp.
        date = facts.original == nil ? file.takenAt ?? facts.date : facts.date
        hasVideo = facts.isLive || jpeg?.hasVideo == true
        hasHDR = jpeg?.hasGainMap == true || file.hasGainMap
        sure = frame.sure
        corner = Int(frame.corner)
        detected = Insets(frame.insets, deeper: Int(frame.corner))
        thumbnail = small.fitting(400)
        grids = jpeg?.grids ?? []
        Engine.shared.tidy()
    }

    /// Chép ảnh ra tệp tạm rồi ánh xạ vào bộ nhớ, để mở 50 ảnh cũng không giữ 50 ảnh trong RAM.
    static func open(_ source: PhotoSource) async throws -> Photo {
        let (data, facts) = try await PhotoLibrary.read(source)
        let inbox = FileManager.default.temporaryDirectory.appending(path: "anh-\(UUID().uuidString)")
        try data.write(to: inbox)
        do {
            guard let file = ImageFile(try Data(contentsOf: inbox, options: .alwaysMapped)) else { throw PhotoError("Tệp này không phải ảnh") }
            return try Photo(file: file, inbox: inbox, source: source, facts: facts)
        } catch {
            try? FileManager.default.removeItem(at: inbox)
            throw error
        }
    }

    deinit { try? FileManager.default.removeItem(at: inbox) }

    func plan(_ insets: Insets, _ output: Output) -> Plan {
        let kept = CGRect(x: insets.left, y: insets.top, width: width - insets.left - insets.right, height: height - insets.top - insets.bottom)
        let r = toStored(kept, file.orientation, width, height)
        if output != .png {
            for g in grids {
                let (gx, gy) = (Int(g.x), Int(g.y))
                let x = (Int(r.minX) + gx - 1) / gx * gx, y = (Int(r.minY) + gy - 1) / gy * gy
                let (dx, dy) = (x - Int(r.minX), y - Int(r.minY))
                // Hy sinh tối đa 1% mỗi mép để khỏi nén lại, 2% để giữ được HDR; ảnh nhỏ thì PNG vẫn nhẹ nên khỏi cần.
                let share = g.hdr ? 50 : 100
                if dx * share <= Int(r.width), dy * share <= Int(r.height) {
                    return Plan(method: .untouched, rect: CGRect(x: x, y: y, width: Int(r.maxX) - x, height: Int(r.maxY) - y), trimmed: max(dx, dy), hdr: g.hdr)
                }
            }
        }
        return Plan(method: output == .jpeg ? .jpeg : .png, rect: r)
    }

    /// Kích thước tệp lưu ra khi hiển thị đúng chiều.
    func size(of plan: Plan) -> (Int, Int) {
        file.orientation >= 5 ? (Int(plan.rect.height), Int(plan.rect.width)) : (Int(plan.rect.width), Int(plan.rect.height))
    }

    func clamp(_ insets: Insets, _ side: Side, _ value: Int) -> Int {
        let opposite = switch side {
        case .left: width - insets.right; case .right: width - insets.left
        case .top: height - insets.bottom; case .bottom: height - insets.top
        }
        return min(max(0, value), max(0, opposite - 32))
    }

    /// Cạnh rõ nhất quanh vị trí vừa thả tay, đo ở độ phân giải gốc.
    func snap(_ insets: Insets, _ side: Side) -> Int? {
        let radius = max(6, (side.vertical ? width : height) / 120)
        let at = Engine.shared.snap(width: Int32(width), height: Int32(height), around: insets.core, side: side.core, radius: Int32(radius), region: file.reader)
        file.rest()
        return at < 0 ? nil : Int(at)
    }

    /// Khung ước lượng lúc quét ảnh nhỏ, đo lại ở độ phân giải gốc.
    func refine(_ rough: Insets) -> Insets {
        Side.allCases.filter { rough[$0] > 0 }.reduce(rough) { all, side in all.with(side, snap(all, side) ?? all[side]) }
    }

    struct Encoded {
        let data: Data
        let method: SaveMethod
        let hdr: Bool
        var type: UTType { method == .png ? .png : .jpeg }
    }

    func encode(_ insets: Insets, _ output: Output, keepMetadata: Bool) throws -> Encoded {
        var plan = plan(insets, output)
        if plan.method == .untouched {
            let r = plan.rect
            if let bytes = Engine.shared.crop(file: file.data, x: Int32(r.minX), y: Int32(r.minY), width: Int32(r.width), height: Int32(r.height), keepMetadata: keepMetadata),
               let made = ImageFile(bytes), (made.width, made.height) == size(of: plan) {
                return Encoded(data: bytes, method: .untouched, hdr: plan.hdr && Engine.shared.jpeg(file: bytes)?.hasGainMap == true)
            }
            // JPEG lạ không cắt thẳng được: ghi lại từ pixel, khi đó không cần khớp lưới khối nữa.
            plan = Plan(method: output == .jpeg ? .jpeg : .png, rect: self.plan(insets, .png).rect)
        }
        let kept = CGRect(x: insets.left, y: insets.top, width: width - insets.left - insets.right, height: height - insets.top - insets.bottom)
        defer { file.rest() }
        guard let image = file.region(kept) else { throw PhotoError("Không đọc được ảnh") }
        let out = NSMutableData()
        let type: UTType = plan.method == .png ? .png : .jpeg
        guard let to = CGImageDestinationCreateWithData(out, type.identifier as CFString, 1, nil) else { throw PhotoError("Không ghi được ảnh") }
        CGImageDestinationAddImage(to, image, metadata(keep: keepMetadata, image) as CFDictionary)
        guard CGImageDestinationFinalize(to) else { throw PhotoError("Không ghi được ảnh") }
        return Encoded(data: out as Data, method: plan.method, hdr: false)
    }

    /// Ảnh ghi ra đã xoay đúng chiều nên hướng luôn là 1.
    private func metadata(keep: Bool, _ image: CGImage) -> [CFString: Any] {
        var all: [CFString: Any] = [kCGImagePropertyOrientation: 1, kCGImageDestinationLossyCompressionQuality: 1.0]
        guard keep else { return all }
        let from = file.properties
        for part in [kCGImagePropertyExifDictionary, kCGImagePropertyTIFFDictionary, kCGImagePropertyGPSDictionary, kCGImagePropertyIPTCDictionary] { all[part] = from[part] }
        if var exif = all[kCGImagePropertyExifDictionary] as? [CFString: Any] {
            exif[kCGImagePropertyExifPixelXDimension] = image.width
            exif[kCGImagePropertyExifPixelYDimension] = image.height
            all[kCGImagePropertyExifDictionary] = exif
        }
        if var tiff = all[kCGImagePropertyTIFFDictionary] as? [CFString: Any] {
            tiff[kCGImagePropertyTIFFOrientation] = 1
            all[kCGImagePropertyTIFFDictionary] = tiff
        }
        return all
    }
}

private extension ImageFile {
    var takenAt: Date? {
        guard let exif = properties[kCGImagePropertyExifDictionary] as? [CFString: Any], let text = exif[kCGImagePropertyExifDateTimeOriginal] as? String else { return nil }
        let form = DateFormatter()
        form.locale = Locale(identifier: "en_US_POSIX")
        form.dateFormat = "yyyy:MM:dd HH:mm:ssXXXXX"
        if let zone = exif[kCGImagePropertyExifOffsetTimeOriginal] as? String, let date = form.date(from: text + zone) { return date }
        form.dateFormat = "yyyy:MM:dd HH:mm:ss"
        return form.date(from: text)
    }
}

/// Điều cần biết về ảnh gốc ngoài các điểm ảnh.
struct Facts {
    var name = "anh"
    var date: Date?
    var location: CLLocation?
    var original: String?
    var isLive = false
}

/// Ảnh đã lưu. `lossy`: bản này thiếu HDR hoặc đoạn video mà ảnh gốc có, nên đừng mời xóa ảnh gốc.
struct Saved {
    let id: String
    let source: PhotoSource
    let original: String?
    let method: SaveMethod
    let hdr: Bool
    let lossy: Bool
}

/// Đọc và ghi vào app Ảnh.
enum PhotoLibrary {
    static var access: PHAuthorizationStatus { PHPhotoLibrary.authorizationStatus(for: .readWrite) }
    static var canRead: Bool { access == .authorized || access == .limited }
    private static let album = "Xóa Khung"

    private static let known = NSCache<NSString, PHAsset>()

    static func asset(_ id: String) -> PHAsset? { PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject }

    /// Ảnh nhỏ để hiện trên màn hình: bản mờ tới trước, bản nét tới sau.
    static func thumbnails(_ id: String, _ side: CGFloat) -> AsyncStream<UIImage> {
        AsyncStream { feed in
            guard canRead, let asset = known.object(forKey: id as NSString) ?? asset(id) else { feed.finish(); return }
            known.setObject(asset, forKey: id as NSString)
            let options = PHImageRequestOptions()
            options.deliveryMode = .opportunistic
            options.resizeMode = .fast
            options.isNetworkAccessAllowed = true
            let request = PHCachingImageManager.default().requestImage(for: asset, targetSize: CGSize(width: side, height: side), contentMode: .aspectFill, options: options) { image, info in
                if let image { feed.yield(image) }
                if info?[PHImageResultIsDegradedKey] as? Bool != true { feed.finish() }
            }
            feed.onTermination = { _ in PHCachingImageManager.default().cancelImageRequest(request) }
        }
    }

    /// Vài ảnh sạch vừa lưu.
    static func recent() -> [String] {
        guard access == .authorized, let album = collection() else { return [] }
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "modificationDate", ascending: false)]
        options.fetchLimit = 12
        var ids: [String] = []
        PHAsset.fetchAssets(in: album, options: options).enumerateObjects { asset, _, _ in ids.append(asset.localIdentifier) }
        return ids
    }

    /// Chép ảnh ra tệp tạm để chia sẻ hoặc xem.
    static func export(_ ids: [String]) async -> [URL] {
        var urls: [URL] = []
        let folder = FileManager.default.temporaryDirectory.appending(path: "gui")
        try? FileManager.default.removeItem(at: folder)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for id in ids {
            guard let asset = asset(id), let data = await data(of: asset, network: true) else { continue }
            let name = PHAssetResource.assetResources(for: asset).first?.originalFilename ?? "anh.jpg"
            let place = folder.appending(path: urls.contains { $0.lastPathComponent == name } ? "\(urls.count)_\(name)" : name)
            if (try? data.write(to: place)) != nil { urls.append(place) }
        }
        return urls
    }

    /// Xin quyền ghi. Chưa cho xem thư viện thì chỉ xin quyền thêm ảnh.
    static func allowSaving() async -> Bool {
        if canRead { return true }
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        return status == .authorized || status == .limited
    }

    static func read(_ source: PhotoSource) async throws -> (Data, Facts) {
        var facts = Facts()
        let asset = canRead ? source.assetID.flatMap(asset) : nil
        if let asset {
            facts.original = asset.localIdentifier
            facts.date = asset.creationDate
            facts.location = asset.location
            facts.isLive = asset.mediaSubtypes.contains(.photoLive)
            if let file = PHAssetResource.assetResources(for: asset).first(where: { $0.type == .photo }) { facts.name = file.originalFilename }
        }
        switch source {
        case .file(let url):
            let open = url.startAccessingSecurityScopedResource()
            defer {
                if open { url.stopAccessingSecurityScopedResource() }
                if url.path.contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: url) } // bản chép riêng cho app khi chia sẻ sang
            }
            facts.name = url.lastPathComponent
            facts.date = try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate
            return (try Data(contentsOf: url), facts)
        case .picked(let item) where asset == nil:
            guard let data = try await item.loadTransferable(type: Data.self) else { throw PhotoError("Không mở được ảnh") }
            return (data, facts)
        default:
            guard let asset, let data = await data(of: asset, network: true) else { throw PhotoError("Không mở được ảnh") }
            return (data, facts)
        }
    }

    /// Đúng tệp nằm trong thư viện, bản đã sửa nếu có; PHImageManager thì viết lại phần thông tin ảnh. `network`: cho tải từ iCloud nếu máy không giữ bản gốc.
    static func data(of asset: PHAsset, network: Bool) async -> Data? {
        let files = PHAssetResource.assetResources(for: asset)
        guard let file = files.first(where: { $0.type == .fullSizePhoto }) ?? files.first(where: { $0.type == .photo }) else { return nil }
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = network
        let all = NSMutableData()
        return await withCheckedContinuation { done in
            PHAssetResourceManager.default().requestData(for: file, options: options) { all.append($0) } completionHandler: { done.resume(returning: $0 == nil ? all as Data : nil) }
        }
    }

    /// Bản nhỏ máy đang giữ của ảnh nằm trên iCloud.
    static func preview(of asset: PHAsset, _ side: Int) async -> CGImage? {
        let options = PHImageRequestOptions()
        options.deliveryMode = .fastFormat
        options.resizeMode = .none
        return await withCheckedContinuation { done in
            PHImageManager.default().requestImage(for: asset, targetSize: CGSize(width: side, height: side), contentMode: .aspectFit, options: options) { image, _ in
                done.resume(returning: image?.cgImage?.upright(image?.imageOrientation.exif ?? 1))
            }
        }
    }

    static func save(_ photo: Photo, _ insets: Insets, _ output: Output, keepMetadata: Bool) async throws -> Saved {
        let made = try photo.encode(insets, output, keepMetadata: keepMetadata)
        Engine.shared.tidy()
        let base = (photo.name as NSString).deletingPathExtension.prefix(80)
        let album = access == .authorized ? try? await findAlbum() : nil
        let created = Created()
        try await PHPhotoLibrary.shared().performChanges {
            let request = PHAssetCreationRequest.forAsset()
            let options = PHAssetResourceCreationOptions()
            options.originalFilename = "\(base)_xoakhung.\(made.type == .png ? "png" : "jpg")"
            options.uniformTypeIdentifier = made.type.identifier
            request.addResource(with: .photo, data: made.data, options: options)
            // Ngày của ảnh gốc, để ảnh sạch nằm đúng chỗ trong thư viện.
            if let date = photo.date { request.creationDate = date }
            if keepMetadata { request.location = photo.location }
            guard let mark = request.placeholderForCreatedAsset else { return }
            created.id = mark.localIdentifier
            if let album { PHAssetCollectionChangeRequest(for: album)?.addAssets([mark] as NSArray) }
        }
        return Saved(id: created.id, source: photo.source, original: photo.original, method: made.method, hdr: made.hdr, lossy: photo.hasVideo || photo.hasHDR && !made.hdr)
    }

    private final class Created { var id = "" }

    private static func collection() -> PHAssetCollection? {
        let options = PHFetchOptions()
        options.predicate = NSPredicate(format: "title = %@", album)
        return PHAssetCollection.fetchAssetCollections(with: .album, subtype: .albumRegular, options: options).firstObject
    }

    private static func findAlbum() async throws -> PHAssetCollection? {
        if let found = collection() { return found }
        try await PHPhotoLibrary.shared().performChanges { PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: album) }
        return collection()
    }

    /// Chuyển vào mục Đã xóa gần đây. iOS luôn hỏi lại người dùng; false nếu người dùng không đồng ý.
    static func trash(_ ids: [String]) async -> Bool {
        do {
            try await PHPhotoLibrary.shared().performChanges { PHAssetChangeRequest.deleteAssets(PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil)) }
            return true
        } catch { return false }
    }
}

extension UIImage.Orientation {
    var exif: Int { switch self { case .up: 1; case .upMirrored: 2; case .down: 3; case .downMirrored: 4; case .leftMirrored: 5; case .right: 6; case .rightMirrored: 7; case .left: 8; @unknown default: 1 } }
}
