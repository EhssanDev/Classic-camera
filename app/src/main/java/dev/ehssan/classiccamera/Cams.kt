package dev.ehssan.classiccamera

private fun f(vararg v: Float) = v

/** One vintage camera: how it crops, colours, softens, grains and decorates the picture. */
class Look(
    val id: String,
    val name: String,
    val tag: String,
    val icon: String,
    val aspect: Float,                       // width / height in portrait
    val tone: FloatArray,                    // contrast, exposure, saturation, black lift
    val shadow: FloatArray,                  // tint added to shadows
    val high: FloatArray,                    // tint multiplied into highlights
    val grain: Float = 0f,
    val grainSize: Float = 1.5f,
    val vig: Float = 0f,
    val halo: Float = 0f,
    val blur: Float = 0f,
    val chroma: Float = 0f,
    val scan: Float = 0f,
    val bleed: Float = 0f,
    val flicker: Float = 0f,
    val weave: Float = 0f,
    val dust: Float = 0f,
    val leak: Float = 0f,
    val pixel: Float = 0f,
    val bw: Float = 0f,
    val frame: Int = 0,                      // 1 = instant-film border
    val band: Float = 0f,                    // tape tracking noise
    val edgeBlur: Float = 0f,
    val win: FloatArray = f(0f, 0f, 1f, 1f), // picture window inside a frame (x, y, w, h)
    val overlay: Int = 0                     // 0 none, 1 date stamp, 2 camcorder display
)

object Cams {
    val all = listOf(
        Look(
            "instant", "Instant 600", "فيلم فوري بإطار أبيض وألوان باهتة", "🖼️",
            aspect = 0.82f,
            tone = f(0.93f, 1.06f, 0.82f, 0.07f), shadow = f(0.0f, 0.025f, 0.045f), high = f(1.05f, 1.0f, 0.90f),
            grain = 0.05f, grainSize = 1.6f, vig = 0.35f, halo = 0.25f, blur = 0.9f, chroma = 0.6f, leak = 0.14f,
            frame = 1, win = f(0.07f, 0.20f, 0.86f, 0.705f)
        ),
        Look(
            "disposable", "Disposable 27", "كاميرا الفلاش الرخيصة بتاريخها البرتقالي", "💥",
            aspect = 0.667f,
            tone = f(1.14f, 1.08f, 1.22f, 0.02f), shadow = f(0.0f, 0.015f, 0.03f), high = f(1.05f, 1.0f, 0.93f),
            grain = 0.10f, grainSize = 1.4f, vig = 0.32f, halo = 0.18f, blur = 0.6f, chroma = 0.7f, overlay = 1
        ),
        Look(
            "film35", "Film 35", "فيلم 35 ملم بحبيبات ناعمة وجلد دافئ", "🎞️",
            aspect = 0.667f,
            tone = f(1.02f, 1.0f, 0.92f, 0.045f), shadow = f(0.0f, 0.012f, 0.022f), high = f(1.03f, 1.0f, 0.95f),
            grain = 0.075f, grainSize = 1.4f, vig = 0.2f, halo = 0.22f, blur = 0.4f, chroma = 0.3f, leak = 0.04f
        ),
        Look(
            "camcorder", "Camcorder 94", "كاميرا فيديو شريط بخطوط وتشويش", "📼",
            aspect = 0.75f,
            tone = f(0.96f, 1.05f, 0.80f, 0.08f), shadow = f(0.0f, 0.0f, 0.045f), high = f(1.0f, 0.98f, 1.0f),
            grain = 0.07f, grainSize = 2.2f, vig = 0.25f, halo = 0.3f, blur = 1.6f, chroma = 1.6f, scan = 0.6f,
            bleed = 1.0f, flicker = 0.02f, pixel = 2.0f, band = 1.0f, overlay = 2
        ),
        Look(
            "super8", "Super 8", "فيلم سينمائي منزلي بغبار وارتعاش", "🎬",
            aspect = 0.75f,
            tone = f(1.1f, 1.0f, 1.05f, 0.05f), shadow = f(0.035f, 0.012f, 0.0f), high = f(1.08f, 1.0f, 0.86f),
            grain = 0.15f, grainSize = 2.0f, vig = 0.45f, halo = 0.35f, blur = 1.0f, chroma = 0.7f,
            flicker = 0.07f, weave = 0.004f, dust = 0.8f, leak = 0.25f
        ),
        Look(
            "digicam", "Digicam 02", "كاميرا رقمية 2 ميغابكسل بألوان حادة", "💾",
            aspect = 0.75f,
            tone = f(1.2f, 1.16f, 1.3f, 0.0f), shadow = f(0.0f, 0.0f, 0.02f), high = f(1.0f, 1.0f, 1.03f),
            grain = 0.08f, grainSize = 2.6f, vig = 0.05f, halo = 0.1f, blur = 0.9f, chroma = 0.9f, pixel = 3.0f, overlay = 1
        ),
        Look(
            "rangefinder", "Rangefinder BW", "أبيض وأسود بتباين عالٍ وحبيبات", "⚫",
            aspect = 0.667f,
            tone = f(1.28f, 1.0f, 0.0f, 0.03f), shadow = f(0.0f, 0.0f, 0.0f), high = f(1.0f, 0.99f, 0.96f),
            grain = 0.13f, grainSize = 1.3f, vig = 0.3f, halo = 0.2f, blur = 0.25f, bw = 1.0f
        ),
        Look(
            "toy", "Toy Lens", "عدسة لعبة: تظليل قوي وألوان متداخلة", "🌀",
            aspect = 1.0f,
            tone = f(1.2f, 1.0f, 1.25f, 0.03f), shadow = f(0.02f, 0.0f, 0.045f), high = f(1.0f, 1.05f, 0.9f),
            grain = 0.08f, grainSize = 1.6f, vig = 0.8f, halo = 0.3f, blur = 1.2f, chroma = 2.0f, leak = 0.5f, edgeBlur = 1.8f
        )
    )

    /** Roll length of the real camera; 0 means unlimited. */
    fun exposures(id: String): Int = when (id) {
        "instant" -> 10
        "disposable" -> 27
        "film35" -> 36
        "rangefinder" -> 36
        "toy" -> 12
        else -> 0
    }

    fun byId(id: String?): Look = all.firstOrNull { it.id == id } ?: all[0]
}
