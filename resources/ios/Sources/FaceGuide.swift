import CoreGraphics
import Foundation

/// Decides what to tell the user, and when to take the photo. Same rules as FaceGuide.kt.
struct FaceGuide {

    enum Hint: String {
        case noFace = "Put your face inside the oval"
        case multipleFaces = "Only one person at a time"
        case moveCloser = "Move closer"
        case moveBack = "Move back a little"
        case centerFace = "Center your face in the oval"
        case lookStraight = "Look straight at the camera"
        case holdStill = "Perfect, hold still"
    }

    /// Face box in screen coordinates; angles in degrees.
    struct Candidate {
        let box: CGRect
        let yaw: Double
        let roll: Double
    }

    struct Result {
        let hint: Hint
        let progress: CGFloat
        let capture: Bool
    }

    private static let hold: TimeInterval = 1.0
    private static let grace: TimeInterval = 0.3

    private var goodSince: TimeInterval?
    private var lastGood: TimeInterval = 0

    mutating func update(faces: [Candidate], oval: CGRect, now: TimeInterval) -> Result {
        let hint = Self.hint(for: faces, oval: oval)

        // One shaky frame should not restart the countdown, but a longer gap should
        if now - lastGood > Self.grace {
            goodSince = nil
        }

        guard hint == .holdStill else {
            return Result(hint: hint, progress: progress(at: now), capture: false)
        }

        lastGood = now
        if goodSince == nil {
            goodSince = now
        }

        let value = progress(at: now)
        return Result(hint: hint, progress: value, capture: value >= 1)
    }

    private func progress(at now: TimeInterval) -> CGFloat {
        guard let start = goodSince else { return 0 }
        return CGFloat(min(1, max(0, (now - start) / Self.hold)))
    }

    private static func hint(for faces: [Candidate], oval: CGRect) -> Hint {
        guard let face = faces.first else { return .noFace }
        guard faces.count == 1 else { return .multipleFaces }

        let size = face.box.width / oval.width
        if size < 0.55 { return .moveCloser }
        if size > 1.1 { return .moveBack }

        if abs(face.box.midX - oval.midX) > oval.width * 0.15
            || abs(face.box.midY - oval.midY) > oval.height * 0.15 {
            return .centerFace
        }

        if abs(face.yaw) > 15 || abs(face.roll) > 15 { return .lookStraight }

        return .holdStill
    }

    /// Maps a Vision box (0 to 1, bottom-left origin) from an upright camera frame to a
    /// mirrored preview that fills the screen (top-left origin).
    static func toScreen(_ box: CGRect, frame: CGSize, view: CGSize) -> CGRect {
        let scale = max(view.width / frame.width, view.height / frame.height)
        let width = box.width * frame.width * scale
        let height = box.height * frame.height * scale
        let midX = view.width / 2 - (box.midX - 0.5) * frame.width * scale
        let midY = view.height / 2 - (box.midY - 0.5) * frame.height * scale

        return CGRect(x: midX - width / 2, y: midY - height / 2, width: width, height: height)
    }
}
