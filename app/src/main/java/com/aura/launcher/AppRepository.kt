package com.aura.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Reads the apps installed on the phone and turns them into one JSON document for the web UI:
 *   { "apps": [ { id, n, cat, c1, c2, icon } ], "roles": { dial, sms, browser, camera } }
 *
 * Icons are rendered full-bleed (no system mask) so the UI can apply the user's chosen icon shape.
 * The result is cached until a package is installed, updated or removed.
 */
class AppRepository(private val ctx: Context) {

    @Volatile
    private var cached: String? = null

    @Synchronized
    fun json(): String {
        val c = cached
        if (c != null) return c
        val fresh = build()
        cached = fresh
        return fresh
    }

    fun invalidate() {
        cached = null
    }

    // ───────────────────────────── building ─────────────────────────────

    private fun build(): String {
        val pm = ctx.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val sorted = query(launcherIntent, 0).sortedBy { it.loadLabel(pm).toString().lowercase(Locale.ROOT) }

        val seen = HashSet<String>()
        val apps = JSONArray()
        for (ri in sorted) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == ctx.packageName || !seen.add(pkg)) continue
            try {
                val label = ri.loadLabel(pm).toString().ifBlank { pkg }
                val icon = ri.loadIcon(pm)
                val bmp = render(icon)
                val avg = avgColor(bmp)
                val o = JSONObject()
                o.put("id", pkg)
                o.put("n", label)
                o.put("cat", category(ai.applicationInfo))
                o.put("c1", hex(shade(avg, 1.25f)))
                o.put("c2", hex(shade(avg, 0.7f)))
                o.put("icon", "data:image/webp;base64," + encode(bmp))
                apps.put(o)
                bmp.recycle()
            } catch (e: Exception) {
                // One broken icon must never hide the whole app list.
            }
        }

        val roles = JSONObject()
        putRole(roles, "dial", Intent(Intent.ACTION_DIAL), seen)
        putRole(roles, "sms", Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")), seen)
        putRole(
            roles, "browser",
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), seen
        )
        putRole(roles, "camera", Intent(MediaStore.ACTION_IMAGE_CAPTURE), seen)

        return JSONObject().put("apps", apps).put("roles", roles).toString()
    }

    private fun putRole(roles: JSONObject, key: String, intent: Intent, known: Set<String>) {
        try {
            var pkg: String? = resolve(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            if (pkg == null || pkg == "android" || !known.contains(pkg)) {
                pkg = query(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    .mapNotNull { it.activityInfo?.packageName }
                    .firstOrNull { known.contains(it) }
            }
            if (pkg != null) roles.put(key, pkg)
        } catch (e: Exception) {
            // Role stays unset; the layout simply skips it.
        }
    }

    // ───────────────────────────── icons ─────────────────────────────

    private val size = 128

    private fun render(d: Drawable): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
            // An adaptive icon is 108dp wide but only the centre 72dp is visible: crop to that window.
            val pad = (size * 18f / 72f).toInt()
            d.background?.let {
                it.setBounds(-pad, -pad, size + pad, size + pad)
                it.draw(canvas)
            }
            d.foreground?.let {
                it.setBounds(-pad, -pad, size + pad, size + pad)
                it.draw(canvas)
            }
        } else {
            // Legacy icon: draw it on a tile tinted with its own average colour.
            val inset = (size * 0.12f).toInt()
            val tmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val tc = Canvas(tmp)
            d.setBounds(inset, inset, size - inset, size - inset)
            d.draw(tc)
            canvas.drawColor(shade(avgColor(tmp), 0.55f))
            canvas.drawBitmap(tmp, 0f, 0f, null)
            tmp.recycle()
        }
        return bmp
    }

    private fun avgColor(b: Bitmap): Int {
        val n = 12
        val s = Bitmap.createScaledBitmap(b, n, n, true)
        var r = 0L
        var g = 0L
        var bl = 0L
        var count = 0
        for (y in 0 until n) {
            for (x in 0 until n) {
                val p = s.getPixel(x, y)
                if (Color.alpha(p) > 128) {
                    r += Color.red(p)
                    g += Color.green(p)
                    bl += Color.blue(p)
                    count++
                }
            }
        }
        if (s !== b) s.recycle()
        if (count == 0) return Color.rgb(59, 66, 88)
        return Color.rgb((r / count).toInt(), (g / count).toInt(), (bl / count).toInt())
    }

    private fun shade(c: Int, f: Float): Int {
        val r = (Color.red(c) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(c) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun hex(c: Int): String = String.format(Locale.ROOT, "#%02x%02x%02x", Color.red(c), Color.green(c), Color.blue(c))

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun encode(b: Bitmap): String {
        val out = ByteArrayOutputStream()
        b.compress(webp(), 92, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private fun category(ai: ApplicationInfo?): String {
        if (ai == null || Build.VERSION.SDK_INT < 26) return "Other"
        return when (ai.category) {
            ApplicationInfo.CATEGORY_GAME -> "Games"
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE -> "Media"
            ApplicationInfo.CATEGORY_SOCIAL -> "Social"
            ApplicationInfo.CATEGORY_NEWS -> "News"
            ApplicationInfo.CATEGORY_MAPS -> "Maps"
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
            else -> "Other"
        }
    }

    @Suppress("DEPRECATION")
    private fun query(i: Intent, flags: Int): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.queryIntentActivities(i, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            ctx.packageManager.queryIntentActivities(i, flags)
        }

    @Suppress("DEPRECATION")
    private fun resolve(i: Intent, flags: Int): ResolveInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.resolveActivity(i, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            ctx.packageManager.resolveActivity(i, flags)
        }
}
