package dev.ehssan.classiccamera

import android.Manifest
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    // ----- palette -----
    private val bg = Color.rgb(8, 8, 9)
    private val surface = Color.rgb(21, 21, 23)
    private val surface2 = Color.rgb(34, 34, 37)
    private val hair = Color.rgb(44, 44, 48)
    private val ink = Color.rgb(245, 245, 242)
    private val sub = Color.rgb(142, 142, 147)
    private val amber = Color.rgb(242, 184, 75)
    private val red = Color.rgb(230, 66, 58)

    private val main = Handler(Looper.getMainLooper())
    private val fx = FxProcessor()

    private lateinit var previewView: PreviewView
    private lateinit var vf: FrameLayout
    private lateinit var flashOverlay: View
    private lateinit var grid: GridView
    private lateinit var recView: TextView
    private lateinit var counter: TextView
    private lateinit var countdownView: TextView
    private lateinit var focusRing: View
    private lateinit var tagView: TextView
    private lateinit var lensRow: LinearLayout
    private lateinit var lensScroll: HorizontalScrollView
    private lateinit var photoTab: TextView
    private lateinit var videoTab: TextView
    private lateinit var shutterInner: View
    private lateinit var thumb: ImageView
    private lateinit var flashBtn: ImageView
    private lateinit var timerBtn: ImageView
    private lateinit var timerBadge: TextView
    private lateinit var gridBtn: ImageView

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var audioRec: AudioRec? = null
    private var look: Look = Cams.all[0]
    private var front = false
    private var videoMode = false
    private var flash = ImageCapture.FLASH_MODE_OFF
    private var lastUri: Uri? = null
    private var recSeconds = 0
    private var counting = false
    private var timerSec = 0
    private var audioMode = VAudio.AUTO
    private var filmLimit = false
    private var gridOn = false
    private var developCard: View? = null
    private val lenses = HashMap<String, TextView>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun prefs() = getSharedPreferences("cc", Context.MODE_PRIVATE)
    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_SHORT).show()

    private fun rounded(c: Int, r: Int, stroke: Int = 0, sc: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(c)
        d.cornerRadius = dp(r).toFloat()
        if (stroke > 0) d.setStroke(dp(stroke), sc)
        return d
    }

    private fun label(t: String, sp: Float, c: Int = ink, weight: String = "sans-serif", spacing: Float = 0f): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = sp
        v.setTextColor(c)
        v.typeface = Typeface.create(weight, Typeface.NORMAL)
        if (spacing != 0f) v.letterSpacing = spacing
        return v
    }

    private fun tagOf(l: Look): String {
        val id = resources.getIdentifier("tag_" + l.id, "string", packageName)
        return if (id != 0) getString(id) else l.tag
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
        box.layoutDirection = View.LAYOUT_DIRECTION_LTR
        box.setPadding(dp(36), dp(36), dp(36), dp(36))
        val ic = ImageView(this)
        ic.setImageResource(R.drawable.ic_flip)
        ic.imageTintList = ColorStateList.valueOf(amber)
        box.addView(ic, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(label(getString(R.string.perm_title), 22f, ink, "sans-serif-medium").also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(18), 0, dp(8)) })
        box.addView(label(getString(R.string.perm_body), 14f, sub).also { it.gravity = Gravity.CENTER; it.setLineSpacing(0f, 1.2f) })
        val b = label(getString(R.string.perm_button), 15f, Color.BLACK, "sans-serif-medium")
        b.gravity = Gravity.CENTER
        b.background = rounded(amber, 28)
        b.setPadding(dp(28), dp(14), dp(28), dp(14))
        b.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        box.addView(b, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(26) })
        setContentView(box)
    }

    // ---------- UI ----------

    private fun iconBtn(res: Int): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.imageTintList = ColorStateList.valueOf(ink)
        v.setPadding(dp(10), dp(10), dp(10), dp(10))
        v.background = rounded(surface, 22)
        return v
    }

    private fun build() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)
        root.layoutDirection = View.LAYOUT_DIRECTION_LTR
        root.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            ins
        }

        // ----- top bar -----
        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(20), dp(10), dp(16), dp(10))
        val word = LinearLayout(this)
        word.orientation = LinearLayout.VERTICAL
        word.addView(label("CLASSIC", 15f, ink, "sans-serif-medium", 0.28f))
        word.addView(label("CAMERA", 10f, amber, "sans-serif-medium", 0.55f))
        top.addView(word, LinearLayout.LayoutParams(0, -2, 1f))

        fun add(v: View) {
            top.addView(v, LinearLayout.LayoutParams(dp(44), dp(44)).also { it.marginStart = dp(8) })
        }
        flashBtn = iconBtn(R.drawable.ic_flash_off)
        flashBtn.setOnClickListener {
            flash = when (flash) {
                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            applyFlash()
        }
        add(flashBtn)
        timerBtn = iconBtn(R.drawable.ic_timer)
        timerBtn.contentDescription = getString(R.string.cd_timer)
        timerBadge = label("", 9f, Color.BLACK, "sans-serif-medium")
        timerBadge.gravity = Gravity.CENTER
        timerBadge.background = rounded(amber, 8)
        timerBadge.setPadding(dp(4), 0, dp(4), 0)
        val tw = FrameLayout(this)
        tw.addView(timerBtn, FrameLayout.LayoutParams(-1, -1))
        tw.addView(timerBadge, FrameLayout.LayoutParams(-2, dp(15), Gravity.BOTTOM or Gravity.END))
        tw.setOnClickListener {
            timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
            prefs().edit().putInt("timer", timerSec).apply()
            updateTop()
        }
        add(tw)
        gridBtn = iconBtn(R.drawable.ic_grid)
        gridBtn.contentDescription = getString(R.string.cd_grid)
        gridBtn.setOnClickListener {
            gridOn = !gridOn
            prefs().edit().putBoolean("grid", gridOn).apply()
            updateTop()
        }
        add(gridBtn)
        val sb = iconBtn(R.drawable.ic_settings)
        sb.contentDescription = getString(R.string.cd_settings)
        sb.setOnClickListener { showSettings() }
        add(sb)
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        // ----- viewfinder -----
        vf = FrameLayout(this)
        vf.background = rounded(Color.BLACK, 24)
        vf.clipToOutline = true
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

        recView = label("", 13f, Color.WHITE, "sans-serif-medium", 0.05f)
        recView.background = rounded(Color.argb(200, 200, 34, 34), 16)
        recView.setPadding(dp(14), dp(6), dp(14), dp(6))
        recView.visibility = View.GONE
        vf.addView(recView, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(14) })

        counter = label("", 12f, ink, "sans-serif-medium", 0.08f)
        counter.background = rounded(Color.argb(160, 0, 0, 0), 14)
        counter.setPadding(dp(12), dp(5), dp(12), dp(5))
        counter.visibility = View.GONE
        vf.addView(counter, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.leftMargin = dp(14); it.bottomMargin = dp(14) })

        countdownView = label("", 110f, Color.WHITE, "sans-serif-thin")
        countdownView.setShadowLayer(20f, 0f, 0f, Color.BLACK)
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
        root.addView(vf, LinearLayout.LayoutParams(-1, 0, 1f).also { it.leftMargin = dp(12); it.rightMargin = dp(12) })

        // ----- lens picker -----
        tagView = label("", 12f, sub)
        tagView.gravity = Gravity.CENTER
        tagView.setPadding(dp(20), dp(14), dp(20), dp(2))
        tagView.maxLines = 1
        tagView.ellipsize = android.text.TextUtils.TruncateAt.END
        root.addView(tagView, LinearLayout.LayoutParams(-1, -2))

        lensScroll = HorizontalScrollView(this)
        lensScroll.isHorizontalScrollBarEnabled = false
        lensRow = LinearLayout(this)
        lensRow.gravity = Gravity.CENTER_VERTICAL
        lensRow.setPadding(dp(16), dp(8), dp(16), dp(8))
        for (l in Cams.all) {
            val t = label(l.name, 14f, sub, "sans-serif-medium")
            t.gravity = Gravity.CENTER
            t.setPadding(dp(16), 0, dp(16), 0)
            t.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                pick(l)
            }
            lenses[l.id] = t
            lensRow.addView(t, LinearLayout.LayoutParams(-2, dp(38)).also { it.marginEnd = dp(6) })
        }
        lensScroll.addView(lensRow)
        root.addView(lensScroll, LinearLayout.LayoutParams(-1, -2))

        // ----- mode switch -----
        val modeBox = LinearLayout(this)
        modeBox.gravity = Gravity.CENTER
        val pill = LinearLayout(this)
        pill.background = rounded(surface, 20)
        pill.setPadding(dp(3), dp(3), dp(3), dp(3))
        photoTab = label(getString(R.string.mode_photo), 11f, Color.BLACK, "sans-serif-medium", 0.16f)
        videoTab = label(getString(R.string.mode_video), 11f, sub, "sans-serif-medium", 0.16f)
        for (t in listOf(photoTab, videoTab)) {
            t.gravity = Gravity.CENTER
            t.setPadding(dp(22), dp(8), dp(22), dp(8))
            pill.addView(t)
        }
        photoTab.setOnClickListener { setMode(false) }
        videoTab.setOnClickListener { setMode(true) }
        modeBox.addView(pill)
        root.addView(modeBox, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })

        // ----- controls -----
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(32), dp(14), dp(32), dp(16))
        thumb = ImageView(this)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        thumb.background = rounded(surface, 14, 1, hair)
        thumb.clipToOutline = true
        thumb.contentDescription = getString(R.string.cd_gallery)
        thumb.setOnClickListener { openLast() }
        row.addView(thumb, LinearLayout.LayoutParams(dp(54), dp(54)))
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val shutter = FrameLayout(this)
        shutter.background = rounded(Color.TRANSPARENT, 44, 3, ink)
        shutter.contentDescription = getString(R.string.cd_shutter)
        shutterInner = View(this)
        shutter.addView(shutterInner, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        shutter.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            onShutter()
        }
        row.addView(shutter, LinearLayout.LayoutParams(dp(82), dp(82)))
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val flip = iconBtn(R.drawable.ic_flip)
        flip.contentDescription = getString(R.string.cd_flip)
        flip.setPadding(dp(14), dp(14), dp(14), dp(14))
        flip.background = rounded(surface, 27)
        flip.setOnClickListener {
            if (recording != null) return@setOnClickListener
            front = !front
            bind()
        }
        row.addView(flip, LinearLayout.LayoutParams(dp(54), dp(54)))
        root.addView(row, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        setMode(false)
        refreshLenses()
        updateTop()
        loadLatest()
    }

    private fun setShutter(state: Int) { // 0 photo, 1 video idle, 2 recording
        val lp = shutterInner.layoutParams as FrameLayout.LayoutParams
        when (state) {
            0 -> { lp.width = dp(64); lp.height = dp(64); shutterInner.background = rounded(ink, 32) }
            1 -> { lp.width = dp(64); lp.height = dp(64); shutterInner.background = rounded(red, 32) }
            else -> { lp.width = dp(30); lp.height = dp(30); shutterInner.background = rounded(red, 8) }
        }
        shutterInner.layoutParams = lp
    }

    private fun updateTop() {
        timerBtn.imageTintList = ColorStateList.valueOf(if (timerSec == 0) ink else amber)
        timerBadge.visibility = if (timerSec == 0) View.GONE else View.VISIBLE
        timerBadge.text = "${timerSec}s"
        gridBtn.imageTintList = ColorStateList.valueOf(if (gridOn) amber else ink)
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
            counter.text = getString(R.string.format_roll, shots(look.id), lim)
        } else counter.visibility = View.GONE
    }

    private fun refreshLenses() {
        for ((id, t) in lenses) {
            val on = id == look.id
            t.setTextColor(if (on) Color.BLACK else sub)
            t.background = if (on) rounded(ink, 19) else null
        }
        tagView.text = tagOf(look)
        lenses[look.id]?.let { c -> lensScroll.post { lensScroll.smoothScrollTo(c.left - (lensScroll.width - c.width) / 2, 0) } }
        if (::grid.isInitialized) {
            grid.aspect = look.aspect
            grid.invalidate()
            updateCounter()
        }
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

    private fun setMode(v: Boolean) {
        if (recording != null) return
        videoMode = v
        val on = rounded(ink, 17)
        photoTab.background = if (v) null else on
        videoTab.background = if (v) rounded(ink, 17) else null
        photoTab.setTextColor(if (v) sub else Color.BLACK)
        videoTab.setTextColor(if (v) Color.BLACK else sub)
        setShutter(if (v) 1 else 0)
    }

    private fun applyFlash() {
        imageCapture?.flashMode = flash
        val (res, cd, active) = when (flash) {
            ImageCapture.FLASH_MODE_AUTO -> Triple(R.drawable.ic_flash_auto, R.string.cd_flash_auto, true)
            ImageCapture.FLASH_MODE_ON -> Triple(R.drawable.ic_flash, R.string.cd_flash_on, true)
            else -> Triple(R.drawable.ic_flash_off, R.string.cd_flash_off, false)
        }
        flashBtn.setImageResource(res)
        flashBtn.contentDescription = getString(cd)
        flashBtn.imageTintList = ColorStateList.valueOf(if (active) amber else ink)
    }

    // ---------- camera ----------

    private fun pick(l: Look) {
        if (recording != null) {
            toast(R.string.toast_stop_first)
            return
        }
        val ratioChanged = l.aspect != look.aspect
        look = l
        fx.look = l
        prefs().edit().putString("look", l.id).apply()
        refreshLenses()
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
            toast(R.string.toast_cam_fail)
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
                .setTitle(R.string.film_end_title)
                .setMessage(getString(R.string.film_end_msg, lim, look.name))
                .setPositiveButton(R.string.film_new) { _, _ ->
                    prefs().edit().putInt("shots_${look.id}", 0).apply()
                    updateCounter()
                }
                .setNegativeButton(R.string.cancel, null)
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
                toast(R.string.toast_photo_fail)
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
                fx.recStart = SystemClock.uptimeMillis()
                fx.recording = true
                recSeconds = 0
                recView.text = "●  00:00"
                recView.visibility = View.VISIBLE
                setShutter(2)
                main.postDelayed(tick, 1000)
            } else if (ev is VideoRecordEvent.Finalize) {
                fx.recording = false
                recording = null
                audioRec = null
                main.removeCallbacks(tick)
                setShutter(1)
                if (ev.hasError()) {
                    recView.visibility = View.GONE
                    ar?.let { a -> Thread { a.stop() }.start() }
                    toast(R.string.toast_video_fail)
                } else {
                    val uri = ev.outputResults.outputUri
                    if (ar != null) {
                        recView.text = getString(R.string.rec_processing)
                        Thread {
                            ar.stop()
                            val ok = ar.mux(applicationContext, uri)
                            main.post {
                                recView.visibility = View.GONE
                                lastUri = uri
                                showThumb()
                                popThumb()
                                if (!ok) toast(R.string.toast_no_audio)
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
            recView.text = String.format(Locale.US, "●  %02d:%02d", recSeconds / 60, recSeconds % 60)
            main.postDelayed(this, 1000)
        }
    }

    // ---------- settings ----------

    private fun showSettings() {
        val d = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val scroll = android.widget.ScrollView(this)
        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.layoutDirection = View.LAYOUT_DIRECTION_LTR
        sheet.setPadding(dp(22), dp(10), dp(22), dp(28))
        val bgd = GradientDrawable()
        bgd.setColor(surface)
        val r = dp(28).toFloat()
        bgd.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        scroll.background = bgd
        scroll.addView(sheet)

        val handle = View(this)
        handle.background = rounded(hair, 3)
        sheet.addView(handle, LinearLayout.LayoutParams(dp(40), dp(5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = dp(14) })
        sheet.addView(label(getString(R.string.settings_title), 22f, ink, "sans-serif-medium"))

        fun section(t: String) = label(t, 11f, amber, "sans-serif-medium", 0.2f).also { it.setPadding(0, dp(24), 0, dp(4)) }
        fun divider() = View(this).also { it.setBackgroundColor(hair) }
        fun switchRow(t: String, desc: String?, on: Boolean, ch: (Boolean) -> Unit): LinearLayout {
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(12), 0, dp(12))
            val tx = LinearLayout(this)
            tx.orientation = LinearLayout.VERTICAL
            tx.addView(label(t, 15f, ink, "sans-serif-medium"))
            if (desc != null) tx.addView(label(desc, 12f, sub).also { it.setPadding(0, dp(2), dp(12), 0) })
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            val s = android.widget.Switch(this)
            s.isChecked = on
            s.thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Color.WHITE, Color.rgb(170, 170, 175)))
            s.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(amber, surface2))
            s.setOnCheckedChangeListener { _, v -> ch(v) }
            row.addView(s)
            return row
        }

        sheet.addView(section(getString(R.string.sec_sound)))
        sheet.addView(switchRow(getString(R.string.set_sfx), getString(R.string.set_sfx_d), Sfx.enabled) {
            Sfx.enabled = it
            prefs().edit().putBoolean("sound", it).apply()
            if (it) Sfx.shutter(look.id)
        })
        sheet.addView(divider(), LinearLayout.LayoutParams(-1, 1))
        sheet.addView(label(getString(R.string.set_vsound), 15f, ink, "sans-serif-medium").also { it.setPadding(0, dp(14), 0, dp(10)) })
        val seg = LinearLayout(this)
        seg.background = rounded(bg, 14)
        seg.setPadding(dp(3), dp(3), dp(3), dp(3))
        val desc = label("", 12f, sub)
        desc.setPadding(0, dp(10), 0, 0)
        fun segUpdate() {
            for (i in 0 until seg.childCount) {
                val tv = seg.getChildAt(i) as TextView
                val sel = (tv.tag as Int) == audioMode
                tv.setTextColor(if (sel) Color.BLACK else sub)
                tv.background = if (sel) rounded(ink, 11) else null
            }
            desc.text = getString(
                when (audioMode) {
                    VAudio.AUTO -> R.string.vs_auto_d
                    VAudio.NORMAL -> R.string.vs_normal_d
                    else -> R.string.vs_off_d
                }
            )
        }
        for ((m, res) in listOf(VAudio.AUTO to R.string.vs_auto, VAudio.NORMAL to R.string.vs_normal, VAudio.OFF to R.string.vs_off)) {
            val t = label(getString(res), 13f, sub, "sans-serif-medium")
            t.gravity = Gravity.CENTER
            t.tag = m
            t.setPadding(0, dp(10), 0, dp(10))
            t.setOnClickListener {
                audioMode = m
                prefs().edit().putInt("audioMode", m).apply()
                segUpdate()
            }
            seg.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        sheet.addView(seg, LinearLayout.LayoutParams(-1, -2))
        sheet.addView(desc)
        segUpdate()

        sheet.addView(section(getString(R.string.sec_picture)))
        sheet.addView(label(getString(R.string.set_strength), 15f, ink, "sans-serif-medium").also { it.setPadding(0, dp(12), 0, dp(4)) })
        val sb = SeekBar(this)
        sb.max = 100
        sb.progress = (fx.strength * 100).toInt()
        sb.progressTintList = ColorStateList.valueOf(amber)
        sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                fx.strength = p / 100f
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                prefs().edit().putInt("strength", s?.progress ?: 100).apply()
            }
        })
        sheet.addView(sb, LinearLayout.LayoutParams(-1, -2))
        sheet.addView(divider(), LinearLayout.LayoutParams(-1, 1).also { it.topMargin = dp(8) })
        sheet.addView(switchRow(getString(R.string.set_overlay), getString(R.string.set_overlay_d), fx.overlays) {
            fx.overlays = it
            prefs().edit().putBoolean("overlays", it).apply()
        })
        sheet.addView(divider(), LinearLayout.LayoutParams(-1, 1))
        sheet.addView(switchRow(getString(R.string.set_grid), null, gridOn) {
            gridOn = it
            prefs().edit().putBoolean("grid", it).apply()
            updateTop()
        })

        sheet.addView(section(getString(R.string.sec_film)))
        sheet.addView(switchRow(getString(R.string.set_roll), getString(R.string.set_roll_d), filmLimit) {
            filmLimit = it
            prefs().edit().putBoolean("filmLimit", it).apply()
            updateCounter()
        })

        d.setContentView(scroll)
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.BOTTOM)
        }
        d.show()
    }

    // ---------- gallery ----------

    private fun showThumb() {
        val u = lastUri ?: return
        try {
            thumb.setImageBitmap(contentResolver.loadThumbnail(u, Size(220, 220), null))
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
            toast(R.string.toast_no_viewer)
        }
    }
}

/** Rule-of-thirds lines over the visible picture area. */
private class GridView(ctx: Context) : View(ctx) {
    var on = false
    var aspect = 0.75f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.color = Color.argb(110, 255, 255, 255)
        it.strokeWidth = 1.2f * ctx.resources.displayMetrics.density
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
