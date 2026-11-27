package dev.ehssan.classiccamera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FallbackStrategy
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val bg = Color.rgb(16, 14, 12)
    private val panel = Color.rgb(28, 25, 22)
    private val amber = Color.rgb(245, 184, 61)
    private val sub = Color.rgb(160, 152, 140)
    private val red = Color.rgb(222, 64, 56)

    private val main = Handler(Looper.getMainLooper())
    private val fx = FxProcessor()

    private lateinit var root: LinearLayout
    private lateinit var previewView: PreviewView
    private lateinit var flashOverlay: View
    private lateinit var tagView: TextView
    private lateinit var recView: TextView
    private lateinit var carousel: LinearLayout
    private lateinit var shutterInner: View
    private lateinit var photoTab: TextView
    private lateinit var videoTab: TextView
    private lateinit var thumb: ImageView
    private lateinit var flashBtn: TextView

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var look: Look = Cams.all[0]
    private var front = false
    private var videoMode = false
    private var flash = ImageCapture.FLASH_MODE_OFF
    private var lastUri: Uri? = null
    private var recSeconds = 0
    private val cards = HashMap<String, LinearLayout>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun prefs() = getSharedPreferences("cc", Context.MODE_PRIVATE)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun rounded(c: Int, r: Int, stroke: Int = 0, sc: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(c)
        d.cornerRadius = dp(r).toFloat()
        if (stroke > 0) d.setStroke(dp(stroke), sc)
        return d
    }

    private fun label(t: String, sp: Float, c: Int = Color.WHITE, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = sp
        v.setTextColor(c)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        look = Cams.byId(prefs().getString("look", null))
        fx.look = look
        build()
        if (hasPerms()) startCamera() else requestPerms()
    }

    override fun onDestroy() {
        recording?.stop()
        fx.release()
        super.onDestroy()
    }

    // ---------- permissions ----------

    private fun hasPerms() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun requestPerms() {
        requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (hasPerms()) startCamera() else showDenied()
    }

    private fun showDenied() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setBackgroundColor(bg)
        box.setPadding(dp(32), dp(32), dp(32), dp(32))
        box.addView(label("📷", 48f).also { it.gravity = Gravity.CENTER })
        box.addView(label("نحتاج إذن الكاميرا", 20f, Color.WHITE, true).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(12), 0, dp(6)) })
        box.addView(label("بدونه لا يمكن عرض الصورة. أذن الميكروفون اختياري ويلزم للفيديو بصوت.", 14f, sub).also { it.gravity = Gravity.CENTER })
        val b = label("فتح الإعدادات", 16f, Color.BLACK, true)
        b.gravity = Gravity.CENTER
        b.background = rounded(amber, 14)
        b.setPadding(dp(24), dp(14), dp(24), dp(14))
        b.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        box.addView(b, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(20) })
        setContentView(box)
    }

    // ---------- UI ----------

    private fun build() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)
        root.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            ins
        }

        // top bar
        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16), dp(8), dp(12), dp(4))
        top.addView(label("Classic Camera", 18f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        flashBtn = label("⚡ إيقاف", 13f, Color.WHITE, true)
        flashBtn.setPadding(dp(14), dp(8), dp(14), dp(8))
        flashBtn.background = rounded(panel, 18)
        flashBtn.setOnClickListener {
            flash = when (flash) {
                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            applyFlash()
        }
        top.addView(flashBtn)
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        // viewfinder
        val vf = FrameLayout(this)
        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.setBackgroundColor(Color.BLACK)
        vf.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        flashOverlay = View(this)
        flashOverlay.setBackgroundColor(Color.WHITE)
        flashOverlay.alpha = 0f
        vf.addView(flashOverlay, FrameLayout.LayoutParams(-1, -1))
        recView = label("", 14f, Color.WHITE, true)
        recView.background = rounded(Color.argb(170, 200, 30, 30), 14)
        recView.setPadding(dp(12), dp(5), dp(12), dp(5))
        recView.visibility = View.GONE
        vf.addView(recView, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(12) })
        val zoom = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return true
                val z = cam.cameraInfo.zoomState.value
                if (z != null) cam.cameraControl.setZoomRatio((z.zoomRatio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio))
                return true
            }
        })
        previewView.setOnTouchListener { v, e ->
            zoom.onTouchEvent(e)
            if (e.action == android.view.MotionEvent.ACTION_UP && !zoom.isInProgress) v.performClick()
            true
        }
        root.addView(vf, LinearLayout.LayoutParams(-1, 0, 1f))

        // bottom panel
        val bp = LinearLayout(this)
        bp.orientation = LinearLayout.VERTICAL
        bp.setBackgroundColor(panel)
        bp.setPadding(0, dp(10), 0, dp(12))

        tagView = label("", 13f, sub)
        tagView.gravity = Gravity.CENTER
        bp.addView(tagView, LinearLayout.LayoutParams(-1, -2))

        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        carousel = LinearLayout(this)
        carousel.setPadding(dp(12), dp(10), dp(12), dp(6))
        for (l in Cams.all) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER
            c.setPadding(dp(6), dp(8), dp(6), dp(8))
            c.addView(label(l.icon, 24f).also { it.gravity = Gravity.CENTER })
            c.addView(label(l.name, 11f, Color.WHITE, true).also { it.gravity = Gravity.CENTER })
            c.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                pick(l)
            }
            cards[l.id] = c
            carousel.addView(c, LinearLayout.LayoutParams(dp(86), -2).also { it.marginEnd = dp(8) })
        }
        hs.addView(carousel)
        bp.addView(hs, LinearLayout.LayoutParams(-1, -2))

        // mode
        val mode = LinearLayout(this)
        mode.gravity = Gravity.CENTER
        photoTab = label("صورة", 14f, amber, true)
        videoTab = label("فيديو", 14f, sub, true)
        for (t in listOf(photoTab, videoTab)) t.setPadding(dp(20), dp(6), dp(20), dp(6))
        photoTab.setOnClickListener { setMode(false) }
        videoTab.setOnClickListener { setMode(true) }
        mode.addView(photoTab)
        mode.addView(videoTab)
        bp.addView(mode, LinearLayout.LayoutParams(-1, -2))

        // controls
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(28), dp(6), dp(28), 0)
        thumb = ImageView(this)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        thumb.background = rounded(Color.rgb(44, 40, 36), 12, 1, Color.rgb(70, 64, 58))
        thumb.clipToOutline = true
        thumb.setOnClickListener { openLast() }
        row.addView(thumb, LinearLayout.LayoutParams(dp(52), dp(52)))
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val shutter = FrameLayout(this)
        shutter.background = rounded(Color.TRANSPARENT, 40, 4, Color.WHITE)
        shutterInner = View(this)
        shutterInner.background = rounded(Color.WHITE, 40)
        shutter.addView(shutterInner, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER))
        shutter.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            onShutter()
        }
        row.addView(shutter, LinearLayout.LayoutParams(dp(80), dp(80)))
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val flip = label("🔄", 22f)
        flip.gravity = Gravity.CENTER
        flip.background = rounded(Color.rgb(44, 40, 36), 26)
        flip.setOnClickListener {
            if (recording != null) return@setOnClickListener
            front = !front
            bind()
        }
        row.addView(flip, LinearLayout.LayoutParams(dp(52), dp(52)))
        bp.addView(row, LinearLayout.LayoutParams(-1, -2))
        root.addView(bp, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        refreshCards()
        loadLatest()
    }

    private fun refreshCards() {
        for ((id, c) in cards) {
            val on = id == look.id
            c.background = if (on) rounded(Color.argb(40, 245, 184, 61), 14, 2, amber) else rounded(Color.rgb(36, 32, 28), 14)
        }
        tagView.text = look.name + " · " + look.tag
    }

    private fun setMode(v: Boolean) {
        if (recording != null) return
        videoMode = v
        photoTab.setTextColor(if (v) sub else amber)
        videoTab.setTextColor(if (v) amber else sub)
        shutterInner.background = rounded(if (v) red else Color.WHITE, 40)
    }

    private fun applyFlash() {
        imageCapture?.flashMode = flash
        flashBtn.text = when (flash) {
            ImageCapture.FLASH_MODE_AUTO -> "⚡ تلقائي"
            ImageCapture.FLASH_MODE_ON -> "⚡ تشغيل"
            else -> "⚡ إيقاف"
        }
    }

    // ---------- camera ----------

    private fun pick(l: Look) {
        if (recording != null) {
            toast("أوقف التسجيل أولاً")
            return
        }
        val ratioChanged = l.aspect != look.aspect
        look = l
        fx.look = l
        prefs().edit().putString("look", l.id).apply()
        refreshCards()
        if (ratioChanged) bind()
    }

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            provider = f.get()
            bind()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bind() {
        val p = provider ?: return
        try {
            p.unbindAll()
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val ic = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(2560, 1920), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                        .build()
                )
                .setTargetRotation(Surface.ROTATION_0)
                .build()
            val rec = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                .build()
            val vc = VideoCapture.withOutput(rec)
            vc.targetRotation = Surface.ROTATION_0
            preview.targetRotation = Surface.ROTATION_0
            val vp = ViewPort.Builder(Rational((look.aspect * 1000).toInt(), 1000), Surface.ROTATION_0).build()
            val group = UseCaseGroup.Builder()
                .setViewPort(vp)
                .addUseCase(preview)
                .addUseCase(ic)
                .addUseCase(vc)
                .addEffect(FxEffect(fx))
                .build()
            val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            camera = p.bindToLifecycle(this, sel, group)
            imageCapture = ic
            videoCapture = vc
            applyFlash()
        } catch (e: Exception) {
            toast("تعذر تشغيل الكاميرا")
        }
    }

    // ---------- capture ----------

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun onShutter() {
        if (videoMode) toggleRecording() else takePhoto()
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val cv = ContentValues()
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "CLASSIC_${look.id}_${stamp()}.jpg")
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ClassicCamera")
        val opts = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv).build()
        flashOverlay.animate().cancel()
        flashOverlay.alpha = 0.85f
        flashOverlay.animate().alpha(0f).setDuration(260).start()
        ic.takePicture(opts, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                lastUri = r.savedUri
                showThumb()
            }

            override fun onError(e: ImageCaptureException) {
                toast("تعذر حفظ الصورة")
            }
        })
    }

    private fun toggleRecording() {
        val cur = recording
        if (cur != null) {
            cur.stop()
            return
        }
        val vc = videoCapture ?: return
        val cv = ContentValues()
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, "CLASSIC_${look.id}_${stamp()}.mp4")
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ClassicCamera")
        val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build()
        var pr = vc.output.prepareRecording(this, out)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) pr = pr.withAudioEnabled()
        recording = pr.start(ContextCompat.getMainExecutor(this)) { ev ->
            if (ev is VideoRecordEvent.Start) {
                fx.recStart = android.os.SystemClock.uptimeMillis()
                fx.recording = true
                recSeconds = 0
                recView.text = "● 00:00"
                recView.visibility = View.VISIBLE
                shutterInner.background = rounded(red, 10)
                main.postDelayed(tick, 1000)
            } else if (ev is VideoRecordEvent.Finalize) {
                fx.recording = false
                recording = null
                main.removeCallbacks(tick)
                recView.visibility = View.GONE
                shutterInner.background = rounded(red, 40)
                if (!ev.hasError()) {
                    lastUri = ev.outputResults.outputUri
                    showThumb()
                } else toast("تعذر حفظ الفيديو")
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (recording == null) return
            recSeconds++
            recView.text = String.format(Locale.US, "● %02d:%02d", recSeconds / 60, recSeconds % 60)
            main.postDelayed(this, 1000)
        }
    }

    // ---------- gallery ----------

    private fun showThumb() {
        val u = lastUri ?: return
        try {
            thumb.setImageBitmap(contentResolver.loadThumbnail(u, Size(200, 200), null))
        } catch (e: Exception) {
        }
    }

    private fun loadLatest() {
        try {
            val q = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?", arrayOf("%ClassicCamera%"),
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )
            q?.use {
                if (it.moveToFirst()) {
                    lastUri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it.getLong(0).toString())
                    showThumb()
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun openLast() {
        val u = lastUri ?: return
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, contentResolver.getType(u) ?: "image/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: Exception) {
            toast("لا يوجد تطبيق لعرضها")
        }
    }
}
