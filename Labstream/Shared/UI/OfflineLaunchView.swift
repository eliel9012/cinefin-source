#if !os(tvOS)
import SwiftUI

/// Restricted cold-launch surface shown only when saved credentials were preserved after a
/// transient restore failure and at least one completed local media file still exists.
struct OfflineLaunchView: View {
    let runtime: AppRuntime

    @State private var reconnecting = false
    @State private var showingSignIn = false
    @State private var showingSettings = false
    @Environment(\.scenePhase) private var scenePhase
    #if os(macOS)
    @State private var macPlayerPresenter = MacPlayerPresentationStore()
    #endif

    private var appModel: AppModel { runtime.appModel }
    private var authManager: AuthManager { runtime.authManager }
    private var downloadManager: DownloadManager { runtime.downloadManager }

    var body: some View {
        presentedContent
            .environment(appModel)
            .environment(downloadManager)
            .environment(runtime.musicPlayer)
            .environment(\.artworkPipeline, runtime.artworkPipeline)
            .environment(\.artworkShimmerClock, runtime.artworkShimmerClock)
            .sheet(isPresented: $showingSignIn) {
                LoginView(authManager: authManager)
                    .environment(appModel)
            }
            .sheet(isPresented: $showingSettings) {
                NavigationStack {
                    SettingsView(authManager: authManager,
                                 catalogRepository: runtime.libraryCatalogRepository)
                }
                .environment(appModel)
                .environment(downloadManager)
                .environment(runtime.musicPlayer)
                .environment(\.artworkPipeline, runtime.artworkPipeline)
                .environment(\.artworkShimmerClock, runtime.artworkShimmerClock)
            }
            .accessibilityIdentifier("labstream.offline-launch.root")
            // A server outage (for example a reverse proxy answering 502) usually clears on its
            // own; keep probing while the app is active so the full browse UI comes back
            // without the user having to find Reconnect.
            .task(id: scenePhase == .active) {
                guard scenePhase == .active else { return }
                await autoReconnect()
            }
    }

    @ViewBuilder
    private var presentedContent: some View {
        #if os(macOS)
        ZStack {
            offlineNavigation
            if let presentation = macPlayerPresenter.presentation {
                presentation.content
                    .id(presentation.contentID)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.black)
                    .ignoresSafeArea()
                    .zIndex(10)
            }
        }
        .environment(\.macPlayerPresentationStore, macPlayerPresenter)
        #else
        offlineNavigation
        #endif
    }

    private var offlineNavigation: some View {
        NavigationStack {
            // The banner insets the content, not the NavigationStack: on visionOS an inset outside
            // the stack is never drawn, which left no visible explanation or Reconnect button.
            #if os(visionOS)
            OfflineLibraryView(manager: downloadManager, focusedRatingKey: .constant(nil))
                .safeAreaInset(edge: .top) { offlineStatusBanner }
                .toolbar { launchToolbar }
            #else
            OfflineLibraryView(manager: downloadManager)
                .safeAreaInset(edge: .top) { offlineStatusBanner }
                .toolbar { launchToolbar }
            #endif
        }
    }

    private var offlineStatusBanner: some View {
        HStack(spacing: 12) {
            Image(systemName: "wifi.slash")
            VStack(alignment: .leading, spacing: 2) {
                Text("Offline mode")
                    .font(.headline)
                Text("Your server could not be reached. Completed downloads remain available.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Button(reconnecting ? String(localized: "Connecting…") : String(localized: "Reconnect")) {
                reconnect()
            }
            .buttonStyle(.borderedProminent)
            .disabled(reconnecting)
        }
        .padding(.horizontal)
        .padding(.vertical, 10)
        .background(.regularMaterial)
    }

    @ToolbarContentBuilder
    private var launchToolbar: some ToolbarContent {
        ToolbarItemGroup {
            Button {
                showingSignIn = true
            } label: {
                Label("Sign In", systemImage: "person.crop.circle")
            }
            Button {
                showingSettings = true
            } label: {
                Label("Settings", systemImage: "gearshape")
            }
        }
    }

    private func reconnect() {
        Task { @MainActor in await attemptReconnect() }
    }

    private func attemptReconnect() async {
        guard !reconnecting else { return }
        reconnecting = true
        _ = await authManager.restoreSession()
        reconnecting = false
    }

    /// Retries with backoff (5 s doubling to 60 s). Skipped while Sign In is open, because a
    /// restore cancels a pending login.
    private func autoReconnect() async {
        var delay: Duration = .seconds(5)
        while !Task.isCancelled {
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled else { return }
            if !showingSignIn { await attemptReconnect() }
            delay = min(delay * 2, .seconds(60))
        }
    }
}
#endif
