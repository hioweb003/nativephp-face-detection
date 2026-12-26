package com.hiotechnologies.plugins.facedetection

import kotlin.math.abs
import kotlin.math.max

/** Decides what to tell the user, and when to take the photo. Has no Android dependencies. */
internal class FaceGuide {

    enum class Hint(val text: String) {
        NO_FACE("Put your face inside the oval"),
        MULTIPLE_FACES("Only one person at a time"),
        MOVE_CLOSER("Move closer"),
        MOVE_BACK("Move back a little"),
        CENTER_FACE("Center your face in the oval"),
        LOOK_STRAIGHT("Look straight at the camera"),
        OPEN_EYES("Keep your eyes open"),
        HOLD_STILL("Perfect, hold still")
    }

    data class Oval(val centerX: Float, val centerY: Float, val width: Float, val height: Float)

    /** Face position in screen coordinates; angles in degrees; eyes 0 to 1, or null if unknown. */
    data class Candidate(
        val centerX: Float,
        val centerY: Float,
        val width: Float,
        val yaw: Float,
        val roll: Float,
        val leftEyeOpen: Float? = null,
        val rightEyeOpen: Float? = null
    )

    data class Result(val hint: Hint, val progress: Float, val capture: Boolean)

    private var goodSince: Long? = null
    private var lastGood = 0L

    fun update(faces: List<Candidate>, oval: Oval, nowMs: Long): Result {
        val hint = hintFor(faces, oval)

        if (hint != Hint.HOLD_STILL) {
            // A blink or one shaky frame should not restart the countdown
            if (nowMs - lastGood > GRACE_MS) goodSince = null
            return Result(hint, progress(nowMs), capture = false)
        }

        // Frames can stop for a while, e.g. when the app is in the background
        if (nowMs - lastGood > GRACE_MS) goodSince = null
        lastGood = nowMs
        if (goodSince == null) goodSince = nowMs

        val progress = progress(nowMs)
        return Result(hint, progress, capture = progress >= 1f)
    }

    private fun progress(nowMs: Long): Float =
        goodSince?.let { ((nowMs - it).toFloat() / HOLD_MS).coerceIn(0f, 1f) } ?: 0f

    private fun hintFor(faces: List<Candidate>, oval: Oval): Hint {
        if (faces.isEmpty()) return Hint.NO_FACE
        if (faces.size > 1) return Hint.MULTIPLE_FACES

        val face = faces.first()
        val size = face.width / oval.width

        return when {
            size < 0.55f -> Hint.MOVE_CLOSER
            size > 1.1f -> Hint.MOVE_BACK
            abs(face.centerX - oval.centerX) > oval.width * 0.15f ||
                abs(face.centerY - oval.centerY) > oval.height * 0.15f -> Hint.CENTER_FACE
            abs(face.yaw) > 15f || abs(face.roll) > 15f -> Hint.LOOK_STRAIGHT
            (face.leftEyeOpen ?: 1f) < 0.4f || (face.rightEyeOpen ?: 1f) < 0.4f -> Hint.OPEN_EYES
            else -> Hint.HOLD_STILL
        }
    }

    companion object {
        const val HOLD_MS = 1000L
        const val GRACE_MS = 300L

        /**
         * Maps a face from an upright camera frame to a mirrored preview that fills the screen.
         * Returns its center x, center y and width.
         */
        fun toScreen(
            centerX: Float, centerY: Float, width: Float,
            frameWidth: Float, frameHeight: Float,
            viewWidth: Float, viewHeight: Float
        ): Triple<Float, Float, Float> {
            val scale = max(viewWidth / frameWidth, viewHeight / frameHeight)
            val x = (centerX - frameWidth / 2) * scale
            val y = (centerY - frameHeight / 2) * scale

            return Triple(viewWidth / 2 - x, viewHeight / 2 + y, width * scale)
        }
    }
}
