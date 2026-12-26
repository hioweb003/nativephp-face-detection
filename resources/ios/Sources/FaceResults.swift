import CoreImage
import Foundation
import UIKit
import Vision

/// Builds the event payloads and sends them to PHP.
enum FaceResults {

    // Longest side of the returned face image; keeps the event payload small
    private static let maxFaceSize: CGFloat = 800

    /// `image` must be upright, matching the faces' bounding boxes.
    static func payload(for faces: [VNFaceObservation], in image: CIImage, using context: CIContext) -> [String: Any] {
        let list: [[String: Any]] = faces.map { face in
            let faceImage: Any = encodeFace(face, from: image, using: context) ?? NSNull()

            return [
                "headAngleY": degrees(face.yaw),
                "headAngleZ": degrees(face.roll),
                "confidence": Double(face.confidence),
                "leftEyeOpen": -1,
                "rightEyeOpen": -1,
                "smiling": -1,
                "image": faceImage
            ]
        }

        return ["count": faces.count, "faces": list]
    }

    static func degrees(_ radians: NSNumber?) -> Double {
        (radians?.doubleValue ?? 0) * 180 / .pi
    }

    static func detected(_ payload: [String: Any]) {
        send("FacesDetected", payload)
    }

    static func failed(_ message: String, code: String = "detection_failed") {
        send("FaceDetectionFailed", ["message": message, "code": code])
    }

    static func cancelled() {
        send("FaceDetectionCancelled", ["cancelled": true])
    }

    private static func send(_ event: String, _ payload: [String: Any]) {
        DispatchQueue.main.async {
            LaravelBridge.shared.send?("Hiotech\\FaceDetection\\Events\\" + event, payload)
        }
    }

    // The face plus a 20% margin as a base64 JPEG, built in memory; nil if encoding failed
    private static func encodeFace(_ face: VNFaceObservation, from image: CIImage, using context: CIContext) -> String? {
        // Vision and Core Image both use a bottom-left origin, so no flipping is needed
        let box = VNImageRectForNormalizedRect(
            face.boundingBox,
            Int(image.extent.width),
            Int(image.extent.height)
        )
        let rect = box
            .insetBy(dx: -box.width * 0.2, dy: -box.height * 0.2)
            .offsetBy(dx: image.extent.minX, dy: image.extent.minY)
            .integral
            .intersection(image.extent)

        guard !rect.isEmpty, let crop = context.createCGImage(image, from: rect) else {
            return nil
        }

        let scale = min(1, maxFaceSize / max(rect.width, rect.height))
        let size = CGSize(
            width: max(1, (rect.width * scale).rounded()),
            height: max(1, (rect.height * scale).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        let data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { _ in
            UIImage(cgImage: crop).draw(in: CGRect(origin: .zero, size: size))
        }

        return data.isEmpty ? nil : data.base64EncodedString()
    }
}
