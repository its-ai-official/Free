package com.cinecam.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@OptIn(ExperimentalGetImage::class)
class MainActivity : AppCompatActivity() {

    enum class Mode(val label: String) {
        PHOTO("PHOTO"), VIDEO("VIDEO"), PORTRAIT("PORTRAIT"), SCAN("SCAN · QR/OCR"), AI("AI SCENE")
    }

    private lateinit var viewFinder: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var aiPanel: TextView
    private lateinit var countdown: TextView
    private lateinit var recTimer: TextView
    private lateinit var shutter: ImageButton
    private lateinit var thumb: ImageView
    private lateinit var exposure: SeekBar
    private lateinit var filterBar: LinearLayout
    private lateinit var modeBar: LinearLayout
    private lateinit var btnFlash: TextView
    private lateinit var btnTimer: TextView
    private lateinit var btnZoom: TextView
    private lateinit var btnGrid: TextView
    private lateinit var btnBars: TextView
    private lateinit var btnSmile: TextView
    private lateinit var btnBurst: TextView
    private lateinit var btnQuality: TextView

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var analysis: ImageAnalysis? = null
    private var recording: Recording? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var mode = Mode.PHOTO
    private var filter: Filter = Filters.list[0]
    private var flashMode = 0
    private var timerSec = 0
    private var zoomIdx = 0
    private var bars = false
    private var smileShutter = false
    private var burst = false
    private var qualityIdx = 1
    private var lastSmile = 0L
    private var lastUri: Uri? = null

    private val zooms = listOf(1f, 2f, 5f, 0.6f)
    private val qualities = listOf(Quality.HD to "HD", Quality.FHD to "FHD", Quality.UHD to "4K")
    private val flashLabels = listOf("⚡ Off", "⚡ On", "⚡ Auto", "🔦 Torch")
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var orientationListener: OrientationEventListener? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.CAMERA] == true || granted(Manifest.permission.CAMERA)) startCamera()
        else {
            toast("Camera permission is required")
            finish()
        }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        buildFilterBar()
        buildModeBar()
        wireControls()
        setupOrientation()

        val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT <= 28) perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (granted(Manifest.permission.CAMERA)) startCamera() else permLauncher.launch(perms.toTypedArray())
    }

    private fun bindViews() {
        viewFinder = findViewById(R.id.viewFinder)
        viewFinder.implementationMode = PreviewView.ImplementationMode.COMPATIBLE // TextureView -> live filters
        overlay = findViewById(R.id.overlay)
        aiPanel = findViewById(R.id.aiPanel)
        countdown = findViewById(R.id.countdown)
        recTimer = findViewById(R.id.recTimer)
        shutter = findViewById(R.id.shutter)
        thumb = findViewById(R.id.thumb)
        exposure = findViewById(R.id.exposure)
        filterBar = findViewById(R.id.filterBar)
        modeBar = findViewById(R.id.modeBar)
        btnFlash = findViewById(R.id.btnFlash)
        btnTimer = findViewById(R.id.btnTimer)
        btnZoom = findViewById(R.id.btnZoom)
        btnGrid = findViewById(R.id.btnGrid)
        btnBars = findViewById(R.id.btnBars)
        btnSmile = findViewById(R.id.btnSmile)
        btnBurst = findViewById(R.id.btnBurst)
        btnQuality = findViewById(R.id.btnQuality)
        viewFinder.previewStreamState.observe(this) { applyLiveFilter() }
    }

    private fun chip(text: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(0xFFFFFFFF.toInt())
        t.textSize = 13f
        t.setPadding(28, 18, 28, 18)
        t.gravity = Gravity.CENTER
        t.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        t.setOnClickListener { onClick() }
        return t
    }

    private fun buildFilterBar() {
        Filters.list.forEach { f ->
            filterBar.addView(chip(f.name) {
                filter = f
                highlight(filterBar, f.name)
                applyLiveFilter()
            })
        }
        highlight(filterBar, filter.name)
    }

    private fun buildModeBar() {
        Mode.values().forEach { m -> modeBar.addView(chip(m.label) { setMode(m) }) }
        highlight(modeBar, mode.label)
    }

    private fun highlight(bar: LinearLayout, label: String) {
        for (i in 0 until bar.childCount) {
            val t = bar.getChildAt(i) as TextView
            t.setTextColor(if (t.text == label) 0xFFFFB020.toInt() else 0xFFFFFFFF.toInt())
        }
    }

    private fun wireControls() {
        shutter.setOnClickListener { shoot() }
        findViewById<View>(R.id.btnSwitch).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            bindCamera()
        }
        btnFlash.setOnClickListener {
            flashMode = (flashMode + 1) % 4
            btnFlash.text = flashLabels[flashMode]
            imageCapture?.flashMode = when (flashMode) {
                1 -> ImageCapture.FLASH_MODE_ON
                2 -> ImageCapture.FLASH_MODE_AUTO
                else -> ImageCapture.FLASH_MODE_OFF
            }
            camera?.cameraControl?.enableTorch(flashMode == 3)
        }
        btnTimer.setOnClickListener {
            timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
            btnTimer.text = if (timerSec == 0) "⏱ Off" else "⏱ ${timerSec}s"
        }
        btnZoom.setOnClickListener {
            zoomIdx = (zoomIdx + 1) % zooms.size
            applyZoom()
        }
        btnGrid.setOnClickListener {
            overlay.grid = !overlay.grid
            btnGrid.setTextColor(if (overlay.grid) 0xFFFFB020.toInt() else 0xFFFFFFFF.toInt())
        }
        btnBars.setOnClickListener {
            bars = !bars
            overlay.bars = bars
            btnBars.setTextColor(if (bars) 0xFFFFB020.toInt() else 0xFFFFFFFF.toInt())
        }
        btnSmile.setOnClickListener {
            smileShutter = !smileShutter
            btnSmile.setTextColor(if (smileShutter) 0xFFFFB020.toInt() else 0xFFFFFFFF.toInt())
            toast(if (smileShutter) "Smile shutter ON – photo is taken when someone smiles" else "Smile shutter OFF")
            bindCamera()
        }
        btnBurst.setOnClickListener {
            burst = !burst
            btnBurst.setTextColor(if (burst) 0xFFFFB020.toInt() else 0xFFFFFFFF.toInt())
            toast(if (burst) "Burst ON (5 photos)" else "Burst OFF")
        }
        btnQuality.setOnClickListener {
            qualityIdx = (qualityIdx + 1) % qualities.size
            btnQuality.text = "🎞 ${qualities[qualityIdx].second}"
            if (mode == Mode.VIDEO) bindCamera()
        }
        exposure.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) applyExposure() }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        thumb.setOnClickListener {
            val u = lastUri ?: return@setOnClickListener
            try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, contentResolver.getType(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) { toast("No gallery app found") }
        }
        aiPanel.setOnClickListener {
            val txt = aiPanel.text.toString()
            val url = Regex("https?://\\S+").find(txt)?.value
            if (url != null) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { toast("Cannot open link") }
            } else {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("CineCam", txt))
                toast("Copied")
            }
        }
        aiPanel.setOnLongClickListener { aiPanel.visibility = View.GONE; true }
    }

    private fun setupOrientation() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val r = when {
                    o >= 315 || o < 45 -> Surface.ROTATION_0
                    o < 135 -> Surface.ROTATION_270
                    o < 225 -> Surface.ROTATION_180
                    else -> Surface.ROTATION_90
                }
                imageCapture?.targetRotation = r
                videoCapture?.targetRotation = r
                analysis?.targetRotation = r
            }
        }
    }

    override fun onStart() { super.onStart(); orientationListener?.enable() }
    override fun onStop() { super.onStop(); orientationListener?.disable() }

    // ---------------------------------------------------------------- camera

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            cameraProvider = f.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setMode(m: Mode) {
        if (recording != null) { toast("Stop recording first"); return }
        mode = m
        highlight(modeBar, m.label)
        aiPanel.visibility = View.GONE
        shutter.setBackgroundResource(if (m == Mode.VIDEO) R.drawable.bg_shutter_video else R.drawable.bg_shutter)
        when (m) {
            Mode.PORTRAIT -> toast("Portrait: AI blurs the background (offline)")
            Mode.SCAN -> toast("Point at a QR/barcode. Shutter = read text (OCR)")
            Mode.AI -> toast("Shutter = AI scene + text recognition")
            Mode.VIDEO -> toast("Video: pick a filter and it is graded into the clip after recording")
            else -> {}
        }
        bindCamera()
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        provider.unbindAll()
        recording = null
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(viewFinder.surfaceProvider) }
        val cases = mutableListOf<UseCase>(preview)

        if (mode == Mode.VIDEO) {
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(qualities[qualityIdx].first, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                ).build()
            videoCapture = VideoCapture.withOutput(recorder)
            imageCapture = null
            cases.add(videoCapture!!)
        } else {
            videoCapture = null
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(
                    when (flashMode) {
                        1 -> ImageCapture.FLASH_MODE_ON
                        2 -> ImageCapture.FLASH_MODE_AUTO
                        else -> ImageCapture.FLASH_MODE_OFF
                    }
                ).build()
            cases.add(imageCapture!!)
        }

        analysis = null
        if (mode == Mode.SCAN || (mode == Mode.PHOTO && smileShutter)) {
            analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also { it.setAnalyzer(executor) { p -> analyze(p) } }
            cases.add(analysis!!)
        }

        try {
            camera = provider.bindToLifecycle(this, selector, *cases.toTypedArray())
            camera?.cameraControl?.enableTorch(flashMode == 3)
            applyZoom()
            applyExposure()
        } catch (e: Exception) {
            toast("Camera error: ${e.message}")
        }
        viewFinder.post { applyLiveFilter() }
    }

    private fun applyZoom() {
        val cam = camera ?: return
        val st = cam.cameraInfo.zoomState.value
        var z = zooms[zoomIdx]
        if (st != null) z = z.coerceIn(st.minZoomRatio, st.maxZoomRatio)
        cam.cameraControl.setZoomRatio(z)
        btnZoom.text = "🔍 ${"%.1f".format(Locale.US, z)}x"
    }

    private fun applyExposure() {
        val cam = camera ?: return
        val r = cam.cameraInfo.exposureState.exposureCompensationRange
        if (r.upper == 0 && r.lower == 0) return
        val idx = r.lower + exposure.progress * (r.upper - r.lower) / 100
        cam.cameraControl.setExposureCompensationIndex(idx)
    }

    private fun findTexture(v: View): TextureView? {
        if (v is TextureView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findTexture(v.getChildAt(i))?.let { return it }
        return null
    }

    /** Live filtered preview using a colour filter on the preview TextureView. */
    private fun applyLiveFilter() {
        val tv = findTexture(viewFinder) ?: return
        if (filter.name == "Original") {
            tv.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            val p = Paint()
            p.colorFilter = ColorMatrixColorFilter(filter.colorMatrix())
            tv.setLayerType(View.LAYER_TYPE_HARDWARE, p)
        }
    }

    // ---------------------------------------------------------------- shooting

    private fun shoot() {
        aiPanel.visibility = View.GONE
        when (mode) {
            Mode.VIDEO -> toggleRecording()
            Mode.AI -> runAi(false)
            Mode.SCAN -> runAi(true)
            else -> withTimer { if (burst) burstShoot(5) else takePhoto() }
        }
    }

    private fun withTimer(action: () -> Unit) {
        if (timerSec == 0) { action(); return }
        var left = timerSec
        countdown.visibility = View.VISIBLE
        val tick = object : Runnable {
            override fun run() {
                if (left > 0) {
                    countdown.text = left.toString()
                    left--
                    main.postDelayed(this, 1000)
                } else {
                    countdown.visibility = View.GONE
                    action()
                }
            }
        }
        main.post(tick)
    }

    private fun burstShoot(n: Int) {
        if (n <= 0) return
        takePhoto { burstShoot(n - 1) }
    }

    private fun takePhoto(done: (() -> Unit)? = null) {
        val ic = imageCapture ?: return
        ic.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val rot = image.imageInfo.rotationDegrees
                    var bmp = image.toBitmap()
                    image.close()
                    bmp = rotateMirror(bmp, rot, lensFacing == CameraSelector.LENS_FACING_FRONT)
                    if (mode == Mode.PORTRAIT) {
                        try { bmp = AiEngine.portraitBlur(bmp) } catch (e: Exception) { toast("Portrait AI failed, saved normal photo") }
                    }
                    bmp = FilterEngine.apply(bmp, filter, bars)
                    val uri = saveBitmap(bmp)
                    val th = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                    runOnUiThread {
                        lastUri = uri
                        thumb.setImageBitmap(th)
                        viewFinder.alpha = 0.2f
                        viewFinder.animate().alpha(1f).setDuration(150).start()
                    }
                } catch (e: Exception) {
                    toast("Save failed: ${e.message}")
                } finally {
                    done?.invoke()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                toast("Capture failed: ${exception.message}")
                done?.invoke()
            }
        })
    }

    private fun rotateMirror(b: Bitmap, deg: Int, mirror: Boolean): Bitmap {
        if (deg == 0 && !mirror) return b
        val m = Matrix()
        if (deg != 0) m.postRotate(deg.toFloat())
        if (mirror) m.postScale(-1f, 1f)
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    private fun saveBitmap(bmp: Bitmap): Uri {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "CINE_${stamp()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/CineCam")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
        contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return uri
    }

    // ---------------------------------------------------------------- video

    @SuppressLint("MissingPermission")
    private fun toggleRecording() {
        val vc = videoCapture ?: return
        if (recording != null) {
            recording?.stop()
            return
        }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "CINE_${stamp()}.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/CineCam")
        }
        val opts = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, opts)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> {
                    shutter.setBackgroundResource(R.drawable.bg_shutter_rec)
                    recTimer.visibility = View.VISIBLE
                }
                is VideoRecordEvent.Status -> {
                    val s = ev.recordingStats.recordedDurationNanos / 1_000_000_000L
                    recTimer.text = "● %02d:%02d".format(Locale.US, s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recTimer.visibility = View.GONE
                    shutter.setBackgroundResource(R.drawable.bg_shutter_video)
                    if (!ev.hasError()) onVideoSaved(ev.outputResults.outputUri)
                    else toast("Recording error ${ev.error}")
                }
                else -> {}
            }
        }
    }

    private fun onVideoSaved(uri: Uri) {
        lastUri = uri
        thumb.setImageResource(android.R.drawable.ic_media_play)
        toast("Video saved to Movies/CineCam")
        if (filter.name == "Original") return
        toast("🎞 Grading video with ${filter.name}… keep the app open")
        VideoGrader.grade(this, uri, filter,
            onDone = { f -> executor.execute { saveGradedVideo(f) } },
            onError = { toast("Grading failed: $it (original video is saved)") })
    }

    private fun saveGradedVideo(file: File) {
        try {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "CINE_${filter.name.replace(' ', '_')}_${stamp()}.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/CineCam")
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)!!
            contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            file.delete()
            runOnUiThread { lastUri = uri }
            toast("✅ Graded video saved")
        } catch (e: Exception) {
            toast("Save graded video failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- offline AI

    private fun runAi(textOnly: Boolean) {
        val bmp = viewFinder.bitmap
        if (bmp == null) { toast("Preview not ready"); return }
        showPanel("Analysing offline…")
        AiEngine.analyze(bmp, textOnly) { showPanel(it) }
    }

    private fun showPanel(t: String) = runOnUiThread {
        aiPanel.text = t
        aiPanel.visibility = View.VISIBLE
    }

    private fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null) { proxy.close(); return }
        val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        if (mode == Mode.SCAN) {
            AiEngine.scanner.process(img)
                .addOnSuccessListener { codes ->
                    val v = codes.firstOrNull()?.rawValue
                    if (v != null) showPanel("🔳 $v\n\n(tap to open/copy · long-press to hide)")
                }
                .addOnCompleteListener { proxy.close() }
        } else if (mode == Mode.PHOTO && smileShutter) {
            AiEngine.faces.process(img)
                .addOnSuccessListener { faces ->
                    val now = System.currentTimeMillis()
                    if (faces.any { (it.smilingProbability ?: 0f) > 0.8f } && now - lastSmile > 3000) {
                        lastSmile = now
                        runOnUiThread { takePhoto() }
                    }
                }
                .addOnCompleteListener { proxy.close() }
        } else proxy.close()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }
}
