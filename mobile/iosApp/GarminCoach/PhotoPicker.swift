import AVFoundation
import GarminCoachKit
import PhotosUI
import UIKit

// ADR 0029 section 6: food from a photo. The camera (UIImagePickerController, .camera) and the photo library (PHPickerViewController,
// which needs no permission: the system shows the picker out of process). Whatever the person picks (HEIC included) is drawn into a
// bitmap whose long edge is at most 1280 px, written as JPEG at quality 0.8 and handed to the shared code as base64. The shared code only
// knows the plain interface `SwiftPhotoPicker` (Kotlin, ScreenViewController.kt): camera available, camera access, pick, open settings.
// Nothing is written to disk: the bytes live in memory until the request is sent.

/// The longest edge, in pixels, of a photo that leaves the phone (ADR 0029 section 6; the server refuses more than 2048).
private let maxPhotoEdge: CGFloat = 1280
private let photoQuality: CGFloat = 0.8

/// A JPEG of [image] with its long edge at most [maxPhotoEdge] px, upright; nil when it cannot be encoded.
func photoJPEG(_ image: UIImage) -> Data? {
    let size = image.size
    guard size.width > 0, size.height > 0 else { return nil }
    let scale = min(1, maxPhotoEdge / max(size.width, size.height))
    let target = CGSize(width: (size.width * scale).rounded(), height: (size.height * scale).rounded())
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1 // pixels, not points
    format.opaque = true
    format.preferredRange = .standard
    let renderer = UIGraphicsImageRenderer(size: target, format: format)
    // Drawing applies the image's orientation, so a portrait camera shot is upright in the JPEG.
    let drawn = renderer.image { _ in image.draw(in: CGRect(origin: .zero, size: target)) }
    return drawn.jpegData(compressionQuality: photoQuality)
}

final class PhotoPickerImpl: NSObject, SwiftPhotoPicker {
    /// Kept alive while a picker is up (the delegates are weak in UIKit).
    private var session: PhotoSession?

    func cameraAvailable() -> Bool {
        UIImagePickerController.isSourceTypeAvailable(.camera)
    }

    func cameraAccess() -> String {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return "authorized"
        case .notDetermined: return "notDetermined"
        default: return "denied"
        }
    }

    func pick(source: String, onResult: @escaping (String, String) -> Void) {
        // One picker at a time.
        guard session == nil else { return }
        let finish: (String, String) -> Void = { [weak self] status, data in
            self?.session = nil
            onResult(status, data)
        }
        if source == "camera" {
            guard cameraAvailable() else { onResult("unreadable", ""); return }
            switch AVCaptureDevice.authorizationStatus(for: .video) {
            case .authorized:
                presentCamera(finish)
            case .notDetermined:
                AVCaptureDevice.requestAccess(for: .video) { [self] granted in
                    DispatchQueue.main.async { granted ? presentCamera(finish) : onResult("denied", "") }
                }
            default:
                onResult("denied", "")
            }
        } else {
            presentLibrary(finish)
        }
    }

    func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

    private func presentCamera(_ finish: @escaping (String, String) -> Void) {
        guard let top = topController() else { finish("unreadable", ""); return }
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.mediaTypes = ["public.image"]
        let session = PhotoSession(finish: finish)
        picker.delegate = session
        self.session = session
        top.present(picker, animated: true)
    }

    private func presentLibrary(_ finish: @escaping (String, String) -> Void) {
        guard let top = topController() else { finish("unreadable", ""); return }
        var configuration = PHPickerConfiguration()
        configuration.filter = .images
        configuration.selectionLimit = 1
        configuration.preferredAssetRepresentationMode = .current
        let picker = PHPickerViewController(configuration: configuration)
        let session = PhotoSession(finish: finish)
        picker.delegate = session
        self.session = session
        top.present(picker, animated: true)
    }

    private func topController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var top = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController
        while let next = top?.presentedViewController { top = next }
        return top
    }
}

/// The delegate of one camera or library session. Calls [finish] exactly once: "picked" with the base64 JPEG, "cancelled" or "unreadable".
final class PhotoSession: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate, PHPickerViewControllerDelegate {
    private let finish: (String, String) -> Void
    private var finished = false

    init(finish: @escaping (String, String) -> Void) {
        self.finish = finish
    }

    private func end(_ status: String, _ data: String) {
        DispatchQueue.main.async { [self] in
            guard !finished else { return }
            finished = true
            finish(status, data)
        }
    }

    /// Encodes off the main thread: a 12 MP photo takes a moment.
    private func encode(_ image: UIImage) {
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            if let data = photoJPEG(image) {
                end("picked", data.base64EncodedString())
            } else {
                end("unreadable", "")
            }
        }
    }

    // Camera
    func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
        let image = info[.originalImage] as? UIImage
        picker.dismiss(animated: true) { [self] in
            if let image { encode(image) } else { end("unreadable", "") }
        }
    }

    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
        picker.dismiss(animated: true) { [self] in end("cancelled", "") }
    }

    // Library
    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let provider = results.first?.itemProvider else { end("cancelled", ""); return }
        guard provider.canLoadObject(ofClass: UIImage.self) else { end("unreadable", ""); return }
        // `UIImage` loading decodes HEIC (and PNG, JPEG) to a bitmap; the JPEG comes from `photoJPEG`.
        provider.loadObject(ofClass: UIImage.self) { [self] object, _ in
            if let image = object as? UIImage { encode(image) } else { end("unreadable", "") }
        }
    }
}
