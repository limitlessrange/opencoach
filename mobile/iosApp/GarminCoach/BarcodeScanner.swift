import AVFoundation
import GarminCoachKit
import UIKit
import VisionKit

// ADR 0022 food.md 4.4: the barcode scanner. VisionKit's DataScannerViewController, full screen, Annuleren top-leading, the hint at the
// bottom; the first recognised EAN/UPC ends it and goes back to the shared code, which looks the product up. The shared code only
// knows the plain interface `SwiftBarcodeScanner` (Kotlin, ScreenViewController.kt): supported, camera access, scan, open settings.

final class ScannerImpl: NSObject, SwiftBarcodeScanner {
    // The shared code calls these on the main thread; VisionKit's class properties are main-actor isolated.
    func isSupported() -> Bool {
        MainActor.assumeIsolated { DataScannerViewController.isSupported }
    }

    func cameraAccess() -> String {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return "authorized"
        case .notDetermined: return "notDetermined"
        default: return "denied"
        }
    }

    func scan(onResult: @escaping (String?) -> Void) {
        let present = { [self] in
            MainActor.assumeIsolated {
                // `isAvailable` is false when the camera is restricted or its access is off: the same "not allowed" as a refusal.
                guard DataScannerViewController.isSupported, DataScannerViewController.isAvailable, let top = topController() else {
                    onResult(nil)
                    return
                }
                let controller = ScannerController(onResult: onResult)
                let nav = UINavigationController(rootViewController: controller)
                nav.modalPresentationStyle = .fullScreen
                top.present(nav, animated: true)
            }
        }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            present()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                DispatchQueue.main.async { granted ? present() : onResult(nil) }
            }
        default:
            onResult(nil)
        }
    }

    func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

    private func topController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var top = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController
        while let next = top?.presentedViewController { top = next }
        return top
    }
}

/// The scanner screen: the camera, a hint, "Annuleren". Calls [onResult] exactly once: the code, or "" when closed.
final class ScannerController: UIViewController, DataScannerViewControllerDelegate {
    private let onResult: (String?) -> Void
    private var finished = false
    private let scanner = DataScannerViewController(
        recognizedDataTypes: [.barcode(symbologies: [.ean13, .ean8, .upce])],
        qualityLevel: .balanced,
        recognizesMultipleItems: false,
        isHighFrameRateTrackingEnabled: false,
        isPinchToZoomEnabled: true,
        isGuidanceEnabled: false,
        isHighlightingEnabled: true
    )

    init(onResult: @escaping (String?) -> Void) {
        self.onResult = onResult
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        let words = ScreenViewControllerKt.ShellWords()
        view.backgroundColor = .black
        title = words["foodScanTitle"]
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: words["foodCancel"], style: .plain, target: self, action: #selector(cancel))
        addChild(scanner)
        scanner.view.frame = view.bounds
        scanner.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(scanner.view)
        scanner.didMove(toParent: self)
        scanner.delegate = self

        let hint = UILabel()
        hint.text = words["foodScanHint"]
        hint.textColor = .white
        hint.numberOfLines = 0
        hint.textAlignment = .center
        hint.font = .preferredFont(forTextStyle: .body)
        hint.adjustsFontForContentSizeCategory = true
        hint.translatesAutoresizingMaskIntoConstraints = false
        let backing = UIView()
        backing.backgroundColor = UIColor.black.withAlphaComponent(0.55)
        backing.layer.cornerRadius = 14
        backing.translatesAutoresizingMaskIntoConstraints = false
        backing.addSubview(hint)
        view.addSubview(backing)
        NSLayoutConstraint.activate([
            hint.topAnchor.constraint(equalTo: backing.topAnchor, constant: 12),
            hint.bottomAnchor.constraint(equalTo: backing.bottomAnchor, constant: -12),
            hint.leadingAnchor.constraint(equalTo: backing.leadingAnchor, constant: 16),
            hint.trailingAnchor.constraint(equalTo: backing.trailingAnchor, constant: -16),
            backing.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 20),
            backing.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -20),
            backing.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -24),
        ])
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        // A scanner that cannot start (the camera is busy or went away) ends like a camera that is not allowed: the shared code says so.
        do { try scanner.startScanning() } catch { finish(nil) }
    }

    @objc private func cancel() { finish("") }

    func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
        for item in addedItems {
            if case .barcode(let barcode) = item, let code = barcode.payloadStringValue, !code.isEmpty {
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                finish(code)
                return
            }
        }
    }

    private func finish(_ code: String?) {
        guard !finished else { return }
        finished = true
        scanner.stopScanning()
        dismiss(animated: true) { [onResult] in onResult(code) }
    }
}
