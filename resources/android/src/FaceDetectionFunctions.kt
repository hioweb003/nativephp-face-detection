package com.hiotechnologies.plugins.facedetection

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.nativephp.mobile.bridge.BridgeFunction
import com.nativephp.mobile.bridge.BridgeResponse
import java.io.File
import java.util.concurrent.Executors

object FaceDetectionFunctions {

    /** Opens the full-screen camera. The result arrives as an event. */
    class Open(private val activity: FragmentActivity) : BridgeFunction {

        override fun execute(parameters: Map<String, Any>): Map<String, Any> {
            Handler(Looper.getMainLooper()).post { FaceCameraFragment.open(activity) }

            return BridgeResponse.success(mapOf("started" to true))
        }
    }

    /** Looks for faces in an existing image file, then deletes the file. */
    class Detect(private val activity: FragmentActivity) : BridgeFunction {

        override fun execute(parameters: Map<String, Any>): Map<String, Any> {
            val path = parameters["path"] as? String
                ?: return BridgeResponse.error("INVALID_PARAMETERS", "Image path is required")

            val file = File(path)
            if (!file.exists()) {
                return BridgeResponse.error("FILE_NOT_FOUND", "Image file not found")
            }

            // Upright pixels, so face bounding boxes can be used directly for cropping
            val bitmap = try {
                loadUprightBitmap(file)
            } catch (e: Exception) {
                return BridgeResponse.error("INVALID_IMAGE", "Could not read image: ${e.message}")
            } catch (e: OutOfMemoryError) {
                return BridgeResponse.error("INVALID_IMAGE", "Image is too large to process")
            } ?: return BridgeResponse.error("INVALID_IMAGE", "Could not read image")

            val image = InputImage.fromBitmap(bitmap, 0)

            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .build()

            val detector = FaceDetection.getClient(options)

            // Cropping and encoding are slow, so keep the callbacks off the main thread
            val executor = Executors.newSingleThreadExecutor()

            detector.process(image)
                .addOnSuccessListener(executor) { faces ->
                    val payload = FaceResults.payload(bitmap, faces)

                    deletePhoto(file)
                    FaceResults.detected(activity, payload)
                    detector.close()
                    executor.shutdown()
                }
                .addOnFailureListener(executor) { e ->
                    deletePhoto(file)
                    FaceResults.failed(activity, e.message ?: "Face detection failed")
                    detector.close()
                    executor.shutdown()
                }

            return BridgeResponse.success(mapOf("started" to true))
        }

        // Runs before the event is sent, so the photo is gone by the time PHP hears about it
        private fun deletePhoto(file: File) {
            val deleted = try {
                file.delete()
            } catch (e: SecurityException) {
                false
            }

            if (!deleted) {
                Log.w("FaceDetection", "Could not delete the original photo")
            }
        }

        private fun loadUprightBitmap(file: File): Bitmap? {
            val source = BitmapFactory.decodeFile(file.path) ?: return null

            val orientation = try {
                ExifInterface(file.path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (e: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(-90f)
                else -> return source
            }

            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }
    }
}
