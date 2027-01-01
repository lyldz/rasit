package com.lyldz.rasit

import com.lyldz.rasit.alerts.AlertKind
import com.lyldz.rasit.alerts.NotificationDeepLink
import com.lyldz.rasit.alerts.NotificationDestination
import com.lyldz.rasit.ui.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeepLinkTest {

    @Test
    fun alertKinds_mapToExpectedTargetTabsAndCityKey() {
        val rain = NotificationDeepLink.forAlert(AlertKind.RAIN, " tr:34 ")
        assertEquals(Tab.RADAR, rain.tab)
        assertEquals("tr:34", rain.cityKey)

        val severe = NotificationDeepLink.forAlert(AlertKind.SEVERE, "tr:06")
        assertEquals(Tab.HOME, severe.tab)
        assertEquals("tr:06", severe.cityKey)

        assertEquals(Tab.HOME, NotificationDeepLink.forAlert(AlertKind.SEVERE, null).tab)
        assertNull(NotificationDeepLink.forAlert(AlertKind.RAIN, "   ").cityKey)
        assertNull(NotificationDeepLink.forAlert(AlertKind.RAIN, null).cityKey)
    }

    @Test
    fun liveNotification_targetsHomeAndCarriesCityIdWhenPresent() {
        val withCity = NotificationDeepLink.forLiveWeather("gps")
        assertEquals(Tab.HOME, withCity.tab)
        assertEquals("gps", withCity.cityKey)

        val withoutCity = NotificationDeepLink.forLiveWeather("  ")
        assertEquals(Tab.HOME, withoutCity.tab)
        assertNull(withoutCity.cityKey)
        assertNull(NotificationDeepLink.forLiveWeather(null).cityKey)
    }

    @Test
    fun extras_roundTripThroughParseAndOmitBlankCity() {
        val destination = NotificationDestination(Tab.RADAR, "tr:34")
        val extras = NotificationDeepLink.extrasFor(destination)
        assertEquals("RADAR", extras[NotificationDeepLink.EXTRA_TARGET_TAB])
        assertEquals("tr:34", extras[NotificationDeepLink.EXTRA_CITY_ID])
        assertEquals(destination, NotificationDeepLink.parse(extras))
        assertEquals(
            destination,
            NotificationDeepLink.parse(
                extras[NotificationDeepLink.EXTRA_TARGET_TAB],
                extras[NotificationDeepLink.EXTRA_CITY_ID]
            )
        )

        val homeOnly = NotificationDeepLink.extrasFor(NotificationDestination(Tab.HOME, null))
        assertFalse(homeOnly.containsKey(NotificationDeepLink.EXTRA_CITY_ID))
        assertEquals(NotificationDestination(Tab.HOME, null), NotificationDeepLink.parse(homeOnly))
    }

    @Test
    fun invalidOrUnknownExtras_areIgnoredGracefully() {
        assertNull(NotificationDeepLink.parse(null, "tr:34"))
        assertNull(NotificationDeepLink.parse("", "tr:34"))
        assertNull(NotificationDeepLink.parse("   ", "tr:34"))
        assertNull(NotificationDeepLink.parse("UNKNOWN_TAB", "tr:34"))
        assertNull(NotificationDeepLink.parse(null, null))

        // Geçerli sekme + boş/eksik şehir: yalnız sekme yönlendirmesi geçerli.
        assertEquals(
            NotificationDestination(Tab.HOME, null),
            NotificationDeepLink.parse("HOME", "  ")
        )
        assertEquals(
            NotificationDestination(Tab.HOME, null),
            NotificationDeepLink.parse("HOME", null)
        )
        // Sekmenin çevresindeki boşluklar tolere edilir.
        assertEquals(
            NotificationDestination(Tab.RADAR, "tr:34"),
            NotificationDeepLink.parse(" RADAR ", "tr:34")
        )
    }

    @Test
    fun consumeExtras_readsAndRemovesBothKeysEvenWhenTabIsInvalid() {
        val extras = mutableMapOf(
            NotificationDeepLink.EXTRA_TARGET_TAB to "RADAR",
            NotificationDeepLink.EXTRA_CITY_ID to "tr:34"
        )
        val destination = NotificationDeepLink.consumeExtras(
            read = { extras[it] },
            remove = { extras.remove(it) }
        )
        assertEquals(NotificationDestination(Tab.RADAR, "tr:34"), destination)
        assertTrue(extras.isEmpty())

        // İkinci okuma (ör. konfigürasyon değişimi sonrası aynı intent) yönlendirme üretmez.
        assertNull(
            NotificationDeepLink.consumeExtras(
                read = { extras[it] },
                remove = { extras.remove(it) }
            )
        )

        val invalidExtras = mutableMapOf(
            NotificationDeepLink.EXTRA_TARGET_TAB to "BOGUS",
            NotificationDeepLink.EXTRA_CITY_ID to "tr:34"
        )
        assertNull(
            NotificationDeepLink.consumeExtras(
                read = { invalidExtras[it] },
                remove = { invalidExtras.remove(it) }
            )
        )
        assertTrue(invalidExtras.isEmpty())
    }

    @Test
    fun resolveCity_matchesByIdThenUniqueNameAndNeverPicksWrongCity() {
        val istanbul = testCity("tr:34", "İstanbul")
        val ankara = testCity("tr:06", "Ankara")
        val cities = listOf(istanbul, ankara)

        assertEquals(istanbul, NotificationDeepLink.resolveCity(cities, "tr:34"))
        assertEquals("tr:34", NotificationDeepLink.resolveCityId(cities, " tr:34 "))
        // Yalnız ad varsa benzersiz birebir eşleşme kabul edilir.
        assertEquals(ankara, NotificationDeepLink.resolveCity(cities, "Ankara"))
        assertEquals("tr:06", NotificationDeepLink.resolveCityId(cities, " Ankara "))

        // Silinmiş/bilinmeyen/boş anahtarlar güvenle yok sayılır.
        assertNull(NotificationDeepLink.resolveCity(cities, "tr:99"))
        assertNull(NotificationDeepLink.resolveCity(cities, "İzmir"))
        assertNull(NotificationDeepLink.resolveCity(cities, null))
        assertNull(NotificationDeepLink.resolveCity(cities, "  "))
        assertNull(NotificationDeepLink.resolveCity(emptyList(), "tr:34"))

        // Aynı adda birden fazla kayıt varsa hangi şehir olduğu belirsizdir; seçilmez.
        val duplicateA = testCity("tr:34", "Ankara")
        assertNull(NotificationDeepLink.resolveCity(listOf(ankara, duplicateA), "Ankara"))
        // Id eşleşmesi her zaman ad eşleşmesinden önce gelir.
        assertEquals(duplicateA, NotificationDeepLink.resolveCity(listOf(ankara, duplicateA), "tr:34"))
    }
}
