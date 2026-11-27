package dev.ehssan.classiccamera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor

private const val VERT = """
attribute vec4 aPos;
attribute vec2 aUv;
varying vec2 vUv;
void main() {
    gl_Position = aPos;
    vUv = aUv;
}
"""

private const val FRAG = """
#extension GL_OES_EGL_image_external : require
precision highp float;
varying vec2 vUv;
uniform samplerExternalOES sTex;
uniform sampler2D sOv;
uniform mat4 uM;
uniform vec2 uRes;
uniform float uTime;
uniform float uFrame;
uniform float uCam;
uniform vec4 uTone;
uniform vec3 uShadow;
uniform vec3 uHigh;
uniform vec4 uFx1;   // grain, grainSize, vignette, halation
uniform vec4 uFx2;   // blur, chroma, scan, bleed
uniform vec4 uFx3;   // flicker, weave, dust, leak
uniform vec4 uFx4;   // pixel, bw, frame, band
uniform vec4 uFx5;   // edgeBlur
uniform vec4 uWin;
uniform float uOv;
uniform float uMix;

const vec3 W = vec3(0.2126, 0.7152, 0.0722);

float hs(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec3 src(vec2 p) {
    return texture2D(sTex, (uM * vec4(p, 0.0, 1.0)).xy).rgb;
}

void main() {
    vec2 uv = vUv;
    float framed = uFx4.z;
    float inside = 1.0;
    vec2 p = uv;
    vec2 pr = uRes;
    if (framed > 0.5) {
        if (uv.x < uWin.x || uv.x > uWin.x + uWin.z || uv.y < uWin.y || uv.y > uWin.y + uWin.w) inside = 0.0;
        p = (uv - uWin.xy) / uWin.zw;
        pr = uRes * uWin.zw;
        float wa = pr.x / pr.y;
        float fa = uRes.x / uRes.y;
        if (wa < fa) p.x = 0.5 + (p.x - 0.5) * wa / fa;
        else p.y = 0.5 + (p.y - 0.5) * fa / wa;
    }
    float k = pr.x / 1080.0;
    float asp = pr.x / pr.y;
    vec2 q = p;

    // film gate weave and tape tracking noise move the picture
    float tick = floor(uTime * 16.0);
    q += uFx3.y * vec2(hs(vec2(tick, 1.0)) - 0.5, hs(vec2(tick, 2.0)) - 0.5);
    if (uFx4.w > 0.0) {
        float t2 = floor(uTime * 20.0);
        float by = hs(vec2(t2, 7.0));
        if (abs(q.y - by) < 0.012 && hs(vec2(t2, 9.0)) > 0.8)
            q.x += (hs(vec2(q.y * 90.0, t2)) - 0.5) * 0.06 * uFx4.w;
        if (q.y < 0.05) q.x += sin(q.y * 220.0 + uTime * 30.0) * 0.004 * uFx4.w;
    }
    // low resolution sensors
    if (uFx4.x > 0.5) {
        vec2 cell = vec2(uFx4.x * k) / pr;
        q = (floor(q / cell) + 0.5) * cell;
    }

    vec2 dc = (q - 0.5) * vec2(asp, 1.0);
    float dist = length(dc);
    vec2 px = vec2(1.0) / pr;

    // chromatic aberration grows towards the edges
    vec2 ca = dc * uFx2.y * k * 6.0 * px;
    vec3 c;
    if (uFx2.y > 0.01) c = vec3(src(q + ca).r, src(q).g, src(q - ca).b);
    else c = src(q);

    // lens softness, stronger at the edges for toy lenses
    float br = uFx2.x * k * (1.0 + uFx5.x * dist * 2.0);
    if (br > 0.05) {
        vec3 a = c;
        for (int i = 0; i < 8; i++) {
            float an = float(i) * 0.785398;
            a += src(q + vec2(cos(an), sin(an)) * br * px);
        }
        c = mix(c, a / 9.0, 0.75);
    }

    // tape colour bleeding: chroma smeared sideways
    if (uFx2.w > 0.0) {
        vec3 s = c;
        for (int i = 1; i <= 4; i++) {
            float o = float(i) * uFx2.w * 3.0 * k * px.x;
            s += src(q + vec2(o, 0.0)) + src(q - vec2(o, 0.0));
        }
        s /= 9.0;
        c = vec3(dot(c, W)) + (s - vec3(dot(s, W)));
    }

    // halation: bright areas glow warm
    if (uFx1.w > 0.0) {
        vec3 g = vec3(0.0);
        float hr = 14.0 * k;
        for (int i = 0; i < 8; i++) {
            float an = float(i) * 0.785398 + 0.4;
            g += max(src(q + vec2(cos(an), sin(an)) * hr * px) - 0.62, 0.0);
        }
        c += g / 8.0 * vec3(1.0, 0.55, 0.38) * uFx1.w * 1.6;
    }

    // tone
    float l = dot(c, W);
    float sat = uTone.z;
    c = mix(vec3(l), c, sat);
    c = (c - 0.5) * uTone.x + 0.5;
    c *= uTone.y;
    l = clamp(dot(c, W), 0.0, 1.0);
    c += uShadow * (1.0 - smoothstep(0.0, 0.6, l));
    c *= mix(vec3(1.0), uHigh, smoothstep(0.35, 1.0, l));
    c = c * (1.0 - uTone.w) + uTone.w;
    if (uFx4.y > 0.5) c = vec3(dot(c, W)) * mix(vec3(1.0), uHigh, 0.5);

    // scanlines
    if (uFx2.z > 0.0) c *= 1.0 - uFx2.z * 0.45 * (0.5 + 0.5 * sin(p.y * 480.0 * 3.14159));

    // flicker
    c *= 1.0 + uFx3.x * (hs(vec2(floor(uTime * 18.0), 3.0)) - 0.5) * 2.0;

    // grain, strongest in the mid-tones
    if (uFx1.x > 0.0) {
        float gs = max(1.0, uFx1.y * k);
        float gn = hs(floor(gl_FragCoord.xy / gs) + uFrame * vec2(17.0, 31.0)) - 0.5;
        float mid = 0.55 + 0.45 * (1.0 - abs(l * 2.0 - 1.0));
        c += gn * uFx1.x * 2.0 * mid;
    }

    // dust and scratches
    if (uFx3.z > 0.0) {
        float t3 = floor(uTime * 12.0);
        vec2 dcell = floor(p * vec2(260.0, 260.0 / asp));
        float d = step(0.9985, hs(dcell + t3 * 3.1));
        float sx = hs(vec2(t3, 5.0));
        float sc = smoothstep(0.0016, 0.0, abs(p.x - sx)) * step(0.75, hs(vec2(t3, 6.0)));
        c += (d * 0.8 + sc * 0.45) * uFx3.z;
    }

    // vignette
    c *= 1.0 - uFx1.z * smoothstep(0.3, 0.95, dist * 1.25);

    // light leak, drifting slowly
    if (uFx3.w > 0.0) {
        vec2 lp = vec2(0.5 + 0.62 * sin(uTime * 0.17 + uCam), 0.5 + 0.62 * cos(uTime * 0.12 + uCam * 2.0));
        float lk = exp(-dot(p - lp, p - lp) * 7.0) * uFx3.w;
        vec3 lc = vec3(1.0, 0.42, 0.12);
        c = 1.0 - (1.0 - c) * (1.0 - lk * lc);
    }

    c = mix(src(p), c, uMix);
    c = clamp(c, 0.0, 1.0);

    vec3 outc = c;
    if (framed > 0.5) {
        vec3 paper = vec3(0.93, 0.91, 0.86) * (0.97 + 0.03 * hs(uv * uRes));
        outc = mix(paper, c, inside);
    }
    vec4 o = texture2D(sOv, vec2(uv.x, 1.0 - uv.y));
    outc = outc * (1.0 - o.a * uOv) + o.rgb * uOv;
    gl_FragColor = vec4(outc, 1.0);
}
"""

private class Core {
    val dpy: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    var cfg: EGLConfig? = null
    var pb: EGLSurface = EGL14.EGL_NO_SURFACE

    fun init() {
        val v = IntArray(2)
        EGL14.eglInitialize(dpy, v, 0, v, 1)
        val base = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val rec = base + intArrayOf(0x3142, 1, EGL14.EGL_NONE) // EGL_RECORDABLE_ANDROID
        if (!EGL14.eglChooseConfig(dpy, rec, 0, cfgs, 0, 1, n, 0) || n[0] == 0) {
            EGL14.eglChooseConfig(dpy, base + intArrayOf(EGL14.EGL_NONE), 0, cfgs, 0, 1, n, 0)
        }
        cfg = cfgs[0]
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        pb = EGL14.eglCreatePbufferSurface(dpy, cfg, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(dpy, pb, pb, ctx)
    }

    fun window(s: Surface): EGLSurface = EGL14.eglCreateWindowSurface(dpy, cfg, s, intArrayOf(EGL14.EGL_NONE), 0)
    fun current(s: EGLSurface) { EGL14.eglMakeCurrent(dpy, s, s, ctx) }
    fun destroy(s: EGLSurface) { EGL14.eglDestroySurface(dpy, s) }

    fun release() {
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (pb != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, pb)
        if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
        EGL14.eglTerminate(dpy)
    }
}

private class Out(val output: SurfaceOutput, val surface: Surface, val egl: EGLSurface, val w: Int, val h: Int)

/** Tells CameraX to send preview, photo and video frames through [FxProcessor]. */
class FxEffect(p: FxProcessor) : CameraEffect(
    PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE, p.executor, p, { }
)

/** Applies the selected vintage look on the GPU to every stream, so what you see is what you get. */
class FxProcessor : SurfaceProcessor {

    private val thread = HandlerThread("classic-fx").also { it.start() }
    private val handler = Handler(thread.looper)
    val executor = Executor { handler.post(it) }

    @Volatile var look: Look = Cams.all[0]
    @Volatile var recording = false
    @Volatile var strength = 1f
    @Volatile var overlays = true
    @Volatile var recStart = 0L

    private var core: Core? = null
    private var prog = 0
    private var oesTex = 0
    private var ovTex = 0
    private var st: SurfaceTexture? = null
    private var inSurface: Surface? = null
    private val outs = ArrayList<Out>()
    private val texM = FloatArray(16)
    private val outM = FloatArray(16)
    private val t0 = SystemClock.uptimeMillis()
    private var frame = 0
    private var ovKey = ""
    private var vbuf: FloatBuffer? = null
    private val loc = HashMap<String, Int>()

    private fun u(n: String): Int = loc.getOrPut(n) { GLES20.glGetUniformLocation(prog, n) }

    private fun ensureGl() {
        if (core != null) return
        val c = Core()
        c.init()
        core = c
        prog = link(VERT, FRAG)
        val t = IntArray(2)
        GLES20.glGenTextures(2, t, 0)
        oesTex = t[0]
        ovTex = t[1]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        for ((a, b) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE
        )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, a, b)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex)
        for ((a, b) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE
        )) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, a, b)
        val v = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
        vbuf = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().also { it.put(v).position(0) }
        loc.clear()
    }

    private fun link(v: String, f: String): Int {
        fun sh(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, v))
        GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, f))
        GLES20.glLinkProgram(p)
        return p
    }

    override fun onInputSurface(request: SurfaceRequest) {
        handler.post {
            ensureGl()
            core?.current(core!!.pb)
            val t = SurfaceTexture(oesTex)
            t.setDefaultBufferSize(request.resolution.width, request.resolution.height)
            val s = Surface(t)
            st = t
            inSurface = s
            t.setOnFrameAvailableListener({ draw() }, handler)
            request.provideSurface(s, executor) {
                t.setOnFrameAvailableListener(null)
                if (st === t) st = null
                t.release()
                s.release()
            }
        }
    }

    override fun onOutputSurface(output: SurfaceOutput) {
        handler.post {
            ensureGl()
            val c = core!!
            val s = output.getSurface(executor) {
                handler.post {
                    outs.firstOrNull { o -> o.output === output }?.let { o ->
                        outs.remove(o)
                        c.destroy(o.egl)
                    }
                    output.close()
                }
            }
            val egl = c.window(s)
            outs.add(Out(output, s, egl, output.size.width, output.size.height))
        }
    }

    private fun uploadOverlay(l: Look) {
        val rec = recording
        val sec = if (rec) (SystemClock.uptimeMillis() - recStart) / 1000 else 0L
        val key = Overlay.key(l, rec, sec)
        if (key == ovKey) return
        ovKey = key
        val bmp: Bitmap = Overlay.make(l, rec, sec)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
    }

    private fun draw() {
        val c = core ?: return
        val t = st ?: return
        c.current(c.pb)
        try {
            t.updateTexImage()
        } catch (e: Exception) {
            return
        }
        t.getTransformMatrix(texM)
        val ts = t.timestamp
        val l = look
        uploadOverlay(l)
        frame = (frame + 1) % 997
        val time = (SystemClock.uptimeMillis() - t0) / 1000f
        for (o in ArrayList(outs)) {
            c.current(o.egl)
            GLES20.glViewport(0, 0, o.w, o.h)
            o.output.updateTransformMatrix(outM, texM)
            GLES20.glUseProgram(prog)
            val vb = vbuf!!
            val ap = GLES20.glGetAttribLocation(prog, "aPos")
            val au = GLES20.glGetAttribLocation(prog, "aUv")
            vb.position(0)
            GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 16, vb)
            GLES20.glEnableVertexAttribArray(ap)
            vb.position(2)
            GLES20.glVertexAttribPointer(au, 2, GLES20.GL_FLOAT, false, 16, vb)
            GLES20.glEnableVertexAttribArray(au)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES20.glUniform1i(u("sTex"), 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex)
            GLES20.glUniform1i(u("sOv"), 1)
            GLES20.glUniformMatrix4fv(u("uM"), 1, false, outM, 0)
            GLES20.glUniform2f(u("uRes"), o.w.toFloat(), o.h.toFloat())
            GLES20.glUniform1f(u("uTime"), time)
            GLES20.glUniform1f(u("uFrame"), frame.toFloat())
            GLES20.glUniform1f(u("uCam"), (l.id.hashCode() and 0xff) / 25.0f)
            GLES20.glUniform4f(u("uTone"), l.tone[0], l.tone[1], l.tone[2], l.tone[3])
            GLES20.glUniform3f(u("uShadow"), l.shadow[0], l.shadow[1], l.shadow[2])
            GLES20.glUniform3f(u("uHigh"), l.high[0], l.high[1], l.high[2])
            GLES20.glUniform4f(u("uFx1"), l.grain, l.grainSize, l.vig, l.halo)
            GLES20.glUniform4f(u("uFx2"), l.blur, l.chroma, l.scan, l.bleed)
            GLES20.glUniform4f(u("uFx3"), l.flicker, l.weave, l.dust, l.leak)
            GLES20.glUniform4f(u("uFx4"), l.pixel, l.bw, l.frame.toFloat(), l.band)
            GLES20.glUniform4f(u("uFx5"), l.edgeBlur, 0f, 0f, 0f)
            GLES20.glUniform4f(u("uWin"), l.win[0], l.win[1], l.win[2], l.win[3])
            GLES20.glUniform1f(u("uOv"), if (l.overlay != 0 && overlays) 1f else 0f)
            GLES20.glUniform1f(u("uMix"), strength)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(c.dpy, o.egl, ts)
            EGL14.eglSwapBuffers(c.dpy, o.egl)
        }
    }

    fun release() {
        handler.post {
            for (o in outs) core?.destroy(o.egl)
            outs.clear()
            st?.release()
            core?.release()
            core = null
            thread.quitSafely()
        }
    }
}
