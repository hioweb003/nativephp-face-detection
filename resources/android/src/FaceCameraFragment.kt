package com.hiotechnologies.plugins.facedetection

import android.Manifest
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen front camera with an oval guide. Takes the photo by itself once one face is
 * in position, and keeps it in memory only.
 */
class FaceCameraFragment : DialogFragment() {

    private val mainHandler = Handler(Looper.getMainLooper())

    // Set once, by whichever comes first: a photo, the user closing the camera, or a failure
    private val finished = AtomicBoolean(false)

    private val guide = FaceGuide()
    private var consecutiveErrors = 0

    private lateinit var previewView: PreviewView
    private lateinit var guideView: FaceOverlayView
    private lateinit var hintView: TextView
    private lateinit var executor: ExecutorService
    private lateinit var detector: FaceDetector
    private var cameraProvider: ProcessCameraProvider? = null

    private val permission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera() else fail("Camera permission denied", "camera_permission_denied")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val context = requireContext()
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        previewView = PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }

        hintView = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(dp(24), 0, dp(24), 0)
            text = FaceGuide.Hint.NO_FACE.text
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        guideView = FaceOverlayView(context).apply {
            onOvalChanged = { oval -> hintView.translationY = oval.bottom + dp(28) }
        }

        val close = TextView(context).apply {
            text = "\u2715"
            contentDescription = "Close camera"
            setTextColor(Color.WHITE)
            textSize = 24f
            gravity = Gravity.CENTER
            setOnClickListener { dialog?.cancel() }
        }

        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(previewView, FrameLayout.LayoutParams(match, match))
            addView(guideView, FrameLayout.LayoutParams(match, match))
            addView(hintView, FrameLayout.LayoutParams(match, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(close, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.START))
        }

        // Keep the close button clear of the status bar and camera cutout
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            close.translationX = (bars.left + dp(8)).toFloat()
            close.translationY = (bars.top + dp(8)).toFloat()
            insets
        }

        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        executor = Executors.newSingleThreadExecutor()
        detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.15f)
                .build()
        )

        val granted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startCamera()
        } else if (savedInstanceState == null) {
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        if (finished.compareAndSet(false, true)) {
            activity?.let { FaceResults.cancelled(it) }
        }
    }

    override fun onDestroyView() {
        cameraProvider?.unbindAll()
        cameraProvider = null
        // Queued behind any frame still being processed
        executor.execute { detector.close() }
        executor.shutdown()
        super.onDestroyView()
    }

    private fun startCamera() {
        val context = context ?: return
        val future = ProcessCameraProvider.getInstance(context)

        future.addListener({
            // The camera may have been closed while the provider was starting
            if (view != null && !finished.get()) {
                try {
                    bindCamera(future.get())
                } catch (e: Exception) {
                    Log.e(TAG, "Could not start the camera", e)
                    fail("Could not start the camera", "camera_unavailable")
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindCamera(provider: ProcessCameraProvider) {
        if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
            fail("This device has no front camera", "camera_unavailable")
            return
        }
        cameraProvider = provider

        // Same shape for both, so a face is in the same place in the preview and the analysis
        val ratio = AspectRatioStrategy(
            AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO
        )
        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build())
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(ratio)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { it.setAnalyzer(executor, ::analyze) }

        // The app may handle rotation itself, without recreating this screen
        previewView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            v.display?.let {
                preview.targetRotation = it.rotation
                analysis.targetRotation = it.rotation
            }
        }

        provider.bindToLifecycle(
            viewLifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis
        )
    }

    /** Runs on [executor], one frame at a time. */
    @OptIn(ExperimentalGetImage::class)
    private fun analyze(frame: ImageProxy) {
        try {
            val geometry = guideView.geometry
            val image = frame.image
            if (finished.get() || geometry == null || image == null) return

            val rotation = frame.imageInfo.rotationDegrees
            val faces = Tasks.await(detector.process(InputImage.fromMediaImage(image, rotation)))
            consecutiveErrors = 0

            val sideways = rotation % 180 != 0
            val frameWidth = (if (sideways) frame.height else frame.width).toFloat()
            val frameHeight = (if (sideways) frame.width else frame.height).toFloat()

            val candidates = faces.map { face ->
                val box = face.boundingBox
                val (x, y, width) = FaceGuide.toScreen(
                    box.exactCenterX(), box.exactCenterY(), box.width().toFloat(),
                    frameWidth, frameHeight, geometry.width, geometry.height
                )
                FaceGuide.Candidate(
                    x, y, width, face.headEulerAngleY, face.headEulerAngleZ,
                    face.leftEyeOpenProbability, face.rightEyeOpenProbability
                )
            }

            val result = guide.update(candidates, geometry.oval, SystemClock.elapsedRealtime())
            mainHandler.post { show(result) }

            if (result.capture) {
                val payload = FaceResults.payload(upright(frame, rotation), faces)
                finish { FaceResults.detected(it, payload) }
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            onFrameError(e)
        } catch (e: OutOfMemoryError) {
            onFrameError(e)
        } finally {
            frame.close()
        }
    }

    // One bad frame is harmless; give up only if detection keeps failing
    private fun onFrameError(error: Throwable) {
        if (finished.get()) return
        Log.w(TAG, "Could not analyze a camera frame", error)
        if (++consecutiveErrors >= MAX_ERRORS) {
            fail("Face detection failed", "detection_failed")
        }
    }

    private fun upright(frame: ImageProxy, rotation: Int): Bitmap {
        val bitmap = frame.toBitmap()
        if (rotation == 0) return bitmap

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun show(result: FaceGuide.Result) {
        if (view == null) return
        guideView.setProgress(result.progress)
        if (hintView.text != result.hint.text) hintView.text = result.hint.text
    }

    private fun fail(message: String, code: String) =
        finish { FaceResults.failed(it, message, code) }

    private fun finish(send: (FragmentActivity) -> Unit) {
        if (!finished.compareAndSet(false, true)) return

        mainHandler.post {
            val host = activity ?: return@post
            dismissAllowingStateLoss()
            send(host)
        }
    }

    companion object {
        private const val TAG = "FaceCamera"
        private const val MAX_ERRORS = 10

        /** Must be called on the main thread. Does nothing if the camera is already open. */
        fun open(activity: FragmentActivity) {
            val manager = activity.supportFragmentManager
            if (activity.isFinishing || manager.isDestroyed || manager.findFragmentByTag(TAG) != null) {
                return
            }

            manager.beginTransaction()
                .add(FaceCameraFragment(), TAG)
                .commitNowAllowingStateLoss()
        }
    }
}
