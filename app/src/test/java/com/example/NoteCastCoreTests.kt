package com.example

import com.example.model.AppLanguage
import com.example.model.BroadcastMode
import com.example.model.ThemeMode
import com.example.model.VercelSettings
import com.example.ui.AppStrings
import com.example.vercel.VercelApiClient
import com.example.vercel.VercelTemplateGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class NoteCastCoreTests {

    @Test
    fun `vercel template zip contains slideshow and fast-photo files without webrtc signal`() {
        val bos = ByteArrayOutputStream()
        VercelTemplateGenerator.writeZipArchive(bos)

        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries.add(entry.name)
                entry = zis.nextEntry
            }
        }

        assertTrue(entries.contains("public/index.html"))
        assertTrue(entries.contains("api/frame.js"))
        assertTrue(entries.contains("vercel.json"))
        assertTrue(entries.contains("README.md"))
        assertFalse(entries.contains("api/signal.js"))
    }

    @Test
    fun `vercel template contains frame endpoint and english default slideshow viewer`() {
        val files = VercelTemplateGenerator.getAllFiles().associateBy { it.path }
        val frameJs = files["api/frame.js"]?.content.orEmpty()
        val indexHtml = files["public/index.html"]?.content.orEmpty()

        assertTrue(frameJs.contains("vercel-memory:"))
        assertTrue(frameJs.contains("vercel-redis"))
        assertTrue(frameJs.contains("imageBase64"))
        assertTrue(frameJs.contains("CAM01"))
        assertTrue(indexHtml.contains("<html lang=\"en\">"))
        assertTrue(indexHtml.contains("/api/frame"))
        assertTrue(indexHtml.contains("prefers-color-scheme: light"))
        assertFalse(indexHtml.contains("RTCPeerConnection"))
        assertFalse(indexHtml.contains("/api/signal"))
        assertTrue(indexHtml.contains("startWatching();"))
        assertTrue(indexHtml.contains("langBtn"))
    }

    @Test
    fun `default settings include english, system theme, two broadcast modes and vercel-cam project`() {
        val defaults = VercelSettings()
        assertEquals(AppLanguage.EN, defaults.language)
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertEquals(BroadcastMode.SLIDESHOW, defaults.broadcastMode)
        assertEquals("vercel-cam", defaults.projectName)
        assertEquals("CAM01", defaults.roomId)
        assertEquals(5, defaults.intervalSeconds)
        assertEquals(5, defaults.fastPhotoFps)
        assertEquals(3, ThemeMode.entries.size)
        assertEquals(2, BroadcastMode.entries.size)
    }

    @Test
    fun `interval formatting handles 1s to 1h in EN and RU`() {
        assertEquals("1s", AppStrings.formatInterval(1, AppLanguage.EN))
        assertEquals("5s", AppStrings.formatInterval(5, AppLanguage.EN))
        assertEquals("1m", AppStrings.formatInterval(60, AppLanguage.EN))
        assertEquals("1h", AppStrings.formatInterval(3600, AppLanguage.EN))

        assertEquals("1с", AppStrings.formatInterval(1, AppLanguage.RU))
        assertEquals("1м", AppStrings.formatInterval(60, AppLanguage.RU))
        assertEquals("1ч", AppStrings.formatInterval(3600, AppLanguage.RU))
        assertEquals("1m 30s", AppStrings.formatInterval(90, AppLanguage.EN))
    }

    @Test
    fun `vercel url normalizer formats domains and rejects invalid values`() {
        val client = VercelApiClient()
        assertEquals("https://vercel-cam.vercel.app", client.normalizeUrl("vercel-cam.vercel.app/"))
        assertEquals("https://vercel-cam.vercel.app", client.normalizeUrl("https://vercel-cam.vercel.app"))
        assertNull(client.normalizeUrl("not_a_domain"))
        assertNotNull(client.normalizeUrl("http://localhost.localdomain:3000"))
    }
}
