package com.hiotechnologies.plugins.facedetection

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.face.Face
import com.nativephp.mobile.utils.NativeActionCoordinator
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Builds the event payloads and sends them to PHP. */
internal object FaceResults {

    // Longest side of the returned face image; keeps the event payload small
    private const val MAX_FACE_SIZE = 800

    private const val EVENTS = "Hiotech\\FaceDetection\\Events\\"

    /** [bitmap] must be upright, matching the faces' bounding boxes. */
    fun payload(bitmap: Bitmap, faces: List<Face>): JSONObject {
        val list = JSONArray()
        faces.forEach { f ->
            list.put(JSONObject().apply {
                put("leftEyeOpen", (f.leftEyeOpenProbability ?: -1f).toDouble())
                put("rightEyeOpen", (f.rightEyeOpenProbability ?: -1f).toDouble())
                put("smiling", (f.smilingProbability ?: -1f).toDouble())
                put("headAngleY", f.headEulerAngleY.toDouble())
                put("headAngleZ", f.headEulerAngleZ.toDouble())
                put("width", f.boundingBox.width())
                put("height", f.boundingBox.height())
                put("image", encodeFace(bitmap, f.boundingBox) ?: JSONObject.NULL)
            })
        }

        return JSONObject().put("count", faces.size).put("faces", list)
    }

    fun detected(activity: FragmentActivity, payload: JSONObject) =
        dispatch(activity, "FacesDetected", payload)

    fun failed(activity: FragmentActivity, message: String, code: String = "detection_failed") =
        dispatch(activity, "FaceDetectionFailed", JSONObject().put("message", message).put("code", code))

    fun cancelled(activity: FragmentActivity) =
        dispatch(activity, "FaceDetectionCancelled", JSONObject().put("cancelled", true))

    // Events must be dispatched on the main (UI) thread or they are silently dropped
    private fun dispatch(activity: FragmentActivity, event: String, payload: JSONObject) {
        Handler(Looper.getMainLooper()).post {
            NativeActionCoordinator.dispatchEvent(activity, EVENTS + event, payload.toString())
        }
    }

    // The face plus a 20% margin as a base64 JPEG, built in memory; null if encoding failed
    private fun encodeFace(bitmap: Bitmap, box: Rect): String? {
        return try {
            val marginX = box.width() / 5
            val marginY = box.height() / 5
            val left = (box.left - marginX).coerceAtLeast(0)
            val top = (box.top - marginY).coerceAtLeast(0)
            val right = (box.right + marginX).coerceAtMost(bitmap.width)
            val bottom = (box.bottom + marginY).coerceAtMost(bitmap.height)
            if (right <= left || bottom <= top) return null

            val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            val scale = MAX_FACE_SIZE.toFloat() / maxOf(crop.width, crop.height)
            val face = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    crop,
                    (crop.width * scale).toInt().coerceAtLeast(1),
                    (crop.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                crop
            }

            val output = ByteArrayOutputStream()
            if (face.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
