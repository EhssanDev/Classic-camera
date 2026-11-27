package dev.ehssan.classiccamera

import android.Manifest
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.SeekBar
import androidx.camera.core.FocusMeteringAction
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
import androidx.camera.video.FallbackStrategy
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
    private lateinit var hscroll: HorizontalScrollView
    private lateinit var vf: FrameLayout
    private lateinit var grid: GridView
    private lateinit var countdownView: TextView
    private lateinit var counter: TextView
    private lateinit var timerBtn: TextView
    private lateinit var gridBtn: TextView
    private lateinit var focusRing: View
    private var developCard: View? = null
    private var audioRec: AudioRec? = null
    private var counting = false
    private var timerSec = 0
    private var audioMode = VAudio.AUTO
    private var filmLimit = false
    private var gridOn = false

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
        Sfx.enabled = prefs().getBoolean("sound", true)
        audioMode = prefs().getInt("audioMode", VAudio.AUTO)
        timerSec = prefs().getInt("timer", 0)
        filmLimit = prefs().getBoolean("filmLimit", false)
        gridOn = prefs().getBoolean("grid", false)
        fx.strength = prefs().getInt("strength", 100) / 100f
        fx.overlays = prefs().getBoolean("overlays", true)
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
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
        fun chip(t: String): TextView {
            val c = label(t, 13f, Color.WHITE, true)
            c.setPadding(dp(11), dp(8), dp(11), dp(8))
            c.background = rounded(panel, 18)
            top.addView(c, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(6) })
            return c
        }
        timerBtn = chip("")
        timerBtn.setOnClickListener {
            timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
            prefs().edit().putInt("timer", timerSec).apply()
            updateTop()
        }
        gridBtn = chip("▦")
        gridBtn.setOnClickListener {
            gridOn = !gridOn
            prefs().edit().putBoolean("grid", gridOn).apply()
            updateTop()
        }
        flashBtn = chip("")
        flashBtn.setOnClickListener {
            flash = when (flash) {
                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            applyFlash()
        }
        chip("⚙").setOnClickListener { showSettings() }
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        // viewfinder
        vf = FrameLayout(this)
        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.setBackgroundColor(Color.BLACK)
        vf.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        grid = GridView(this)
        vf.addView(grid, FrameLayout.LayoutParams(-1, -1))
        flashOverlay = View(this)
        flashOverlay.setBackgroundColor(Color.WHITE)
        flashOverlay.alpha = 0f
        vf.addView(flashOverlay, FrameLayout.LayoutParams(-1, -1))
        recView = label("", 14f, Color.WHITE, true)
        recView.background = rounded(Color.argb(170, 200, 30, 30), 14)
        recView.setPadding(dp(12), dp(5), dp(12), dp(5))
        recView.visibility = View.GONE
        vf.addView(recView, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(12) })
        counter = label("", 12f, Color.WHITE, true)
        counter.background = rounded(Color.argb(150, 0, 0, 0), 12)
        counter.setPadding(dp(10), dp(4), dp(10), dp(4))
        counter.visibility = View.GONE
        vf.addView(counter, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.leftMargin = dp(12); it.bottomMargin = dp(12) })
        countdownView = label("", 96f, Color.WHITE, true)
        countdownView.setShadowLayer(16f, 0f, 0f, Color.BLACK)
        countdownView.visibility = View.GONE
        vf.addView(countdownView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        focusRing = View(this)
        focusRing.background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(Color.TRANSPARENT); it.setStroke(dp(2), amber) }
        focusRing.alpha = 0f
        vf.addView(focusRing, FrameLayout.LayoutParams(dp(72), dp(72)))

        val zoom = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return true
                val z = cam.cameraInfo.zoomState.value
                if (z != null) cam.cameraControl.setZoomRatio((z.zoomRatio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio))
                return true
            }
        })
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                focusAt(e.x, e.y)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: e2.x)
                if (Math.abs(vx) > 900 && Math.abs(dx) > Math.abs(e2.y - (e1?.y ?: e2.y))) step(if (dx < 0) 1 else -1)
                return true
            }
        })
        previewView.setOnTouchListener { _, e ->
            zoom.onTouchEvent(e)
            if (!zoom.isInProgress && e.pointerCount == 1) taps.onTouchEvent(e)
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
        hscroll = hs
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
        updateTop()
        loadLatest()
    }

    private fun updateTop() {
        timerBtn.text = if (timerSec == 0) "⏱" else "⏱ $timerSec"
        timerBtn.setTextColor(if (timerSec == 0) Color.WHITE else amber)
        gridBtn.setTextColor(if (gridOn) amber else Color.WHITE)
        grid.on = gridOn
        grid.aspect = look.aspect
        grid.invalidate()
        applyFlash()
        updateCounter()
    }

    private fun shots(id: String) = prefs().getInt("shots_$id", 0)

    private fun updateCounter() {
        val lim = Cams.exposures(look.id)
        if (filmLimit && lim > 0) {
            counter.visibility = View.VISIBLE
            counter.text = "🎞 ${shots(look.id)}/$lim"
        } else counter.visibility = View.GONE
    }

    private fun step(d: Int) {
        val i = Cams.all.indexOfFirst { it.id == look.id }
        val n = (i + d).coerceIn(0, Cams.all.size - 1)
        if (n != i) pick(Cams.all[n])
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        try {
            val pt = previewView.meteringPointFactory.createPoint(x, y)
            cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pt).build())
        } catch (e: Exception) {
        }
        focusRing.translationX = x - dp(36)
        focusRing.translationY = y - dp(36)
        focusRing.animate().cancel()
        focusRing.alpha = 1f
        focusRing.scaleX = 1.5f
        focusRing.scaleY = 1.5f
        focusRing.animate().scaleX(1f).scaleY(1f).setDuration(180).withEndAction {
            focusRing.animate().alpha(0f).setStartDelay(600).setDuration(300).start()
        }.start()
    }

    private fun refreshCards() {
        for ((id, c) in cards) {
            val on = id == look.id
            c.background = if (on) rounded(Color.argb(40, 245, 184, 61), 14, 2, amber) else rounded(Color.rgb(36, 32, 28), 14)
        }
        tagView.text = look.name + " · " + look.tag
        cards[look.id]?.let { c -> hscroll.post { hscroll.smoothScrollTo(c.left - dp(120), 0) } }
        if (::grid.isInitialized) {
            grid.aspect = look.aspect
            grid.invalidate()
            updateCounter()
        }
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
        if (counting) {
            cancelCountdown()
            return
        }
        if (recording != null) {
            stopRecording()
            return
        }
        if (timerSec > 0) startCountdown(timerSec) else fire()
    }

    private fun fire() {
        if (videoMode) startRecording() else takePhoto()
    }

    private val countRun = object : Runnable {
        override fun run() {
            val n = (countdownView.tag as? Int) ?: 0
            if (n <= 0) {
                counting = false
                countdownView.visibility = View.GONE
                fire()
                return
            }
            countdownView.text = n.toString()
            countdownView.tag = n - 1
            Sfx.tick()
            main.postDelayed(this, 1000)
        }
    }

    private fun startCountdown(n: Int) {
        counting = true
        countdownView.tag = n
        countdownView.visibility = View.VISIBLE
        countRun.run()
    }

    private fun cancelCountdown() {
        counting = false
        main.removeCallbacks(countRun)
        countdownView.visibility = View.GONE
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val lim = Cams.exposures(look.id)
        if (filmLimit && lim > 0 && shots(look.id) >= lim) {
            Sfx.filmEnd()
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("انتهى الفيلم")
                .setMessage("استهلكت ${lim} صورة في ${look.name}. هل تريد تركيب فيلم جديد؟")
                .setPositiveButton("فيلم جديد") { _, _ ->
                    prefs().edit().putInt("shots_${look.id}", 0).apply()
                    updateCounter()
                }
                .setNegativeButton("إلغاء", null)
                .show()
            return
        }
        val cv = ContentValues()
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "CLASSIC_${look.id}_${stamp()}.jpg")
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ClassicCamera")
        val opts = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv).build()
        Sfx.shutter(look.id)
        flashOverlay.animate().cancel()
        flashOverlay.alpha = 0.85f
        flashOverlay.animate().alpha(0f).setDuration(260).start()
        val id = look.id
        ic.takePicture(opts, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                lastUri = r.savedUri
                showThumb()
                if (lim > 0) prefs().edit().putInt("shots_$id", shots(id) + 1).apply()
                updateCounter()
                if (id == "instant") r.savedUri?.let { showDevelop(it) } else popThumb()
            }

            override fun onError(e: ImageCaptureException) {
                toast("تعذر حفظ الصورة")
            }
        })
    }

    private fun popThumb() {
        thumb.animate().cancel()
        thumb.scaleX = 0.7f
        thumb.scaleY = 0.7f
        thumb.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
    }

    /** The instant photo slides out and slowly develops. */
    private fun showDevelop(u: Uri) {
        val bmp = try {
            contentResolver.loadThumbnail(u, Size(600, 720), null)
        } catch (e: Exception) {
            return
        }
        developCard?.let { vf.removeView(it) }
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = rounded(Color.rgb(238, 233, 222), 4)
        card.setPadding(dp(8), dp(8), dp(8), dp(30))
        val iv = ImageView(this)
        iv.setImageBitmap(bmp)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        card.addView(iv, LinearLayout.LayoutParams(dp(150), dp(150)))
        vf.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).also { it.rightMargin = dp(14); it.bottomMargin = dp(14) })
        developCard = card
        card.rotation = 3f
        card.translationY = dp(300).toFloat()
        card.animate().translationY(0f).setDuration(900).start()
        Sfx.develop()
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = 6000
        va.addUpdateListener {
            val t = it.animatedValue as Float
            val cm = ColorMatrix()
            cm.setSaturation(t * t)
            val b = 0.1f + 0.9f * t
            cm.postConcat(ColorMatrix(floatArrayOf(b, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
            iv.colorFilter = ColorMatrixColorFilter(cm)
        }
        va.start()
        val hide = Runnable {
            card.animate().alpha(0f).setDuration(400).withEndAction { vf.removeView(card) }.start()
        }
        card.setOnClickListener {
            main.removeCallbacks(hide)
            hide.run()
        }
        main.postDelayed(hide, 10000)
    }

    private fun startRecording() {
        Sfx.recStart(look.id)
        main.postDelayed({ beginRecording() }, if (Sfx.enabled) 170L else 0L)
    }

    private fun beginRecording() {
        val vc = videoCapture ?: return
        val cv = ContentValues()
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, "CLASSIC_${look.id}_${stamp()}.mp4")
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ClassicCamera")
        val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build()
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val prof = if (hasMic) VAudio.profile(look, audioMode) else null
        val ar = if (prof != null) AudioRec(prof) else null
        audioRec = ar
        val pr = vc.output.prepareRecording(this, out)
        recording = pr.start(ContextCompat.getMainExecutor(this)) { ev ->
            if (ev is VideoRecordEvent.Start) {
                ar?.start()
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
                audioRec = null
                main.removeCallbacks(tick)
                shutterInner.background = rounded(red, 40)
                if (ev.hasError()) {
                    recView.visibility = View.GONE
                    ar?.let { a -> Thread { a.stop() }.start() }
                    toast("تعذر حفظ الفيديو")
                } else {
                    val uri = ev.outputResults.outputUri
                    if (ar != null) {
                        recView.text = "جارٍ إضافة الصوت الكلاسيكي…"
                        Thread {
                            ar.stop()
                            val ok = ar.mux(applicationContext, uri)
                            main.post {
                                recView.visibility = View.GONE
                                lastUri = uri
                                showThumb()
                                popThumb()
                                if (!ok) toast("حُفظ الفيديو بدون صوت")
                            }
                        }.start()
                    } else {
                        recView.visibility = View.GONE
                        lastUri = uri
                        showThumb()
                        popThumb()
                    }
                }
            }
        }
    }

    private fun stopRecording() {
        val r = recording ?: return
        val ar = audioRec
        Thread { ar?.stop() }.start()
        r.stop()
        val id = look.id
        main.postDelayed({ Sfx.recStop(id) }, 150)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (recording == null) return
            recSeconds++
            recView.text = String.format(Locale.US, "● %02d:%02d", recSeconds / 60, recSeconds % 60)
            main.postDelayed(this, 1000)
        }
    }

    // ---------- settings ----------

    private fun showSettings() {
        val d = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setPadding(dp(20), dp(16), dp(20), dp(24))
        val bgd = GradientDrawable()
        bgd.setColor(panel)
        bgd.cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
        sheet.background = bgd

        fun title(t: String) = label(t, 13f, sub, true).also { it.setPadding(0, dp(14), 0, dp(6)) }
        fun switchRow(t: String, desc: String?, on: Boolean, ch: (Boolean) -> Unit): LinearLayout {
            val r = LinearLayout(this)
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(8), 0, dp(8))
            val tx = LinearLayout(this)
            tx.orientation = LinearLayout.VERTICAL
            tx.addView(label(t, 15f, Color.WHITE, true))
            if (desc != null) tx.addView(label(desc, 12f, sub))
            r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            val s = android.widget.Switch(this)
            s.isChecked = on
            s.thumbTintList = ColorStateList.valueOf(amber)
            s.trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.argb(130, 245, 184, 61), Color.rgb(70, 64, 58))
            )
            s.setOnCheckedChangeListener { _, v -> ch(v) }
            r.addView(s)
            return r
        }

        sheet.addView(label("الإعدادات", 20f, Color.WHITE, true))

        sheet.addView(title("الصوت"))
        sheet.addView(switchRow("المؤثرات الصوتية الكلاسيكية", "صوت الغالق والتحويل والمؤقّت لكل كاميرا", Sfx.enabled) {
            Sfx.enabled = it
            prefs().edit().putBoolean("sound", it).apply()
            if (it) Sfx.shutter(look.id)
        })
        sheet.addView(label("صوت الفيديو", 15f, Color.WHITE, true).also { it.setPadding(0, dp(10), 0, dp(6)) })
        val seg = LinearLayout(this)
        val desc = label("", 12f, sub)
        fun segUpdate() {
            for (i in 0 until seg.childCount) {
                val m = (seg.getChildAt(i).tag as Int)
                val sel = m == audioMode
                (seg.getChildAt(i) as TextView).setTextColor(if (sel) Color.BLACK else Color.WHITE)
                seg.getChildAt(i).background = rounded(if (sel) amber else Color.rgb(44, 40, 36), 12)
            }
            desc.text = when (audioMode) {
                VAudio.AUTO -> "تخفيض جودة الصوت تلقائياً ليناسب الكاميرا المختارة (شريط قديم، همس، ترددات محدودة)."
                VAudio.NORMAL -> "صوت واضح بجودة عادية."
                else -> "فيديو صامت مثل أفلام الزمن الأول."
            }
        }
        for (m in listOf(VAudio.AUTO, VAudio.NORMAL, VAudio.OFF)) {
            val t = label(VAudio.describe(m), 14f, Color.WHITE, true)
            t.gravity = Gravity.CENTER
            t.tag = m
            t.setPadding(0, dp(10), 0, dp(10))
            t.setOnClickListener {
                audioMode = m
                prefs().edit().putInt("audioMode", m).apply()
                segUpdate()
            }
            seg.addView(t, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = dp(6) })
        }
        sheet.addView(seg)
        desc.setPadding(0, dp(6), 0, 0)
        sheet.addView(desc)
        segUpdate()

        sheet.addView(title("الصورة"))
        sheet.addView(label("قوة التأثير", 15f, Color.WHITE, true))
        val sb = SeekBar(this)
        sb.max = 100
        sb.progress = (fx.strength * 100).toInt()
        sb.progressTintList = ColorStateList.valueOf(amber)
        sb.thumbTintList = ColorStateList.valueOf(amber)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                fx.strength = p / 100f
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                prefs().edit().putInt("strength", s?.progress ?: 100).apply()
            }
        })
        sheet.addView(sb)
        sheet.addView(switchRow("الطباعة على الصورة", "التاريخ البرتقالي وشاشة الكاميرا", fx.overlays) {
            fx.overlays = it
            prefs().edit().putBoolean("overlays", it).apply()
        })
        sheet.addView(switchRow("شبكة التكوين", null, gridOn) {
            gridOn = it
            prefs().edit().putBoolean("grid", it).apply()
            updateTop()
        })

        sheet.addView(title("تجربة الفيلم"))
        sheet.addView(switchRow("حدّ الفيلم الحقيقي", "عدد صور محدود لكل كاميرا مثل الفيلم الفعلي", filmLimit) {
            filmLimit = it
            prefs().edit().putBoolean("filmLimit", it).apply()
            updateCounter()
        })

        d.setContentView(sheet)
        d.window?.let { w ->
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            w.setLayout(WindowManagerLP.MATCH, WindowManagerLP.WRAP)
            w.setGravity(Gravity.BOTTOM)
        }
        d.show()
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

private object WindowManagerLP {
    const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
}

/** Rule-of-thirds lines over the visible picture area. */
private class GridView(ctx: Context) : View(ctx) {
    var on = false
    var aspect = 0.75f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.color = Color.argb(110, 255, 255, 255)
        it.strokeWidth = 1.5f * ctx.resources.displayMetrics.density
    }

    override fun onDraw(c: Canvas) {
        if (!on) return
        var w = width.toFloat()
        var h = height.toFloat()
        if (w / h > aspect) w = h * aspect else h = w / aspect
        val l = (width - w) / 2
        val t = (height - h) / 2
        for (i in 1..2) {
            c.drawLine(l + w * i / 3, t, l + w * i / 3, t + h, p)
            c.drawLine(l, t + h * i / 3, l + w, t + h * i / 3, p)
        }
    }
}
