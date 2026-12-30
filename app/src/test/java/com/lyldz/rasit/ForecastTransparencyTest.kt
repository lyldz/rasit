package com.lyldz.rasit

import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.local.serverPresetOrDefault
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.util.ForecastTransparency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ForecastTransparencyTest {

    @Test
    fun modelLabelIncludesReadableNameAndTechnicalValue() {
        assertEquals("Otomatik (best_match)", ForecastTransparency.modelLabel(ForecastModel.AUTO))
        assertEquals("ECMWF (ecmwf_ifs025)", ForecastTransparency.modelLabel(ForecastModel.ECMWF))
        assertEquals("ICON (icon_global)", ForecastTransparency.modelLabel(ForecastModel.ICON))
    }

    @Test
    fun sourceLabelForOpenMeteoIgnoresCustomUrl() {
        val settings = Settings(
            serverPreset = ServerPreset.OPEN_METEO,
            customServerUrl = "https://user:pass@secret.example/path?token=x#frag"
        )
        assertEquals("Open-Meteo", ForecastTransparency.sourceLabel(settings))
        assertEquals(
            "Open-Meteo",
            ForecastTransparency.sourceLabel(ServerPreset.OPEN_METEO, settings.customServerUrl)
        )
    }

    @Test
    fun sourceLabelForLegacyOwnPresetFallsBackSafelyToOpenMeteo() {
        // Eski "OWN" ön ayarı artık kalıcı ayarlardan OPEN_METEO'ya düşürülür; adres asla sızmaz.
        val migrated = Settings(
            serverPreset = serverPresetOrDefault("OWN"),
            customServerUrl = "https://user:pass@secret.example/path?token=x#frag"
        )
        assertEquals(ServerPreset.OPEN_METEO, migrated.serverPreset)
        val label = ForecastTransparency.sourceLabel(migrated)
        assertEquals("Open-Meteo", label)
        assertNoLeak(label, "user", "pass", "secret.example", "token", "frag")
    }

    @Test
    fun customServerSourceShowsOnlyHost() {
        val settings = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://api.ornek.example.com/v1/forecast"
        )
        assertEquals("api.ornek.example.com", ForecastTransparency.sourceLabel(settings))

        val uppercase = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "HTTPS://API.Ornek.Example.COM/path"
        )
        assertEquals("api.ornek.example.com", ForecastTransparency.sourceLabel(uppercase))
    }

    @Test
    fun customServerSourceHidesUserInfoPathQueryFragmentAndPort() {
        val cases = listOf(
            "https://user:pass@host.example/api/v1",
            "https://host.example/api/v1?token=secret",
            "https://host.example/api/v1#private-fragment",
            "https://host.example/api/v1",
            "https://user:pass@host.example:8445/api/v1?token=secret#private-fragment"
        )
        cases.forEach { raw ->
            val label = ForecastTransparency.sourceLabel(ServerPreset.CUSTOM, raw)
            assertEquals("host.example", label)
            assertNoLeak(
                label,
                "user",
                "pass",
                "api",
                "v1",
                "token",
                "secret",
                "private",
                "fragment",
                "8445",
                "@",
                "?",
                "#",
                "/",
                ":"
            )
        }
    }

    @Test
    fun customServerSourceWithInvalidOrBlankUrlUsesSafeFallback() {
        val invalidUrls = listOf(
            "",
            "   ",
            "bozuk adres",
            "https://",
            "https://?token=secret",
            "https://#private",
            "https://user:pass@/path?token=secret",
            "https://host.example:99999/path?token=secret",
            "https://host.example..example/path",
            "host.example/path?token=secret",
            "ftp://user:pass@host.example/path",
            "http://user:pass@host.example/path?token=secret",
            "https://user:pass@host.example@evil.example/path?token=secret"
        )
        invalidUrls.forEach { raw ->
            val label = ForecastTransparency.sourceLabel(ServerPreset.CUSTOM, raw)
            assertEquals(ForecastTransparency.CUSTOM_SERVER_FALLBACK, label)
            assertNoLeak(
                label,
                "user",
                "pass",
                "host.example",
                "evil.example",
                "token",
                "secret",
                "private",
                "path"
            )
        }
    }

    @Test
    fun updatedLabelMatchesHeroFreshAndCacheSemantics() {
        val fetchedAt = Instant.parse("2026-12-29T05:42:00Z").toEpochMilli()
        val offset = 3 * 3600

        val freshNow = fetchedAt + 30L * 60L * 1000L
        assertEquals("08:42", ForecastTransparency.updatedLabel(fetchedAt, offset, freshNow))

        // Hero ile aynı sınır: tam 60 dakika taze, 1 ms fazlası önbellek.
        val boundaryNow = fetchedAt + CacheFreshness.STALE_MS
        assertEquals("08:42", ForecastTransparency.updatedLabel(fetchedAt, offset, boundaryNow))

        val staleNow = boundaryNow + 1L
        assertEquals("Önbellek · 08:42", ForecastTransparency.updatedLabel(fetchedAt, offset, staleNow))
    }

    @Test
    fun footerLineCombinesModelSourceAndUpdatedTime() {
        val fetchedAt = Instant.parse("2026-12-29T05:42:00Z").toEpochMilli()
        val offset = 3 * 3600
        val freshNow = fetchedAt + 5L * 60L * 1000L

        val live = ForecastTransparency.footerLine(
            Settings(model = ForecastModel.ECMWF, serverPreset = ServerPreset.OPEN_METEO),
            fetchedAt,
            offset,
            freshNow
        )
        assertEquals("ECMWF (ecmwf_ifs025) · Open-Meteo · 08:42", live)

        val stale = ForecastTransparency.footerLine(
            Settings(
                model = ForecastModel.ICON,
                serverPreset = ServerPreset.CUSTOM,
                customServerUrl = "https://user:pass@host.example/api?token=secret"
            ),
            fetchedAt,
            offset,
            fetchedAt + CacheFreshness.STALE_MS + 1L
        )
        assertEquals("ICON (icon_global) · host.example · Önbellek · 08:42", stale)
        assertTrue(stale.contains("Önbellek"))
    }

    private fun assertNoLeak(label: String, vararg secrets: String) {
        secrets.forEach { secret ->
            assertFalse(
                "Etiket '$secret' içermemeli: $label",
                label.contains(secret, ignoreCase = true)
            )
        }
    }
}
