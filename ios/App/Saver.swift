import BackgroundTasks
import SwiftUI
import UserNotifications

struct SaveJob {
    let source: PhotoSource
    let insets: Insets
    var photo: Photo?
}

/// Ảnh vừa xử lý, để diễn cảnh cắt khung trong lúc chờ.
struct Snippet: Identifiable {
    let id = UUID()
    let image: CGImage
    let width: Int
    let height: Int
    let insets: Insets

    /// Ảnh nhỏ sau khi đã cắt khung.
    var clean: CGImage {
        let k = CGFloat(image.width) / CGFloat(width)
        let kept = CGRect(x: insets.left, y: insets.top, width: width - insets.left - insets.right, height: height - insets.top - insets.bottom)
        return image.cropping(to: CGRect(x: kept.minX * k, y: kept.minY * k, width: kept.width * k, height: kept.height * k).insetBy(dx: 1, dy: 1).integral) ?? image
    }
}

/// Lưu ảnh. Không gắn với màn hình nào, nên rời app vẫn chạy tiếp trong chừng mực iOS cho phép.
@MainActor @Observable
final class Saver {
    struct Running { var done = 0; let total: Int; var latest: Snippet?; let startedAt = Date() }
    struct Done { let saved: [Saved]; let prints: [CGImage]; let failed: Int; let stopped: Bool }
    enum State { case running(Running), done(Done) }

    private(set) var state: State?
    /// Người dùng thu bảng tiến độ lại để làm việc khác.
    var hidden = false
    /// Hệ thống đã nhận cho chạy tới khi xong dù người dùng rời app.
    private(set) var longBackground = false
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private let awake = Awake()

    var running: Running? { if case .running(let r) = state { r } else { nil } }
    var done: Done? { if case .done(let d) = state { d } else { nil } }

    func start(_ jobs: [SaveJob], _ library: Library, _ output: Output, keepMetadata: Bool) {
        guard running == nil, !jobs.isEmpty else { return }
        hidden = false
        state = .running(Running(total: jobs.count))
        if jobs.count > 3 { longBackground = awake.begin(jobs.count) { [weak self] in self?.stop() } }
        work = Task {
            var saved: [Saved] = []
            var prints: [CGImage] = []
            var failed = 0
            await withTaskGroup(of: (Saved?, Snippet?).self) { group in
                var next = jobs.makeIterator()
                func feed() {
                    guard !Task.isCancelled, let job = next.next() else { return }
                    group.addTask(priority: .userInitiated) { await Self.save(job, output, keepMetadata) }
                }
                feed(); feed()
                // Tệp đã ghi xong thì phải tính vào kết quả, kể cả khi người dùng vừa bấm dừng.
                for await (result, snippet) in group {
                    if let result {
                        saved.append(result)
                        library.finish(result)
                        if let snippet { prints = prints.suffix(2) + [snippet.clean] }
                    } else { failed += 1 }
                    if var now = running {
                        now.done += 1
                        now.latest = snippet ?? now.latest
                        state = .running(now)
                        awake.report(now.done)
                        if now.done % 10 == 0 { await library.remember() }
                    }
                    feed()
                }
            }
            let stopped = saved.count + failed < jobs.count
            await library.remember()
            withAnimation(.settle) { state = .done(Done(saved: saved, prints: prints, failed: failed, stopped: stopped)) }
            awake.end()
            if UIApplication.shared.applicationState != .active { tell(saved.count, failed) }
        }
    }

    private nonisolated static func save(_ job: SaveJob, _ output: Output, _ keepMetadata: Bool) async -> (Saved?, Snippet?) {
        var snippet: Snippet?
        do {
            let photo = if let ready = job.photo { ready } else { try await Photo.open(job.source) }
            let insets = job.photo != nil ? job.insets : photo.sure ? photo.detected : photo.refine(job.insets)
            snippet = Snippet(image: photo.thumbnail, width: photo.width, height: photo.height, insets: insets)
            return (try await PhotoLibrary.save(photo, insets, output, keepMetadata: keepMetadata), snippet)
        } catch {
            print("XoaKhung: không lưu được ảnh:", error)
            return (nil, snippet)
        }
    }

    func stop() { work?.cancel() }

    func dismiss() {
        if running != nil { return }
        hidden = false
        state = nil
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
    }

    private func tell(_ count: Int, _ failed: Int) {
        let note = UNMutableNotificationContent()
        note.title = "Đã xóa khung \(count) ảnh"
        note.body = failed > 0 ? "\(failed) ảnh chưa lưu được. Bấm để xem." : "Ảnh nằm trong app Ảnh, album Xóa Khung."
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "done", content: note, trigger: nil))
    }
}

/// Ước lượng thời gian còn lại, chỉ nói khi đã đo đủ vài ảnh.
func remaining(_ r: Saver.Running) -> String? {
    if r.done < 5 { return nil }
    let seconds = Date.now.timeIntervalSince(r.startedAt) / Double(r.done) * Double(r.total - r.done)
    return seconds < 50 ? "còn chưa tới 1 phút" : "còn khoảng \(max(1, Int((seconds / 60).rounded()))) phút"
}

/// Giữ app làm việc khi người dùng rời đi. Từ iOS 26 hệ thống cho chạy tới khi xong và tự hiện tiến độ trên màn hình khóa;
/// đời cũ hơn chỉ cho khoảng nửa phút, sau đó app ngủ và làm tiếp khi được mở lại.
@MainActor
private final class Awake {
    private static let id = "com.xoakhung.app.save"
    private static var registered = false
    private static weak var current: Awake?
    private var short = UIBackgroundTaskIdentifier.invalid
    private var long: BGTask?
    private var stop: () -> Void = {}
    private var total = 0
    private var done = 0

    /// true nếu hệ thống nhận cho chạy tới khi xong.
    func begin(_ total: Int, stop: @escaping () -> Void) -> Bool {
        (self.total, done, self.stop) = (total, 0, stop)
        Self.current = self
        UIApplication.shared.isIdleTimerDisabled = true
        short = UIApplication.shared.beginBackgroundTask { [weak self] in MainActor.assumeIsolated { self?.endShort() } }
        if #available(iOS 26, *) { return requestLong() }
        return false
    }

    @available(iOS 26, *)
    private func requestLong() -> Bool {
        if !Self.registered {
            let trouble = XKGuard { Self.registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.id, using: .main) { task in
                MainActor.assumeIsolated {
                    guard let me = Self.current, me.total > 0, let task = task as? BGContinuedProcessingTask else { task.setTaskCompleted(success: true); return }
                    me.long = task
                    task.expirationHandler = { DispatchQueue.main.async { me.stop() } }
                    me.report(me.done)
                }
            } }
            if let trouble { print("XoaKhung: không đăng ký được việc chạy nền:", trouble) }
        }
        guard Self.registered else { return false }
        let request = BGContinuedProcessingTaskRequest(identifier: Self.id, title: "Đang xóa khung", subtitle: "0 trên \(total) ảnh")
        var accepted = false
        let trouble = XKGuard {
            do { try BGTaskScheduler.shared.submit(request); accepted = true } catch { print("XoaKhung: hệ thống chưa cho chạy nền lâu:", error) }
        }
        if let trouble { print("XoaKhung: hệ thống chưa cho chạy nền lâu:", trouble) }
        return accepted
    }

    func report(_ done: Int) {
        self.done = done
        guard #available(iOS 26, *), let task = long as? BGContinuedProcessingTask else { return }
        task.progress.totalUnitCount = Int64(total)
        task.progress.completedUnitCount = Int64(done)
        task.updateTitle("Đang xóa khung", subtitle: "\(done) trên \(total) ảnh")
    }

    func end() {
        total = 0
        UIApplication.shared.isIdleTimerDisabled = false
        long?.setTaskCompleted(success: true)
        long = nil
        endShort()
    }

    private func endShort() {
        UIApplication.shared.endBackgroundTask(short)
        short = .invalid
    }
}
