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
        val provinces = allCities.filter { it.isProvince }
        val districts = allCities.filter { !it.isProvince }
        assertEquals("81 il bekleniyor", 81, provinces.size)
        assertEquals("973 ilçe bekleniyor", 973, districts.size)
        assertEquals("Toplam 1054 kayıt bekleniyor", 1054, allCities.size)
        assertEquals(allCities.size, allCities.map { it.id }.distinct().size)
        val provinceNames = provinces.map { it.name }.toSet()
        assertEquals("İl adları benzersiz olmalı", 81, provinceNames.size)
        for (city in allCities) {
            assertTrue("Boş id: $city", city.id.isNotBlank())
            assertTrue("Boş ad veya il: $city", city.name.isNotBlank() && city.province.isNotBlank())
            assertTrue("Enlem Türkiye sınırları dışında: $city", city.latitude in 35.8..42.2)
            assertTrue("Boylam Türkiye sınırları dışında: $city", city.longitude in 25.6..44.9)
            if (!city.isProvince) {
                assertTrue("İlçe ili geçerli bir il değil: $city", city.province in provinceNames)
            }
        }
        assertTrue(allCities.any { it.name == "İstanbul" && it.isProvince })
        assertTrue(allCities.any { it.name == "Kadıköy" && !it.isProvince && it.province == "İstanbul" })
        // Mevcut kurulumlardaki kayıtlı şehirlerle uyumluluk için eski id'ler korunmalı.
        assertTrue(allCities.any { it.id == "tr:1:ceyhan" && it.name == "Ceyhan" && it.province == "Adana" })
        assertTrue(allCities.any { it.id == "tr:34:kadikoy" && it.name == "Kadıköy" && it.province == "İstanbul" })
        assertTrue(allCities.any { it.id == "tr:19:corum-merkez" && it.name == "Çorum Merkez" && it.province == "Çorum" })
        assertTrue(allCities.any { it.id == "tr:58:merkez" && it.name == "Merkez" && it.province == "Sivas" })
    }

    @Test
    fun search_findsNewlyAddedDistrictsInTurkishAndAscii() {
        val samples = listOf(
            Triple("Ilgın", "Konya", "ilgin"),
            Triple("Sarayönü", "Konya", "sarayonu"),
            Triple("Şuhut", "Afyonkarahisar", "suhut"),
            Triple("Feke", "Adana", "feke"),
            Triple("Şereflikoçhisar", "Ankara", "sereflikochisar"),
            Triple("Arsuz", "Hatay", "arsuz"),
            Triple("Bayraklı", "İzmir", "bayrakli"),
            Triple("Derince", "Kocaeli", "derince"),
            Triple("Akçakoca", "Düzce", "akcakoca"),
            Triple("Halfeti", "Şanlıurfa", "halfeti"),
            Triple("Tillo", "Siirt", "tillo"),
            Triple("Köse", "Gümüşhane", "kose")
        )
        for ((name, province, ascii) in samples) {
            val turkish = CitySearch.search(allCities, name)
            assertTrue(
                "Türkçe arama bulamadı: $name ($province)",
                turkish.any { it.name == name && it.province == province && !it.isProvince }
            )
            val asciiResult = CitySearch.search(allCities, ascii)
            assertTrue(
                "ASCII arama bulamadı: $ascii ($province)",
                asciiResult.any { it.name == name && it.province == province && !it.isProvince }
            )
        }
    }

    @Test
    fun duplicateDistrictNames_haveUniqueIdsDistinctProvincesAndRegions() {
        val expected = mapOf(
            "Gölbaşı" to ("golbasi" to setOf("Adıyaman", "Ankara")),
            "Yenişehir" to ("yenisehir" to setOf("Bursa", "Diyarbakır", "Mersin")),
            "Edremit" to ("edremit" to setOf("Balıkesir", "Van")),
            "Ereğli" to ("eregli" to setOf("Konya", "Zonguldak")),
            "Yeşilyurt" to ("yesilyurt" to setOf("Malatya", "Tokat")),
            "Kale" to ("kale" to setOf("Denizli", "Malatya")),
            "Kemalpaşa" to ("kemalpasa" to setOf("Artvin", "İzmir")),
            "Pazar" to ("pazar" to setOf("Rize", "Tokat")),
            "Pınarbaşı" to ("pinarbasi" to setOf("Kastamonu", "Kayseri")),
            "Ortaköy" to ("ortakoy" to setOf("Aksaray", "Çorum"))
        )
        for ((name, asciiAndProvinces) in expected) {
            val (ascii, provinces) = asciiAndProvinces
            val matches = allCities.filter { it.name == name && !it.isProvince }
            assertEquals("$name ilçeleri: $matches", provinces, matches.map { it.province }.toSet())
            assertEquals("$name id'leri benzersiz olmalı", matches.size, matches.map { it.id }.distinct().size)
            for (district in matches) {
                val saved = district.toSavedCity()
                assertEquals("${district.province}, Türkiye", saved.region)
                assertTrue(saved.region.contains(district.province))
            }

            for (query in listOf(name, ascii)) {
                val results = CitySearch.search(allCities, query)
                val exactMatches = results.take(provinces.size)
                assertEquals("$query üst sonuç sayısı: $results", provinces.size, exactMatches.size)
                assertTrue("$query üst sonuçları ilçe olmalı: $exactMatches", exactMatches.all { !it.isProvince })
                assertTrue("$query üst sonuçları tam ad eşleşmeli: $exactMatches", exactMatches.all { it.name == name })
                assertEquals(
                    "$query üst sonuçları tüm illeri kapsamalı: $exactMatches",
                    provinces,
                    exactMatches.map { it.province }.toSet()
                )
                assertEquals(
                    "$query üst sonuç id'leri benzersiz olmalı",
                    exactMatches.size,
                    exactMatches.map { it.id }.distinct().size
                )
                for (district in exactMatches) {
                    assertEquals("${district.province}, Türkiye", district.toSavedCity().region)
                }
            }

            for (province in provinces) {
                val queries = listOf(
                    "$name $province",
                    "$ascii ${CitySearch.normalize(province)}"
                )
                for (query in queries) {
                    val results = CitySearch.search(allCities, query)
                    assertTrue("il adı eklenmiş arama boş döndü: $query", results.isNotEmpty())
                    val first = results.first()
                    assertEquals("İlçe ilk sırada olmalı: $query -> $first", name, first.name)
                    assertEquals("İl eşleşmeli: $query -> $first", province, first.province)
                    assertFalse("İlçe sonucu il olmamalı: $query -> $first", first.isProvince)
                }
            }
        }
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
