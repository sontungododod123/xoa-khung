import SwiftUI

@main
struct XoaKhungApp: App {
    @State private var model = AppModel()
    var body: some Scene { WindowGroup { RootView(model: model) } }
}

struct RootView: View {
    @Bindable var model: AppModel
    @Environment(\.scenePhase) private var scene
    @Namespace private var space

    var body: some View {
        ZStack {
            Color.paper.ignoresSafeArea()
            if model.welcomed {
                NavigationStack(path: $model.path) {
                    HomeView(model: model, space: space)
                        .navigationDestination(for: Route.self) { route in
                            switch route {
                            case .scan: ScanView(model: model, space: space)
                            case .editor: EditorView(model: model).navigationTransition(.zoom(sourceID: model.path.contains(.scan) ? model.item?.source.assetID ?? "" : "pick", in: space))
                            case .settings: SettingsView(model: model)
                            case .tips: TipsView()
                            }
                        }
                }
                .transition(.opacity)
            } else {
                WelcomeView(start: model.opened) { withAnimation(.smooth(duration: 0.5)) { model.welcomed = true } }
                    .transition(.asymmetric(insertion: .opacity, removal: .opacity.combined(with: .scale(scale: 0.94))))
            }
            SaveOverlay(model: model)
            ToastBar(model: model)
            if model.intro { Intro { model.opened = true } onEnd: { model.intro = false } }
        }
        .tint(.clay)
        .onAppear { model.theme.apply() }
        .onOpenURL { model.open($0) }
        .onChange(of: scene, initial: true) {
            guard scene == .active else { return }
            model.refresh()
            Task { await model.checkUpdate() }
        }
    }
}
