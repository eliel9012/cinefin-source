import SwiftUI

/// SwiftUI twin of the iPhone/iPad launch screen (`UILaunchScreen` in Config/Info.plist):
/// the same `LaunchLogo` centered on `LaunchBackground`, drawn over the first frame and then
/// faded out. Without it the static launch image cuts straight to the sign-in or browse UI.
///
/// It never delays the app: the content underneath is already live and receives touches from the
/// first frame (the overlay ignores hit testing), and the whole hand-off takes about half a second.
struct LaunchSplashOverlay: ViewModifier {
    @State private var isVisible = true

    func body(content: Content) -> some View {
        content.overlay {
            if isVisible {
                ZStack {
                    Color("LaunchBackground")
                    // Not resizable: the launch screen draws the image at its point size, centered
                    // in the full screen ignoring safe areas, so the overlay must do the same.
                    Image("LaunchLogo")
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .accessibilityHidden(true)
                .transition(.opacity)
                .task {
                    try? await Task.sleep(for: .milliseconds(250))
                    withAnimation(.easeOut(duration: 0.3)) { isVisible = false }
                }
            }
        }
    }
}

extension View {
    func launchSplashOverlay() -> some View {
        modifier(LaunchSplashOverlay())
    }
}
