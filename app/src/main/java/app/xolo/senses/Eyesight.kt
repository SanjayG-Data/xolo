package app.xolo.senses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.xolo.debug.XoloLog
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors

/**
 * A face in front of the phone, as seen by the front camera.
 * [x] and [y] go from -1 (left / top of the screen, as you look at it) to +1 (right / bottom);
 * [size] is the face width as a share of the picture width.
 */
data class SeenFace(val x: Float, val y: Float, val size: Float, val at: Long)

/** What the camera part is doing (shown in the debug panel). */
enum class EyesMode(val label: String) {
    OFF("off (switched off in the debug panel)"),
    NO_PERMISSION("not allowed to use the camera"),
    PRIVACY("paused (privacy switch is on)"),
    RESTING("closed (Xolo is asleep, covered or face-down)"),
    STARTING("starting"),
    WATCHING("watching"),
    FAILED("failed (see log)"),
}

/**
 * Front camera + ML Kit face detection (bundled model, works offline).
 *
 * Privacy: frames are analysed in memory and dropped at once; nothing is saved or logged
 * except "face seen / gone" and numbers. Battery: low resolution, about 5 frames per second
 * (2 per second while Xolo dozes), and the camera is closed while Xolo sleeps at night,
 * is covered or lies face-down.
 */
class Eyesight(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("xolo_senses", Context.MODE_PRIVATE)

    private val _face = MutableStateFlow<SeenFace?>(null)
    /** The biggest face in the latest frame, or null. */
    val face: StateFlow<SeenFace?> = _face.asStateFlow()

    private val _mode = MutableStateFlow(EyesMode.STARTING)
    val mode: StateFlow<EyesMode> = _mode.asStateFlow()

    private val _fps = MutableStateFlow(0f)
    /** Frames actually analysed per second (for the debug panel). */
    val fps: StateFlow<Float> = _fps.asStateFlow()

    /** Can the camera tell whether you are there (on, allowed, not paused for privacy)? */
    fun canSee() = enabled && permitted && !privacy

    /** The user's switch in the debug panel. */
    var enabled: Boolean = prefs.getBoolean("camera_on", true)
        private set

    private var permitted = false
    private var wanted = true // false while sleeping at night / covered / face-down
    private var privacy = false
    @Volatile private var frameGapMs = FAST_GAP_MS
    private var owner: LifecycleOwner? = null
    private var provider: ProcessCameraProvider? = null
    private var bound = false
    private var analysis: ImageAnalysis? = null
    private var rotation = 0 // Surface.ROTATION_0..270 of the screen

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "xolo-eyes") }
    private val detector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                // Ratio of head width to picture width. Small, so a face across the room still counts.
                .setMinFaceSize(0.05f)
                .build(),
        )
    }
    @Volatile private var lastFrameAt = 0L
    @Volatile private var countSince = SystemClock.elapsedRealtime()
    @Volatile private var count = 0

    /** The screen, or the background service (Phase 6), owns the camera while it runs. */
    fun attach(lifecycleOwner: LifecycleOwner, displayRotation: Int) {
        owner = lifecycleOwner
        rotation = displayRotation
        update()
    }

    /** The screen was turned: keep "up" in the picture matching "up" on the screen. */
    fun setDisplayRotation(displayRotation: Int) {
        rotation = displayRotation
        analysis?.targetRotation = displayRotation
    }

    fun detach() {
        unbind()
        owner = null
    }

    fun setPermission(granted: Boolean) { permitted = granted; update() }

    fun setEnabled(on: Boolean) {
        enabled = on
        prefs.edit().putBoolean("camera_on", on).apply()
        update()
    }

    /** Privacy switch (Memory screen): no watching at all while on. */
    fun setPrivacy(on: Boolean) {
        if (on == privacy) return
        privacy = on
        update()
    }

    /** The behaviors say whether looking makes sense right now. */
    fun setWanted(want: Boolean) {
        if (want == wanted) return
        wanted = want
        update()
    }

    private var slow = false
    private var warm = false
    private var screenOff = false
    private var hot = false

    /** Fewer frames while Xolo dozes (it only needs to notice you coming back). */
    fun setSlow(on: Boolean) { slow = on; updateGap() }

    /** Phase 6: fewer frames when the phone is warm, or while the face isn't on screen. */
    fun setWarm(on: Boolean) { warm = on; updateGap() }
    fun setScreenOff(on: Boolean) { screenOff = on; updateGap() }

    /** Phase 6: the phone is hot: no face detection at all until it cools down. */
    fun setHot(on: Boolean) {
        if (on == hot) return
        hot = on
        XoloLog.i(TAG, if (on) "paused: the phone is hot" else "phone cooled down")
        update()
    }

    private fun updateGap() { frameGapMs = if (slow || warm || screenOff) SLOW_GAP_MS else FAST_GAP_MS }

    private fun update() {
        val run = enabled && permitted && !privacy && wanted && !hot && owner != null
        when {
            !enabled -> _mode.value = EyesMode.OFF
            !permitted -> _mode.value = EyesMode.NO_PERMISSION
            privacy -> _mode.value = EyesMode.PRIVACY
            !wanted || hot -> _mode.value = EyesMode.RESTING
        }
        if (run && !bound) bind() else if (!run && bound) unbind()
        if (!run) { _face.value = null; _fps.value = 0f }
    }

    private fun bind() {
        val lifecycleOwner = owner ?: return
        bound = true
        _mode.value = EyesMode.STARTING
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                if (!bound || owner == null) return@addListener // switched off meanwhile
                val useCase = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                            )
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(rotation)
                    .build()
                useCase.setAnalyzer(executor) { proxy -> analyse(proxy) }
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
                analysis = useCase
                _mode.value = EyesMode.WATCHING
                XoloLog.i(TAG, "camera on")
            } catch (e: Exception) {
                bound = false
                _mode.value = EyesMode.FAILED
                XoloLog.e(TAG, "camera could not start: ${e.message}", e)
                // E.g. another app had the camera: try again in a minute.
                retry.removeCallbacksAndMessages(null)
                retry.postDelayed({ if (_mode.value == EyesMode.FAILED) update() }, 60_000)
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private val retry = android.os.Handler(android.os.Looper.getMainLooper())

    private fun unbind() {
        if (!bound) return
        bound = false
        runCatching { provider?.unbindAll() }
        analysis = null
        XoloLog.i(TAG, "camera off")
    }

    /** A photo the AI asked for ([takePhoto]); filled from the next camera frame. */
    @Volatile private var photoWanted: CompletableDeferred<ByteArray?>? = null

    /**
     * One photo for the AI, as a TGA (see [Photo]), or null if the camera isn't running or gives
     * no frame within [timeoutMs]. Kept in memory only: the caller drops it after use.
     */
    suspend fun takePhoto(timeoutMs: Long = 4_000): ByteArray? {
        if (!canSee()) return null
        val wanted = CompletableDeferred<ByteArray?>()
        photoWanted = wanted
        val photo = withTimeoutOrNull(timeoutMs) { wanted.await() }
        photoWanted = null
        if (photo == null) XoloLog.w(TAG, "no photo: the camera gave no frame in time")
        return photo
    }

    private fun photoOf(proxy: ImageProxy): ByteArray? = try {
        val t0 = SystemClock.elapsedRealtime()
        val raw = proxy.toBitmap()
        val (w, h) = Photo.fit(raw.width, raw.height)
        val turn = Matrix().apply {
            postScale(w.toFloat() / raw.width, h.toFloat() / raw.height)
            postRotate(proxy.imageInfo.rotationDegrees.toFloat()) // upright, as the screen is held
        }
        val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
        if (upright !== raw) raw.recycle()
        val pixels = IntArray(upright.width * upright.height)
        upright.getPixels(pixels, 0, upright.width, 0, 0, upright.width, upright.height)
        val tga = Photo.tga(pixels, upright.width, upright.height)
        pixels.fill(0)
        XoloLog.i(TAG, "photo for the AI: ${upright.width}x${upright.height} in ${SystemClock.elapsedRealtime() - t0} ms (memory only)")
        upright.recycle()
        tga
    } catch (e: Throwable) {
        XoloLog.w(TAG, "photo failed: ${e.message}")
        null
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyse(proxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        photoWanted?.let { wanted -> // the AI asked to look: this frame, before the gap check
            if (!wanted.isCompleted) wanted.complete(photoOf(proxy))
        }
        val media = proxy.image
        if (media == null || now - lastFrameAt < frameGapMs) { proxy.close(); return }
        lastFrameAt = now
        val rotation = proxy.imageInfo.rotationDegrees
        val upright = rotation % 180 == 0
        val w = (if (upright) proxy.width else proxy.height).toFloat()
        val h = (if (upright) proxy.height else proxy.width).toFloat()
        detector.process(InputImage.fromMediaImage(media, rotation))
            .addOnSuccessListener(executor) { faces ->
                val best = faces.maxByOrNull { it.boundingBox.width() }
                _face.value = best?.let {
                    val box = it.boundingBox
                    // The front camera's picture is not mirrored: your left is its right.
                    // Flip x so +1 means the right side of the screen as you look at it.
                    SeenFace(
                        x = -((box.exactCenterX() / w) * 2f - 1f).coerceIn(-1f, 1f),
                        y = ((box.exactCenterY() / h) * 2f - 1f).coerceIn(-1f, 1f),
                        size = box.width() / w,
                        at = now,
                    )
                }
                countFrame(now)
            }
            .addOnFailureListener(executor) { e -> XoloLog.w(TAG, "face detection failed: ${e.message}") }
            .addOnCompleteListener(executor) { proxy.close() }
    }

    private fun countFrame(now: Long) {
        count++
        val span = now - countSince
        if (span >= 5_000) {
            _fps.value = count * 1000f / span
            count = 0
            countSince = now
        }
    }

    private companion object {
        const val TAG = "Eyes"
        const val FAST_GAP_MS = 180L // ~5 frames per second
        const val SLOW_GAP_MS = 500L // ~2 frames per second
    }
}
