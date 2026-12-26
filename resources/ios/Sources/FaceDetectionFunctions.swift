import CoreImage
import Foundation
import UIKit
import Vision

enum FaceDetectionFunctions {

    /// Opens the full-screen camera. The result arrives as an event.
    class Open: BridgeFunction {

        func execute(parameters: [String: Any]) throws -> [String: Any] {
            DispatchQueue.main.async { FaceCameraViewController.open() }

            return BridgeResponse.success(data: ["started": true])
        }
    }

    /// Looks for faces in an existing image file, then deletes the file.
    class Detect: BridgeFunction {

        func execute(parameters: [String: Any]) throws -> [String: Any] {
            guard let path = parameters["path"] as? String,
                  let image = UIImage(contentsOfFile: path),
                  let cgImage = image.cgImage else {
                return BridgeResponse.error(code: "INVALID_IMAGE", message: "Image could not be loaded")
            }

            let orientation = CGImagePropertyOrientation(image.imageOrientation)

            DispatchQueue.global(qos: .userInitiated).async {
                let request = VNDetectFaceLandmarksRequest()
                let handler = VNImageRequestHandler(cgImage: cgImage, orientation: orientation, options: [:])

                do {
                    try handler.perform([request])
                    let faces = (request.results as? [VNFaceObservation]) ?? []

                    // Upright image, matching the coordinates Vision reports
                    let upright = CIImage(cgImage: cgImage).oriented(orientation)
                    let payload = FaceResults.payload(for: faces, in: upright, using: CIContext())

                    Self.deletePhoto(at: path)
                    FaceResults.detected(payload)
                } catch {
                    Self.deletePhoto(at: path)
                    FaceResults.failed(error.localizedDescription)
                }
            }

            return BridgeResponse.success(data: ["started": true])
        }

        // Runs before the event is sent, so the photo is gone by the time PHP hears about it
        private static func deletePhoto(at path: String) {
            do {
                try FileManager.default.removeItem(atPath: path)
            } catch {
                print("FaceDetection: could not delete the original photo: \(error.localizedDescription)")
            }
        }
    }
}

// Camera photos are often rotated; map UIKit orientation to Vision's
extension CGImagePropertyOrientation {
    init(_ o: UIImage.Orientation) {
        switch o {
        case .up: self = .up
        case .down: self = .down
        case .left: self = .left
        case .right: self = .right
        case .upMirrored: self = .upMirrored
        case .downMirrored: self = .downMirrored
        case .leftMirrored: self = .leftMirrored
        case .rightMirrored: self = .rightMirrored
        @unknown default: self = .up
        }
    }
}
