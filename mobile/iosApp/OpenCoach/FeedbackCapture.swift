import OpenCoachKit
import SwiftUI
import UIKit

// ADR 0032 section 12: a screenshot the person takes with the phone's buttons offers "Feedback geven met deze screenshot?".
//
// Swift does two things here: it draws the key window when the system says a screenshot was taken (`snapshot`, before the bar exists, so the
// bar is never in the picture) and it shows the bar. Everything else (whether a capture is wanted, the 8 seconds, replacing, dropping, the
// page, attaching to the form) is the shared `FeedbackStore` (Kotlin). The capture is never written anywhere: no file, no Photos, no defaults.
// No permission is involved (`userDidTakeScreenshotNotification` needs none).
//
// The bar lives in its own passthrough UIWindow above the app window, so it shows over an open sheet as well as over the tab bar.

enum FeedbackCapture {
    /// The key window of the foreground scene, drawn as it is on screen now, as a pixel-sized image (scale 1) so `photoJPEG` (ADR 0029) cuts
    /// it to at most 1280 px on the long edge. The bar's own window is never the one drawn. Nil when there is nothing to draw.
    @MainActor
    static func snapshot() -> UIImage? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
        let windows = (scene?.windows ?? []).filter { !($0 is CapturePassthroughWindow) }
        guard let window = windows.first(where: { $0.isKeyWindow }) ?? windows.first else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.opaque = true
        format.preferredRange = .standard
        let renderer = UIGraphicsImageRenderer(bounds: window.bounds, format: format)
        var drawnOK = false
        let drawn = renderer.image { _ in
            drawnOK = window.drawHierarchy(in: window.bounds, afterScreenUpdates: false)
        }
        // A failed draw is a blank picture: no offer.
        guard drawnOK else { return nil }
        // Pixels, not points: photoJPEG reads `size` as pixels.
        guard let cg = drawn.cgImage else { return nil }
        return UIImage(cgImage: cg, scale: 1, orientation: .up)
    }
}

/// A window that only catches touches on the bar itself: everywhere else the touch goes through to the app (and its sheet) below. The bar's
/// frame is measured by the bar view (window coordinates), so this does not depend on how SwiftUI hit-tests its empty areas.
final class CapturePassthroughWindow: UIWindow {
    var barFrame: CGRect = .zero

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard barFrame.contains(point) else { return nil }
        return super.hitTest(point, with: event)
    }
}

/// What the bar shows and does; the controller fills it in on each show (the language may have changed since the last one).
final class CaptureBarModel: ObservableObject {
    @Published var prompt = ""
    @Published var notNow = ""
    @Published var accept = ""
    /// #92: the shell's tint (`ShellBus.tint`: the accent for dark, Increase Contrast and the app's large-text switch), not the asset's.
    @Published var tint = Color.accentColor
    var onNotNow: () -> Void = {}
    var onAccept: () -> Void = {}
    /// The bar's frame in window coordinates, reported by the view; the window uses it to decide which touches are the bar's.
    var onBarFrame: (CGRect) -> Void = { _ in }
}

/// The bar: the question and two buttons, at the bottom above the tab bar. Wraps at large text (no fixed height); targets are at least 44 pt.
struct FeedbackCaptureBar: View {
    @ObservedObject var model: CaptureBarModel

    var body: some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)
            VStack(alignment: .leading, spacing: 12) {
                Text(model.prompt)
                    .font(.subheadline.weight(.semibold))
                    .fixedSize(horizontal: false, vertical: true)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) { notNowButton; acceptButton }
                    VStack(spacing: 8) { acceptButton; notNowButton }
                }
            }
            .padding(16)
            .frame(maxWidth: 520, alignment: .leading)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .shadow(color: .black.opacity(0.15), radius: 12, y: 4)
            // The window's own coordinates (the window fills the screen), so the passthrough window can test a touch against it.
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { model.onBarFrame($0) }
            .padding(.horizontal, 16)
            // Above the tab bar (about 49 pt plus the home indicator, which the window's safe area already keeps clear).
            .padding(.bottom, 64)
            .accessibilityElement(children: .contain)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .tint(model.tint)
    }

    // The tap target is the button itself: the label carries the 44 pt minimum height inside the button style (a frame outside it would only
    // add empty space around a smaller button), and `.controlSize(.large)` is the system's own comfortable size.
    private var notNowButton: some View {
        Button { model.onNotNow() } label: {
            Text(model.notNow).frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.bordered)
        .controlSize(.large)
    }

    private var acceptButton: some View {
        Button { model.onAccept() } label: {
            Text(model.accept).frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
    }
}

/// Shows and hides the bar window. One instance for the app; the Shell calls it from the shared store's `offered` flag.
@MainActor
final class FeedbackCaptureBarController {
    static let shared = FeedbackCaptureBarController()
    private let model = CaptureBarModel()
    private var window: CapturePassthroughWindow?

    var isShowing: Bool { window != nil }

    /// Shows the bar (or only updates its words when it already shows: a replaced capture keeps the window). The words come from Kotlin
    /// (`ShellWords`): `feedbackCapturePrompt`, `feedbackCaptureNotNow` and `feedbackTitle` for the primary button.
    func show(words: [String: String], tint: Color, onNotNow: @escaping () -> Void, onAccept: @escaping () -> Void) {
        model.tint = tint
        model.prompt = words["feedbackCapturePrompt"] ?? ""
        model.notNow = words["feedbackCaptureNotNow"] ?? ""
        model.accept = words["feedbackTitle"] ?? ""
        model.onNotNow = onNotNow
        model.onAccept = onAccept
        guard window == nil else { return }
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        // No scene to show it in: the offer cannot be answered, so it is dropped (the store's flag goes false, the capture is let go).
        guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first else { onNotNow(); return }
        let host = UIHostingController(rootView: FeedbackCaptureBar(model: model))
        host.view.backgroundColor = .clear
        let w = CapturePassthroughWindow(windowScene: scene)
        w.rootViewController = host
        w.backgroundColor = .clear
        model.onBarFrame = { [weak w] frame in w?.barFrame = frame }
        // Above the app window and everything presented from it (sheets, and the system's dialogs, which are presented inside the app's
        // window too): the Shell therefore drops the offer before it shows a confirmation dialog (ADR 0032 §12.8). Below the keyboard window.
        w.windowLevel = UIWindow.Level.normal + 1
        w.isHidden = false
        window = w
        // Polite to VoiceOver: queued behind what is being read, it does not interrupt and does not move the focus.
        let announcement = NSAttributedString(
            string: model.prompt,
            attributes: [.accessibilitySpeechQueueAnnouncement: true]
        )
        UIAccessibility.post(notification: .announcement, argument: announcement)
    }

    func hide() {
        // The closures go with the window: a button of a window that is gone can reach nothing.
        model.onAccept = {}
        model.onNotNow = {}
        model.onBarFrame = { _ in }
        guard let w = window else { return }
        w.isHidden = true
        w.rootViewController = nil
        window = nil
    }
}
