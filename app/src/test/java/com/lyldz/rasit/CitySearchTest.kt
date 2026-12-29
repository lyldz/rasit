package com.lyldz.rasit

import com.lyldz.rasit.data.cities.CitySearch
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.cities.TurkeyCityCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CitySearchTest {

    private val allCities: List<TurkeyCity> by lazy {
        val file = listOf(File("src/main/assets/tr_cities.json"), File("app/src/main/assets/tr_cities.json"))
            .firstOrNull { it.exists() }
            ?: error("tr_cities.json bulunamadı")
        TurkeyCityCodec.parse(file.readText(Charsets.UTF_8))
    }

    @Test
    fun normalize_turkishCharactersAndCase() {
        assertEquals("istanbul", CitySearch.normalize("İstanbul"))
        assertEquals("istanbul", CitySearch.normalize("ISTANBUL"))
        assertEquals("gumushane", CitySearch.normalize("Gümüşhane"))
        assertEquals("cankiri", CitySearch.normalize("Çankırı"))
        assertEquals("sirnak", CitySearch.normalize("Şırnak"))
        assertEquals("igdir", CitySearch.normalize("Iğdır"))
        assertEquals("corum", CitySearch.normalize("Çorum"))
        assertEquals("duzce", CitySearch.normalize("Düzce"))
        assertEquals("sanliurfa", CitySearch.normalize("Şanlıurfa"))
        assertEquals("kadikoy", CitySearch.normalize("Kadıköy"))
        assertEquals("kahramanmaras", CitySearch.normalize("Kahramanmaraş"))
        assertEquals("kutahya", CitySearch.normalize("Kütahya"))
        assertEquals("afyonkarahisar", CitySearch.normalize("  Afyonkarahisar  "))
        assertEquals("ic anadolu", CitySearch.normalize("İç   Anadolu"))
    }

    @Test
    fun embeddedAsset_hasAll81ProvincesAndUniqueIds() {
        assertTrue("En az 81 il bekleniyor", allCities.count { it.isProvince } == 81)
        assertTrue("İlçelerle birlikte yeterli şehir bekleniyor", allCities.size >= 150)
        assertEquals(allCities.size, allCities.map { it.id }.distinct().size)
        assertTrue(allCities.any { it.name == "İstanbul" && it.isProvince })
        assertTrue(allCities.any { it.name == "Kadıköy" && !it.isProvince && it.province == "İstanbul" })
    }

    @Test
    fun search_isTurkishDiacriticInsensitiveAndRanksProvincesFirst() {
        val istanbul = CitySearch.search(allCities, "istanbul")
        assertEquals("İstanbul", istanbul.first().name)
        assertTrue(istanbul.first().isProvince)

        assertEquals("Gümüşhane", CitySearch.search(allCities, "gumushane").first().name)
        assertEquals("Çankırı", CitySearch.search(allCities, "cankiri").first().name)
        assertEquals("Şırnak", CitySearch.search(allCities, "sirnak").first().name)
        assertEquals("Iğdır", CitySearch.search(allCities, "igdir").first().name)
        assertEquals("Çorum", CitySearch.search(allCities, "corum").first().name)
        assertEquals("Düzce", CitySearch.search(allCities, "duzce").first().name)
        assertEquals("Şanlıurfa", CitySearch.search(allCities, "sanliurfa").first().name)
        assertEquals("Kütahya", CitySearch.search(allCities, "kutahya").first().name)
        assertEquals("Kahramanmaraş", CitySearch.search(allCities, "kahramanmaras").first().name)
    }

    @Test
    fun search_findsDistrictsAndMultiTokenQueries() {
        val kadikoy = CitySearch.search(allCities, "kadikoy")
        assertTrue(kadikoy.any { it.name == "Kadıköy" && it.province == "İstanbul" })

        val multi = CitySearch.search(allCities, "kadıköy istanbul")
        assertEquals("Kadıköy", multi.first().name)

        val besiktas = CitySearch.search(allCities, "besiktas")
        assertTrue(besiktas.any { it.name == "Beşiktaş" })

        val oludeniz = CitySearch.search(allCities, "fethiye")
        assertTrue(oludeniz.any { it.name == "Fethiye" && it.province == "Muğla" })
    }

    @Test
    fun search_handlesEmptyUnknownAndLimit() {
        assertTrue(CitySearch.search(allCities, "").isEmpty())
        assertTrue(CitySearch.search(allCities, "   ").isEmpty())
        assertTrue(CitySearch.search(allCities, "zzzzxx").isEmpty())
        val limited = CitySearch.search(allCities, "an", limit = 5)
        assertEquals(5, limited.size)
        assertTrue(CitySearch.search(allCities, "a").size <= 12)
    }

    @Test
    fun nearest_resolvesTurkishProvinceFromCoordinates() {
        val istanbul = CitySearch.search(allCities, "istanbul").first()
        val nearestToIstanbul = allCities.minByOrNull {
            val dLat = it.latitude - istanbul.latitude
            val dLon = it.longitude - istanbul.longitude
            dLat * dLat + dLon * dLon
        }
        assertNotNull(nearestToIstanbul)
        assertEquals("İstanbul", nearestToIstanbul!!.province)

        val nearestToAnkara = allCities.minByOrNull {
            val dLat = it.latitude - 39.9334
            val dLon = it.longitude - 32.8597
            dLat * dLat + dLon * dLon
        }
        assertEquals("Ankara", nearestToAnkara!!.province)
        assertFalse(nearestToAnkara.name.isBlank())
    }

    @Test
    fun savedCityMapping_provinceAndDistrictRegions() {
        val province = CitySearch.search(allCities, "ankara").first().toSavedCity()
        assertEquals("Ankara", province.name)
        assertEquals("Türkiye", province.region)
        assertEquals("tr:6", province.id)

        val district = CitySearch.search(allCities, "kadikoy").first().toSavedCity()
        assertEquals("Kadıköy", district.name)
        assertEquals("İstanbul, Türkiye", district.region)
        assertEquals("tr:34:kadikoy", district.id)
    }
}
