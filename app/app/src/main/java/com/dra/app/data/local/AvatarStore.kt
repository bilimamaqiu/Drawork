package com.dra.app.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import com.dra.app.R
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Stores the user's uploaded profile avatar (`filesDir/avatar/user_avatar.jpg`),
 * preferred DraAgent avatar style (`auto`, `kawaii`, `custom`, `orb`),
 * and notification/island toggles.
 */
class AvatarProfileStore(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("dra_profile_prefs", Context.MODE_PRIVATE)
    private val avatarFile = File(ctx.filesDir, "avatar/user_avatar.jpg").apply { parentFile?.mkdirs() }

    fun hasCustomAvatar(): Boolean = avatarFile.isFile && avatarFile.length() > 128L

    /** `"auto"` (custom photo if set else logo), `"logo"`, `"muse_cream"`, `"orb_obsidian"`, `"orb_aurora"`, `"custom"`. */
    fun avatarMode(): String = when (prefs.getString("avatar_mode", "auto")?.lowercase()) {
        "kawaii", "logo" -> "logo"
        "muse_cream" -> "muse_cream"
        "orb", "orb_obsidian" -> "orb_obsidian"
        "orb_aurora" -> "orb_aurora"
        "custom" -> "custom"
        else -> "auto"
    }

    fun setAvatarMode(mode: String) {
        val norm = when (mode.lowercase()) {
            "kawaii", "logo" -> "logo"
            "muse_cream" -> "muse_cream"
            "orb", "orb_obsidian" -> "orb_obsidian"
            "orb_aurora" -> "orb_aurora"
            "custom" -> "custom"
            else -> "auto"
        }
        prefs.edit().putString("avatar_mode", norm).apply()
    }

    /** Effective visual mode: `auto` uses uploaded photo if present, otherwise Drawork Official Logo. */
    fun effectiveMode(): String {
        val m = avatarMode()
        return when {
            m == "custom" && hasCustomAvatar() -> "custom"
            m == "auto" && hasCustomAvatar() -> "custom"
            m == "muse_cream" -> "muse_cream"
            m == "orb_obsidian" -> "orb_obsidian"
            m == "orb_aurora" -> "orb_aurora"
            else -> "logo"
        }
    }

    fun loadCustomBitmap(): Bitmap? {
        if (!hasCustomAvatar()) return null
        return runCatching { BitmapFactory.decodeFile(avatarFile.absolutePath) }.getOrNull()
    }

    fun saveCustomAvatarFromUri(uri: Uri): Boolean {
        val bytes = encodeAvatarBytesFromUri(uri) ?: return false
        return saveCustomAvatarBytes(bytes)
    }

    fun encodeAvatarBytesFromUri(uri: Uri, maxBytes: Int = 240_000): ByteArray? {
        return runCatching {
            val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while ((w / sample) > 768 || (h / sample) > 768) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val side = minOf(bmp.width, bmp.height)
            val xOff = (bmp.width - side) / 2
            val yOff = (bmp.height - side) / 2
            val square = Bitmap.createBitmap(bmp, xOff, yOff, side, side)
            if (square !== bmp) bmp.recycle()
            val out = Bitmap.createScaledBitmap(square, 320, 320, true)
            if (out !== square) square.recycle()
            var q = 90
            var bytesOut: ByteArray
            do {
                val bos = ByteArrayOutputStream()
                out.compress(Bitmap.CompressFormat.JPEG, q, bos)
                bytesOut = bos.toByteArray()
                q -= 10
            } while (bytesOut.size > maxBytes && q >= 40)
            out.recycle()
            bytesOut
        }.getOrNull()
    }

    fun saveCustomAvatarBytes(bytes: ByteArray, syncedRemotePath: String = ""): Boolean {
        return runCatching {
            val check = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            check.recycle()
            avatarFile.parentFile?.mkdirs()
            avatarFile.writeBytes(bytes)
            setAvatarMode("custom")
            if (syncedRemotePath.isNotBlank()) {
                prefs.edit().putString("synced_avatar_url", syncedRemotePath).apply()
            }
            true
        }.getOrDefault(false)
    }

    fun syncedRemoteAvatarPath(): String = prefs.getString("synced_avatar_url", "").orEmpty()

    fun setSyncedRemoteAvatarPath(path: String) {
        prefs.edit().putString("synced_avatar_url", path).apply()
    }

    fun clearCustomAvatar() {
        runCatching { if (avatarFile.exists()) avatarFile.delete() }
        prefs.edit().remove("synced_avatar_url").apply()
        if (avatarMode() == "custom") setAvatarMode("auto")
    }

    fun soundEnabled(): Boolean = prefs.getBoolean("notif_sound_enabled", true)
    fun setSoundEnabled(enabled: Boolean) = prefs.edit().putBoolean("notif_sound_enabled", enabled).apply()

    /** Message alert sound style: `"chime"` (crisp two-tone), `"soft"` (warm marimba), `"system"` (OS default). */
    fun soundStyle(): String = when (prefs.getString("notif_sound_style", "chime")?.trim()?.lowercase()) {
        "soft" -> "soft"
        "system" -> "system"
        else -> "chime"
    }

    fun setSoundStyle(style: String) {
        val norm = when (style.trim().lowercase()) {
            "soft" -> "soft"
            "system" -> "system"
            else -> "chime"
        }
        prefs.edit().putString("notif_sound_style", norm).apply()
    }

    fun badgeEnabled(): Boolean = prefs.getBoolean("launcher_badge_enabled", true)
    fun setBadgeEnabled(enabled: Boolean) = prefs.edit().putBoolean("launcher_badge_enabled", enabled).apply()

    fun floatingIslandEnabled(): Boolean = prefs.getBoolean("floating_island_enabled", true)
    fun setFloatingIslandEnabled(enabled: Boolean) = prefs.edit().putBoolean("floating_island_enabled", enabled).apply()

    // ── DraAgent Persona (Companion Role, Name, Tone, Custom Setting) ─────────
    fun agentName(): String = prefs.getString("agent_name", "DD")?.trim()?.take(18)?.ifBlank { "DD" } ?: "DD"
    fun setAgentName(name: String) {
        val clean = name.trim().take(18).ifBlank { "DD" }
        prefs.edit().putString("agent_name", clean).apply()
    }

    /** `"life_assistant"`, `"executor"`, `"creative"`, `"custom"` */
    fun agentRole(): String = prefs.getString("agent_role", "life_assistant").orEmpty().ifBlank { "life_assistant" }
    fun setAgentRole(role: String) {
        val norm = when (role.lowercase()) {
            "executor", "creative", "custom" -> role.lowercase()
            else -> "life_assistant"
        }
        prefs.edit().putString("agent_role", norm).apply()
    }

    /** `"warm"`, `"concise"`, `"playful"`, `"pro"` */
    fun agentTone(): String = prefs.getString("agent_tone", "warm").orEmpty().ifBlank { "warm" }
    fun setAgentTone(tone: String) {
        val norm = when (tone.lowercase()) {
            "concise", "playful", "pro" -> tone.lowercase()
            else -> "warm"
        }
        prefs.edit().putString("agent_tone", norm).apply()
    }

    fun agentCustomPersona(): String = prefs.getString("agent_custom_persona", "").orEmpty()
    fun setAgentCustomPersona(text: String) {
        prefs.edit().putString("agent_custom_persona", text.trim().take(480)).apply()
    }

    companion object {
        /** Renders a crisp circular Drawork Kawaii Mascot bitmap for notification / overlay island slots. */
        fun renderKawaiiBitmap(sizePx: Int = 128, ctx: Context? = null): Bitmap {
            if (ctx != null) {
                val decoded = runCatching { BitmapFactory.decodeResource(ctx.resources, R.drawable.brand) }.getOrNull()
                if (decoded != null) {
                    var scaled: Bitmap? = null
                    try {
                        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                        val c = Canvas(out)
                        val p = Paint(Paint.ANTI_ALIAS_FLAG)
                        p.color = 0xFFFFFFFF.toInt()
                        c.drawCircle(sizePx * 0.5f, sizePx * 0.5f, sizePx * 0.49f, p)
                        scaled = Bitmap.createScaledBitmap(decoded, sizePx, sizePx, true)
                        p.shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                        c.drawCircle(sizePx * 0.5f, sizePx * 0.5f, sizePx * 0.47f, p)
                        return out
                    } finally {
                        if (scaled != null && scaled !== decoded && !scaled.isRecycled) runCatching { scaled.recycle() }
                        if (!decoded.isRecycled) runCatching { decoded.recycle() }
                    }
                }
            }
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val s = sizePx.toFloat()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)

            // Warm cream circular halo backdrop
            p.color = 0xFFF5EFE6.toInt()
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.49f, p)

            // Cozy rounded hood (Muse-inspired warm taupe-cream dome)
            p.color = 0xFFD9C7AE.toInt()
            c.drawOval(RectF(s * 0.16f, s * 0.14f, s * 0.84f, s * 0.88f), p)

            // Little cozy ear nubs
            c.drawCircle(s * 0.25f, s * 0.27f, s * 0.11f, p)
            c.drawCircle(s * 0.75f, s * 0.27f, s * 0.11f, p)

            // Inner soft face
            p.color = 0xFFFFFBF4.toInt()
            c.drawOval(RectF(s * 0.26f, s * 0.28f, s * 0.74f, s * 0.72f), p)

            // Warm copper blush cheeks
            p.color = 0x4DE28E68
            c.drawCircle(s * 0.34f, s * 0.53f, s * 0.06f, p)
            c.drawCircle(s * 0.66f, s * 0.53f, s * 0.06f, p)

            // Twinkling ink eyes
            p.color = 0xFF1D1B18.toInt()
            c.drawCircle(s * 0.41f, s * 0.47f, s * 0.042f, p)
            c.drawCircle(s * 0.59f, s * 0.47f, s * 0.042f, p)

            // Tiny eye sparkles
            p.color = 0xFFFFFFFF.toInt()
            c.drawCircle(s * 0.398f, s * 0.455f, s * 0.015f, p)
            c.drawCircle(s * 0.578f, s * 0.455f, s * 0.015f, p)

            // Gentle smile
            p.color = 0xFF1D1B18.toInt()
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = s * 0.032f
            c.drawArc(RectF(s * 0.43f, s * 0.50f, s * 0.57f, s * 0.60f), 15f, 150f, false, p)

            // Subtle burnt-copper crest dot on hood
            p.style = Paint.Style.FILL
            p.color = 0xFFC57B42.toInt()
            c.drawCircle(s * 0.5f, s * 0.21f, s * 0.035f, p)
            return bmp
        }
    }
}
