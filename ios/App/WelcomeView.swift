import SwiftUI

/// Giới thiệu ba trang cho lần mở đầu tiên. Bỏ qua được bất cứ lúc nào, xem lại trong Cài đặt.
struct WelcomeView: View {
    let start: Bool
    let onDone: () -> Void
    @State private var page: Int? = 0
    @State private var scroll: CGFloat = 0
    @Environment(\.verticalSizeClass) private var height
    private static let pages = [
        ("Trả lại đúng tấm ảnh gốc", "App tự tìm dải khung mà máy ảnh gắn thêm, rồi cắt đúng tới từng pixel."),
        ("Quét một lần, sạch cả máy", "Tìm mọi ảnh còn khung trong thư viện và xóa một lượt."),
        ("Ảnh của bạn vẫn là của bạn", "Mọi thứ chạy ngay trên máy, không gửi ảnh đi đâu. Bản gốc còn nguyên, ảnh sạch giữ đủ chất lượng."),
    ]
    private var at: Int { page ?? 0 }
    private var last: Bool { at == Self.pages.count - 1 }

    var body: some View {
        VStack(spacing: 0) {
            Button("Bỏ qua", action: onDone).font(.body.weight(.medium)).foregroundStyle(Color.clay)
                .frame(minWidth: 72, minHeight: 44).frame(maxWidth: .infinity, alignment: .trailing).padding(.horizontal, 12).appear(4, start)
            if (1...7).contains(thu), thu != 2 { pager(nil) } else { GeometryReader { box in pager(box.size) } }
            HStack {
                dots
                Spacer()
                BigButton(last ? "Bắt đầu" : "Tiếp tục", fill: false) { if last { onDone() } else { withAnimation(.smooth(duration: 0.5)) { page = at + 1 } } }
            }
            .padding(.horizontal, 28).padding(.vertical, 12).appear(3, start)
        }
        .sensoryFeedback(.selection, trigger: at)
        .frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.paper)
    }

    @ViewBuilder private func pager(_ size: CGSize?) -> some View {
        let row = ScrollView(.horizontal) {
            HStack(spacing: 0) {
                ForEach(Self.pages.indices, id: \.self) { i in
                    if let size { slide(i).frame(width: size.width, height: size.height) } else { slide(i).containerRelativeFrame([.horizontal, .vertical]) }
                }
            }.scrollTargetLayout()
        }.scrollTargetBehavior(.paging).scrollIndicators(.hidden)
        if thu == 5 { row } else if thu == 6 { row.scrollPosition(id: $page) } else {
            row.scrollPosition(id: $page)
                .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.x / max(1, $0.containerSize.width) } action: { _, now in scroll = now }
        }
    }

    @ViewBuilder private func slide(_ i: Int) -> some View {
        let layout = height == .compact ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        layout {
            Group {
                if thu == 7 { Color.red } else { switch i {
                case 0: CutIllustration(start: start)
                case 1: Searching(running: start && at == 1)
                default: KeepIllustration(start: start && at == 2)
                } }
            }
            .frame(maxWidth: 380, maxHeight: 320).padding(.horizontal, 12).appear(0, start)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .modifier(Turn())
            if thu == 4 { Text(Self.pages[i].1).frame(maxHeight: 250) } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text(Self.pages[i].0).font(.serif(.largeTitle)).foregroundStyle(Color.ink).appear(1, start)
                    Text(Self.pages[i].1).font(.body).lineSpacing(3).foregroundStyle(Color.soft).appear(2, start)
                }
                .padding(.horizontal, 28).padding(.vertical, 20).frame(maxWidth: 520, alignment: .leading)
            }
            .scrollBounceBehavior(.basedOnSize).frame(maxWidth: .infinity, maxHeight: height == .compact ? .infinity : 250)
            }
        }
    }

    private var dots: some View {
        HStack(spacing: 8) {
            ForEach(Self.pages.indices, id: \.self) { i in
                let near = max(0, 1 - abs(scroll - CGFloat(i)))
                Capsule().fill(Color.edge).overlay { Capsule().fill(Color.clay).opacity(near) }.frame(width: 8 + 21 * near, height: 8)
            }
        }
        .accessibilityElement().accessibilityLabel("Trang \(at + 1) trên \(Self.pages.count)")
    }
}

private struct Turn: ViewModifier {
    func body(content: Content) -> some View {
        if thu == 3 { content } else {
            content
            // Lật trang: hình trôi chậm hơn chữ nên trông có chiều sâu.
            .visualEffect { view, box in
                let off = box.frame(in: .scrollView).minX / max(1, box.size.width)
                return view.offset(x: -off * box.size.width * 0.45).scaleEffect(1 - min(1, abs(off)) * 0.18).opacity(1 - min(1, abs(off)))
            }
        }
    }
}
