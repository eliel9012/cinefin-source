import Foundation
import SwiftUI

// Target-exclusive visionOS Cinema controls. All mutation is delegated to the typed transition
// coordinator; this leaf only supplies SwiftUI's environment actions.
extension CustomPlayerChrome {
    #if DEBUG
    /// `--cinefin-probe-cinema`: enters the room once from the window chrome, then leaves it once
    /// from the room chrome, logging the player state at each edge.
    func runCinemaProbeStep() async {
        guard DebugCinefinCinemaProbe.itemID != nil else { return }
        if ProcessInfo.processInfo.arguments.contains("--cinefin-probe-quality-menu") {
            try? await Task.sleep(for: .seconds(10))
            revealChrome(keepVisible: true)
            selectedMenu = .quality
            return
        }
        let isOpen = cinemaSession.presentationState == .open
        guard isOpen ? !DebugCinefinCinemaProbe.didExit : !DebugCinefinCinemaProbe.didEnter else { return }
        if isOpen { DebugCinefinCinemaProbe.didExit = true } else { DebugCinefinCinemaProbe.didEnter = true }
        for _ in 0..<(isOpen ? 45 : 15) {
            try? await Task.sleep(for: .seconds(1))
            DebugCinefinCinemaProbe.log.notice("cinema.sample room=\(isOpen, privacy: .public) positionMs=\(scrubState.livePositionMs, privacy: .public) durationMs=\(scrubState.durationMs, privacy: .public)")
        }
        await toggleCinemaMode()
        DebugCinefinCinemaProbe.log.notice("cinema.toggled from_room=\(isOpen, privacy: .public) state=\(String(describing: cinemaSession.presentationState), privacy: .public)")
    }
    #endif

    func toggleCinemaMode() async {
        let coordinator = cinemaSession.transitionCoordinator
        switch coordinator.presentationState {
        case .closed:
            await coordinator.enter(
                openImmersiveSpace: {
                    switch await openImmersiveSpace(id: CustomCinemaMode.immersiveSpaceID) {
                    case .opened:
                        return .opened
                    case .userCancelled:
                        return .userCancelled
                    case .error:
                        return .failed
                    @unknown default:
                        return .failed
                    }
                },
                detachPlayerWindow: {
                    // Detach only after the generation-fenced open result succeeds. The same
                    // PlaybackController/AVPlayer remains retained by the Cinema session.
                    onClose?()
                    dismissWindow(id: CustomCinemaMode.mainWindowID)
                })
        case .open:
            guard let generation = coordinator.activeGeneration else { return }
            await coordinator.requestExit(
                generation: generation,
                request: .explicit(origin: cinemaSession.origin,
                                   hasCurrentItem: cinemaSession.item != nil),
                stageReturn: { cinemaSession.stageReturnItem(cinemaSession.item) },
                dismissImmersiveSpace: { await dismissImmersiveSpace() })
        case .inTransition:
            break
        }
    }
}

struct CinemaScreenAdjustmentView: View {
    let session: CustomCinemaSessionStore

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 10) {
                Picker("Room", selection: Binding(get: { session.roomStyle },
                                                  set: { session.selectRoomStyle($0) })) {
                    ForEach(CinemaRoomStyle.allCases) { style in
                        Text(style.label).tag(style)
                    }
                }
                .pickerStyle(.segmented)

                if session.roomStyle == .theater {
                    Picker("Seat", selection: Binding(get: { session.seat },
                                                      set: { session.selectSeat($0) })) {
                        ForEach(CinemaSeat.allCases) { seat in
                            Text(seat.label).tag(seat)
                        }
                    }
                    .pickerStyle(.segmented)

                    // CC BY requires the credit to stay with the model.
                    Text("Theater model by Comicaroid, CC BY 4.0")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 10) {
                    Button { session.applyReclinedScreenPreset() } label: {
                        Label("I'm reclined", systemImage: "chair.lounge")
                    }
                    .buttonStyle(.bordered)

                    Button { session.applyLyingDownScreenPreset() } label: {
                        Label("Lying down", systemImage: "bed.double")
                    }
                    .buttonStyle(.bordered)
                }

                Button { session.resetScreenAdjustment() } label: {
                    Label("Reset", systemImage: "arrow.counterclockwise")
                }
                .buttonStyle(.bordered)
            }

            adjustmentRow(title: String(localized: "Tilt"),
                          valueText: formatDegrees(session.screenAdjustment.pitchDegrees),
                          lowerLabel: String(localized: "Top away"),
                          lowerSystemImage: "arrow.up.backward",
                          upperLabel: String(localized: "Top toward"),
                          upperSystemImage: "arrow.down.forward",
                          lowerAction: { session.nudgeScreenAdjustment(pitchDegrees: -2) },
                          upperAction: { session.nudgeScreenAdjustment(pitchDegrees: 2) }) {
                Slider(value: pitchBinding,
                       in: Double(CustomCinemaScreenAdjustment.pitchDegreesRange.lowerBound)...Double(CustomCinemaScreenAdjustment.pitchDegreesRange.upperBound),
                       step: 1)
            }

            adjustmentRow(title: String(localized: "Height"),
                          valueText: formatMeters(session.screenAdjustment.verticalDeltaMeters),
                          lowerLabel: String(localized: "Lower"),
                          lowerSystemImage: "arrow.down",
                          upperLabel: String(localized: "Raise"),
                          upperSystemImage: "arrow.up",
                          lowerAction: { session.nudgeScreenAdjustment(verticalDeltaMeters: -0.10) },
                          upperAction: { session.nudgeScreenAdjustment(verticalDeltaMeters: 0.10) }) {
                Slider(value: heightBinding,
                       in: Double(CustomCinemaScreenAdjustment.verticalDeltaRange.lowerBound)...Double(CustomCinemaScreenAdjustment.verticalDeltaRange.upperBound),
                       step: 0.05)
            }

            adjustmentRow(title: String(localized: "Distance"),
                          valueText: formatMeters(session.screenAdjustment.distanceDeltaMeters),
                          lowerLabel: String(localized: "Closer"),
                          lowerSystemImage: "minus.magnifyingglass",
                          upperLabel: String(localized: "Farther"),
                          upperSystemImage: "plus.magnifyingglass",
                          lowerAction: { session.nudgeScreenAdjustment(distanceDeltaMeters: -0.25) },
                          upperAction: { session.nudgeScreenAdjustment(distanceDeltaMeters: 0.25) }) {
                Slider(value: distanceBinding,
                       in: Double(CustomCinemaScreenAdjustment.distanceDeltaRange.lowerBound)...Double(CustomCinemaScreenAdjustment.distanceDeltaRange.upperBound),
                       step: 0.05)
            }

        }
    }

    private var pitchBinding: Binding<Double> {
        Binding {
            Double(session.screenAdjustment.pitchDegrees)
        } set: { newValue in
            var next = session.screenAdjustment
            next.pitchDegrees = Float(newValue)
            session.updateScreenAdjustment(next)
        }
    }

    private var heightBinding: Binding<Double> {
        Binding {
            Double(session.screenAdjustment.verticalDeltaMeters)
        } set: { newValue in
            var next = session.screenAdjustment
            next.verticalDeltaMeters = Float(newValue)
            session.updateScreenAdjustment(next)
        }
    }

    private var distanceBinding: Binding<Double> {
        Binding {
            Double(session.screenAdjustment.distanceDeltaMeters)
        } set: { newValue in
            var next = session.screenAdjustment
            next.distanceDeltaMeters = Float(newValue)
            session.updateScreenAdjustment(next)
        }
    }

    private func adjustmentRow<Control: View>(title: String,
                                              valueText: String,
                                              lowerLabel: String,
                                              lowerSystemImage: String,
                                              upperLabel: String,
                                              upperSystemImage: String,
                                              lowerAction: @escaping () -> Void,
                                              upperAction: @escaping () -> Void,
                                              @ViewBuilder control: () -> Control) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title)
                    .font(.headline)
                Spacer()
                Text(valueText)
                    .font(.caption.monospacedDigit().weight(.semibold))
                    .foregroundStyle(.secondary)
            }

            HStack(spacing: 10) {
                Button(action: lowerAction) {
                    Label(lowerLabel, systemImage: lowerSystemImage)
                        .labelStyle(.iconOnly)
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.bordered)
                .accessibilityLabel(lowerLabel)

                control()

                Button(action: upperAction) {
                    Label(upperLabel, systemImage: upperSystemImage)
                        .labelStyle(.iconOnly)
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.bordered)
                .accessibilityLabel(upperLabel)
            }
        }
    }

    private func formatDegrees(_ value: Float) -> String {
        String(format: "%+.0f°", value)
    }

    private func formatMeters(_ value: Float) -> String {
        String(format: "%+.2fm", value)
    }
}
