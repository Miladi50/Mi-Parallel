package com.milad.micloner.space

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest

/**
 * The catalogue of real devices a guest app can be told it is running on.
 *
 * The data file (assets/devices.json) is Milad's own curated catalogue, carried over from Mi Cloner: 939 models
 * across 23 brands, built from Google Play's supported-devices list, with each brand's Build-field templates
 * (product, incremental, board, hardware) and the evidence behind them. Mi Parallel uses it for one thing only —
 * the per-app device profile — and applies it at runtime through the engine (Build.* fields + ro.product.*
 * properties for that guest process). Nothing is repackaged and no APK is touched.
 *
 * Build.VERSION.RELEASE and Build.ID stay those of the real phone, so the spoofed fingerprint still matches the
 * platform the app is actually talking to; only the hardware identity changes.
 */
object DeviceCatalog {

    data class Model(
        val brand: String,
        val name: String,
        val model: String,
        val device: String,
        val year: Int?,
        val android: Int?,
    ) {
        /** "Galaxy S26 · SM-S942B · 2026" */
        val subtitle: String get() = listOfNotNull(model, year?.toString()).joinToString(" · ")
    }

    private data class Brand(
        val key: String,
        val manufacturer: String,
        val buildBrand: String,
        val product: String,
        val incremental: String,
        val board: String?,
        val hardware: String?,
    )

    @Volatile private var brandMeta: Map<String, Brand> = emptyMap()
    @Volatile private var byBrand: LinkedHashMap<String, List<Model>> = LinkedHashMap()

    @Volatile var loadFailed: Boolean = false
        private set

    val loaded: Boolean get() = byBrand.isNotEmpty()
    val brands: List<String> get() = byBrand.keys.toList()
    val total: Int get() = byBrand.values.sumOf { it.size }

    fun models(brand: String): List<Model> = byBrand[brand].orEmpty()

    /** Loads the catalogue once. Call from a background thread; cheap and idempotent afterwards. */
    @Synchronized
    fun load(context: Context): Boolean {
        if (loaded) {
            loadFailed = false
            return true
        }
        val json = runCatching {
            context.assets.open("devices.json").use { String(it.readBytes(), Charsets.UTF_8) }
        }.getOrNull() ?: run { loadFailed = true; return false }
        val root = runCatching { JSONObject(json) }.getOrNull() ?: run { loadFailed = true; return false }

        val meta = LinkedHashMap<String, Brand>()
        root.optJSONObject("brandMeta")?.let { m ->
            for (key in m.keys()) {
                val b = m.optJSONObject(key) ?: continue
                meta[key] = Brand(
                    key = key,
                    manufacturer = b.optString("manufacturer", key),
                    buildBrand = b.optString("brand", key.lowercase()),
                    product = b.optString("product", "{device}"),
                    incremental = b.optString("incremental", "{d8}"),
                    board = b.optString("board").takeIf { it.isNotBlank() },
                    hardware = b.optString("hardware").takeIf { it.isNotBlank() },
                )
            }
        }
        val out = LinkedHashMap<String, List<Model>>()
        root.optJSONObject("brands")?.let { bs ->
            for (key in bs.keys()) {
                val arr = bs.optJSONArray(key) ?: continue
                val list = ArrayList<Model>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val model = o.optString("model").takeIf { it.isNotBlank() } ?: continue
                    list.add(
                        Model(
                            brand = key,
                            name = o.optString("marketingName").takeIf { it.isNotBlank() } ?: model,
                            model = model,
                            device = o.optString("device").takeIf { it.isNotBlank() } ?: model,
                            year = o.optInt("year", 0).takeIf { it > 0 },
                            android = o.optInt("android", 0).takeIf { it > 0 },
                        )
                    )
                }
                if (list.isNotEmpty()) out[key] = list
            }
        }
        brandMeta = meta
        byBrand = out
        loadFailed = out.isEmpty()
        return out.isNotEmpty()
    }

    /** Models whose name, model code or brand matches the query, best (prefix) matches first. */
    fun search(query: String, limit: Int = 60): List<Model> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val starts = ArrayList<Model>()
        val contains = ArrayList<Model>()
        for ((_, list) in byBrand) for (m in list) {
            val name = m.name.lowercase()
            val code = m.model.lowercase()
            val brand = m.brand.lowercase()
            when {
                name.startsWith(q) || code.startsWith(q) || "$brand $name".startsWith(q) -> starts.add(m)
                q in name || q in code || q in brand -> contains.add(m)
            }
            if (starts.size >= limit) return starts.take(limit)
        }
        return (starts + contains).take(limit)
    }

    /**
     * The engine spec for one model, as DeviceProfile reads it:
     * v2|display|manufacturer|brand|model|device|product|incremental|board|hardware
     *
     * The incremental build number is filled from the brand's own template, seeded by the package name and the
     * model, so one clone keeps the same build number every launch while two clones of the same app differ.
     */
    fun spec(packageName: String, m: Model): String {
        val b = brandMeta[m.brand] ?: Brand(m.brand, m.brand, m.brand.lowercase(), "{device}", "{d8}", null, null)
        val seed = seed(packageName + "/" + m.brand + "/" + m.model)
        val product = fill(b.product, m, seed)
        val incremental = fill(b.incremental, m, seed)
        val board = fill(b.board ?: m.device, m, seed)
        val hardware = fill(b.hardware ?: m.device, m, seed)
        val display = "${m.brand} ${m.name}"
        return listOf("v2", display, b.manufacturer, b.buildBrand, m.model, m.device, product, incremental, board, hardware)
            .joinToString("|") { it.replace('|', '/') }
    }

    /** The display name stored inside a spec, for the UI. */
    fun displayOf(spec: String?): String? =
        spec?.takeIf { it.startsWith("v2|") }?.split('|')?.getOrNull(1)

    // ---- template filling (same placeholders as the catalogue's own templates) ----

    private const val HEX = "0123456789abcdef"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    private fun seed(key: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray())

    private fun pick(seed: ByteArray, field: String, n: Int, alphabet: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply { update(seed); update(field.toByteArray()) }.digest()
        val sb = StringBuilder(n)
        for (i in 0 until n) sb.append(alphabet[(digest[i % digest.size].toInt() and 0xff) % alphabet.length])
        return sb.toString()
    }

    /**
     * Replaces each {placeholder} in a brand template. Parsed by hand rather than with a Regex: Android's ICU
     * regex engine rejects an unescaped '}' that desktop Java accepts, which made the catalogue's initializer
     * throw on the phone (ExceptionInInitializerError in the 1.5 CI run).
     */
    private fun fill(template: String, m: Model, seed: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i < template.length) {
            val open = template.indexOf('{', i)
            if (open < 0) { sb.append(template, i, template.length); break }
            val close = template.indexOf('}', open + 1)
            if (close < 0) { sb.append(template, i, template.length); break }
            sb.append(template, i, open)
            val key = template.substring(open + 1, close)
            sb.append(if (key.isNotEmpty() && key.all { it.isLetterOrDigit() || it == '_' }) placeholder(key, "{$key}", m, seed) else "{$key}")
            i = close + 1
        }
        return sb.toString()
    }

    private fun placeholder(k: String, raw: String, m: Model, seed: ByteArray): String =
        when (k) {
            "device" -> m.device
            "model" -> m.model
            "modelCode" -> m.model.replace("SM-", "")
            "yl", "ml" -> pick(seed, k, 1, "ABCDEFGHIJKL")
            "c" -> pick(seed, k, 1, "123456789")
            else -> {
                val n = k.drop(1).toIntOrNull() ?: 1
                when (k.first()) {
                    'd', 'n' -> pick(seed, k, n, "0123456789")
                    'h' -> pick(seed, k, n, HEX)
                    'L' -> pick(seed, k, n, UPPER)
                    else -> raw
                }
            }
        }
}
