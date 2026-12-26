import AVFoundation
import CoreImage
import Foundation
import Vision

/// Runs the front camera and looks for a face in every frame. The photo is a camera frame
/// kept in memory; nothing is written to disk.
///
/// All mutable state is only touched on `queue`. Both callbacks arrive on the main thread.
final class FaceCameraSession: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate {

    enum Outcome {
        case detected([String: Any])
        case failed(message: String, code: String)
    }

    let session = AVCaptureSession()
    var onUpdate: ((FaceGuide.Result) -> Void)?
    var onFinish: ((Outcome) -> Void)?

    private let queue = DispatchQueue(label: "com.hiotechnologies.facedetection.camera")
    private let context = CIContext()
    private var guide = FaceGuide()
    private var viewSize = CGSize.zero
    private var oval = CGRect.zero
    private var configured = false
    private var finished = false
    private var consecutiveErrors = 0

    func setLayout(viewSize: CGSize, oval: CGRect) {
        queue.async {
            self.viewSize = viewSize
            self.oval = oval
        }
    }

    func start() {
        queue.async {
            guard !self.finished else { return }

            if !self.configured {
                guard self.configure() else {
                    self.finish(.failed(message: "Could not start the camera", code: "camera_unavailable"))
                    return
                }
                self.configured = true
            }

            if !self.session.isRunning {
                self.session.startRunning()
            }
        }
    }

    func stop() {
        queue.async {
            if self.session.isRunning {
                self.session.stopRunning()
            }
        }
    }

    private func configure() -> Bool {
        guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .front),
              let input = try? AVCaptureDeviceInput(device: camera) else {
            return false
        }

        session.beginConfiguration()
        defer { session.commitConfiguration() }

        if session.canSetSessionPreset(.hd1280x720) {
            session.sessionPreset = .hd1280x720
        }

        let output = AVCaptureVideoDataOutput()
        output.alwaysDiscardsLateVideoFrames = true
        output.setSampleBufferDelegate(self, queue: queue)

        guard session.canAddInput(input), session.canAddOutput(output) else { return false }
        session.addInput(input)
        session.addOutput(output)

        // Deliver upright, unmirrored frames
        guard let connection = output.connection(with: .video),
              connection.isVideoRotationAngleSupported(90) else {
            return false
        }
        connection.videoRotationAngle = 90
        if connection.isVideoMirroringSupported {
            connection.automaticallyAdjustsVideoMirroring = false
            connection.isVideoMirrored = false
        }

        return true
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard !finished, oval.width > 0,
              let pixels = CMSampleBufferGetImageBuffer(sampleBuffer) else {
            return
        }

        let request = VNDetectFaceRectanglesRequest()
        do {
            try VNImageRequestHandler(cvPixelBuffer: pixels, orientation: .up, options: [:]).perform([request])
            consecutiveErrors = 0
        } catch {
            // One bad frame is harmless; give up only if detection keeps failing
            consecutiveErrors += 1
            if consecutiveErrors >= 10 {
                finish(.failed(message: "Face detection failed", code: "detection_failed"))
            }
            return
        }

        // Ignore tiny faces in the background
        let faces = (request.results ?? []).filter { $0.boundingBox.width >= 0.15 }
        let frame = CGSize(width: CVPixelBufferGetWidth(pixels), height: CVPixelBufferGetHeight(pixels))

        let candidates = faces.map { face in
            FaceGuide.Candidate(
                box: FaceGuide.toScreen(face.boundingBox, frame: frame, view: viewSize),
                yaw: FaceResults.degrees(face.yaw),
                roll: FaceResults.degrees(face.roll)
            )
        }

        let result = guide.update(faces: candidates, oval: oval, now: ProcessInfo.processInfo.systemUptime)
        DispatchQueue.main.async { self.onUpdate?(result) }

        if result.capture {
            let image = CIImage(cvPixelBuffer: pixels)
            finish(.detected(FaceResults.payload(for: faces, in: image, using: context)))
        }
    }

    /// Must be called on `queue`.
    private func finish(_ outcome: Outcome) {
        guard !finished else { return }
        finished = true
        DispatchQueue.main.async { self.onFinish?(outcome) }
    }
}
