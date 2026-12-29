import SwiftUI

extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(red: CGFloat(rgb >> 16 & 255) / 255, green: CGFloat(rgb >> 8 & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }
}

extension Color {
    init(_ light: UInt32, _ dark: UInt32) { self.init(uiColor: UIColor { UIColor(rgb: $0.userInterfaceStyle == .dark ? dark : light) }) }
    init(_ rgb: UInt32) { self.init(uiColor: UIColor(rgb: rgb)) }

    /// Nền, mặt thẻ và khay chứa.
    static let paper = Color(0xFAF9F5, 0x262624)
    static let card = Color(0xFFFFFF, 0x30302E)
    static let tray = Color(0xF0EEE6, 0x3A3A37)
    static let line = Color(0xE5E2D8, 0x45443F)
    static let edge = Color(0xC9C5B8, 0x66645C)
    /// Chữ.
    static let ink = Color(0x1F1E1D, 0xF5F4EF)
    static let soft = Color(0x66645C, 0xB8B5AA)
    /// Màu nhấn.
    static let clay = Color(0xB9552F, 0xDC805F)
    static let onClay = Color(0xFFFFFF, 0x2B1108)
    static let clayTint = Color(0xF4E2D8, 0x4A2D21)
    static let onClayTint = Color(0x6B2E15, 0xF6D5C6)
    static let alert = Color(0xA8322A, 0xF0958C)
    static let cream = Color(0xFAF9F5)
    static let launch = Color(0xC6613F)
    /// Bốn chấm màu trên dải khung; pháo giấy lúc lưu xong cũng dùng bộ màu này.
    static let frameDots = [Color(0xE9B99F), Color(0xC6613F), Color(0x8C9A84), Color(0x3D4F45)]
}

extension Font {
    /// New York, chữ có chân của hệ thống: tự đổi nét theo cỡ và theo cài đặt chữ to.
    static func serif(_ style: TextStyle) -> Font { .system(style, design: .serif, weight: .medium) }
}

let thu = UserDefaults.standard.integer(forKey: "thu") // TẠM

enum ThemeMode: Int, CaseIterable {
    case system, light, dark
    var label: String { ["Theo máy", "Sáng", "Tối"][rawValue] }
    var style: UIUserInterfaceStyle { [.unspecified, .light, .dark][rawValue] }

    @MainActor private static var window: UIWindow? {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).first { $0.isKeyWindow }
    }

    /// Đổi sáng tối. Có `from` thì chụp lại giao diện cũ rồi khoét rộng dần từ chỗ vừa chạm để lộ giao diện mới.
    @MainActor func apply(from: CGPoint? = nil) {
        guard let window = Self.window else { return }
        let before = window.traitCollection.userInterfaceStyle
        let old = from == nil || UIAccessibility.isReduceMotionEnabled ? nil : window.snapshotView(afterScreenUpdates: false)
        window.overrideUserInterfaceStyle = style
        guard let from, let old, window.traitCollection.userInterfaceStyle != before else { return }
        let hole = CAShapeLayer()
        hole.fillRule = .evenOdd
        func path(_ r: CGFloat) -> CGPath {
            let p = UIBezierPath(rect: old.bounds)
            p.append(UIBezierPath(ovalIn: CGRect(x: from.x - r, y: from.y - r, width: r * 2, height: r * 2)))
            return p.cgPath
        }
        let far = hypot(max(from.x, old.bounds.width - from.x), max(from.y, old.bounds.height - from.y))
        hole.path = path(far)
        old.layer.mask = hole
        old.isUserInteractionEnabled = false
        window.addSubview(old)
        CATransaction.begin()
        CATransaction.setCompletionBlock { old.removeFromSuperview() }
        let grow = CABasicAnimation(keyPath: "path")
        grow.fromValue = path(1)
        grow.duration = 0.62
        grow.timingFunction = CAMediaTimingFunction(controlPoints: 0.3, 0, 0.1, 1)
        hole.add(grow, forKey: "grow")
        CATransaction.commit()
    }
}
