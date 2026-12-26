import AVFoundation
import UIKit

/// Full-screen front camera with an oval guide. Takes the photo by itself once one face is
/// in position.
final class FaceCameraViewController: UIViewController {

    private let camera = FaceCameraSession()
    private let scrim = CAShapeLayer()
    private let outline = CAShapeLayer()
    private let progressRing = CAShapeLayer()
    private let hintLabel = UILabel()
    private let closeButton = UIButton(type: .system)
    private var hintTop: NSLayoutConstraint?
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var finished = false

    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { .portrait }
    override var prefersStatusBarHidden: Bool { true }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let preview = AVCaptureVideoPreviewLayer(session: camera.session)
        preview.videoGravity = .resizeAspectFill
        view.layer.addSublayer(preview)
        previewLayer = preview

        scrim.fillRule = .evenOdd
        scrim.fillColor = UIColor(red: 15 / 255, green: 23 / 255, blue: 42 / 255, alpha: 0.7).cgColor
        view.layer.addSublayer(scrim)

        outline.fillColor = UIColor.clear.cgColor
        outline.strokeColor = UIColor.white.cgColor
        outline.lineWidth = 4
        view.layer.addSublayer(outline)

        progressRing.fillColor = UIColor.clear.cgColor
        progressRing.strokeColor = UIColor(red: 16 / 255, green: 185 / 255, blue: 129 / 255, alpha: 1).cgColor
        progressRing.lineWidth = 7
        progressRing.lineCap = .round
        progressRing.strokeEnd = 0
        view.layer.addSublayer(progressRing)

        hintLabel.text = FaceGuide.Hint.noFace.rawValue
        hintLabel.textColor = .white
        hintLabel.font = .systemFont(ofSize: 20, weight: .semibold)
        hintLabel.textAlignment = .center
        hintLabel.numberOfLines = 0
        hintLabel.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(hintLabel)

        closeButton.setImage(UIImage(systemName: "xmark"), for: .normal)
        closeButton.tintColor = .white
        closeButton.accessibilityLabel = "Close camera"
        closeButton.translatesAutoresizingMaskIntoConstraints = false
        closeButton.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)
        view.addSubview(closeButton)

        let top = hintLabel.topAnchor.constraint(equalTo: view.topAnchor)
        hintTop = top
        NSLayoutConstraint.activate([
            top,
            hintLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 24),
            hintLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -24),
            closeButton.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 8),
            closeButton.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 8),
            closeButton.widthAnchor.constraint(equalToConstant: 48),
            closeButton.heightAnchor.constraint(equalToConstant: 48)
        ])

        camera.onUpdate = { [weak self] result in self?.show(result) }
        camera.onFinish = { [weak self] outcome in
            self?.finish {
                switch outcome {
                case .detected(let payload):
                    FaceResults.detected(payload)
                case .failed(let message, let code):
                    FaceResults.failed(message, code: code)
                }
            }
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return }

        let width = min(size.width * 0.74, size.height * 0.42)
        let height = width * 1.35
        let oval = CGRect(
            x: (size.width - width) / 2,
            y: size.height * 0.43 - height / 2,
            width: width,
            height: height
        )

        let hole = UIBezierPath(rect: view.bounds)
        hole.append(UIBezierPath(ovalIn: oval))

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer?.frame = view.bounds
        scrim.path = hole.cgPath
        outline.path = UIBezierPath(ovalIn: oval).cgPath
        progressRing.path = Self.ovalFromTop(in: oval)
        CATransaction.commit()

        hintTop?.constant = oval.maxY + 28
        camera.setLayout(viewSize: size, oval: oval)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        UIApplication.shared.isIdleTimerDisabled = true
        camera.start()
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        UIApplication.shared.isIdleTimerDisabled = false
        camera.stop()
    }

    @objc private func closeTapped() {
        finish { FaceResults.cancelled() }
    }

    private func show(_ result: FaceGuide.Result) {
        guard !finished else { return }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        progressRing.strokeEnd = result.progress
        CATransaction.commit()

        if hintLabel.text != result.hint.rawValue {
            hintLabel.text = result.hint.rawValue
            UIAccessibility.post(notification: .announcement, argument: result.hint.rawValue)
        }
    }

    // Whichever comes first wins: a photo, the user closing the camera, or a failure
    private func finish(_ send: @escaping () -> Void) {
        guard !finished else { return }
        finished = true
        camera.stop()
        dismiss(animated: true, completion: send)
    }

    // An oval path that starts at the top and runs clockwise, so progress fills like a clock
    private static func ovalFromTop(in rect: CGRect) -> CGPath {
        var transform = CGAffineTransform(translationX: rect.midX, y: rect.midY)
            .scaledBy(x: rect.width / 2, y: rect.height / 2)
        let circle = UIBezierPath(
            arcCenter: .zero,
            radius: 1,
            startAngle: -.pi / 2,
            endAngle: .pi * 1.5,
            clockwise: true
        ).cgPath

        return circle.copy(using: &transform) ?? circle
    }

    // MARK: - Opening

    /// Asks for camera permission if needed, then opens the camera. Does nothing if it is
    /// already open. Must be called on the main thread.
    static func open() {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            presentCamera()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                DispatchQueue.main.async {
                    granted ? presentCamera() : permissionDenied()
                }
            }
        default:
            permissionDenied()
        }
    }

    private static func permissionDenied() {
        FaceResults.failed("Camera permission denied", code: "camera_permission_denied")
    }

    private static func presentCamera() {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first { $0.activationState == .foregroundActive } ?? scenes.first
        let window = scene?.windows.first { $0.isKeyWindow } ?? scene?.windows.first

        guard var top = window?.rootViewController else {
            FaceResults.failed("Could not open the camera", code: "camera_unavailable")
            return
        }

        while let presented = top.presentedViewController {
            if presented is FaceCameraViewController { return }

            // UIKit ignores presentations made while another screen is closing
            if presented.isBeingDismissed, let coordinator = presented.transitionCoordinator {
                coordinator.animate(alongsideTransition: nil) { _ in presentCamera() }
                return
            }
            top = presented
        }

        let controller = FaceCameraViewController()
        controller.modalPresentationStyle = .fullScreen
        top.present(controller, animated: true)
    }
}
