package com.lyldz.rasit

import com.lyldz.rasit.ui.screens.OnboardingFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Onboarding akışının UI'dan bağımsız kararları: 4 sayfa, "Atla"/"Devam"/"Başla"
 * etiketleri, ileri/geri hedefleri ve "geri tuşu ilk sayfada akışı bitirmez" kuralı.
 */
class OnboardingFlowTest {

    @Test
    fun thereAreFourPagesAndPermissionsIsTheLast() {
        assertEquals(4, OnboardingFlow.PAGE_COUNT)
        assertEquals(3, OnboardingFlow.PAGE_LAST)
        assertEquals(3, OnboardingFlow.PAGE_PERMISSIONS)
        assertEquals(OnboardingFlow.PAGE_LAST, OnboardingFlow.PAGE_PERMISSIONS)
        assertTrue(OnboardingFlow.isLastPage(OnboardingFlow.PAGE_PERMISSIONS))
        assertFalse(OnboardingFlow.isLastPage(OnboardingFlow.PAGE_WELCOME))
        assertFalse(OnboardingFlow.isLastPage(OnboardingFlow.PAGE_DAY))
        assertFalse(OnboardingFlow.isLastPage(OnboardingFlow.PAGE_RADAR))
    }

    @Test
    fun primaryButtonSaysDevamUntilLastPageThenBasla() {
        assertEquals("Devam", OnboardingFlow.primaryLabel(0))
        assertEquals("Devam", OnboardingFlow.primaryLabel(1))
        assertEquals("Devam", OnboardingFlow.primaryLabel(2))
        assertEquals("Başla", OnboardingFlow.primaryLabel(3))
    }

    @Test
    fun skipIsShownOnEveryPageExceptTheLast() {
        assertTrue(OnboardingFlow.showSkip(0))
        assertTrue(OnboardingFlow.showSkip(1))
        assertTrue(OnboardingFlow.showSkip(2))
        assertFalse(OnboardingFlow.showSkip(OnboardingFlow.PAGE_PERMISSIONS))
    }

    @Test
    fun devamAdvancesOnePageAndStopsAtLastPage() {
        assertEquals(1, OnboardingFlow.nextPage(0))
        assertEquals(2, OnboardingFlow.nextPage(1))
        assertEquals(3, OnboardingFlow.nextPage(2))
        // Son sayfada "Devam" yok; yine de hedef son sayfada kalır (savunmacı).
        assertEquals(3, OnboardingFlow.nextPage(3))
        assertEquals(3, OnboardingFlow.nextPage(99))
    }

    @Test
    fun walkingDevamFromFirstPageReachesPermissionsPage() {
        var page = OnboardingFlow.PAGE_WELCOME
        var steps = 0
        while (!OnboardingFlow.isLastPage(page)) {
            page = OnboardingFlow.nextPage(page)
            steps++
        }
        assertEquals(OnboardingFlow.PAGE_PERMISSIONS, page)
        assertEquals(3, steps)
    }

    @Test
    fun backFromLaterPagesGoesToPreviousPage() {
        assertEquals(0, OnboardingFlow.backTarget(1))
        assertEquals(1, OnboardingFlow.backTarget(2))
        assertEquals(2, OnboardingFlow.backTarget(3))
    }

    @Test
    fun backOnFirstPageDoesNotFinishOrLeaveTheApp() {
        // İlk sayfada geri hedefi yoktur: BackHandler hiçbir şey yapmaz; onFinish çağrılmaz.
        assertNull(OnboardingFlow.backTarget(0))
        // Savunmacı: negatif/taşkın değerlerde de akış bitmez.
        assertNull(OnboardingFlow.backTarget(-1))
    }

    @Test
    fun backNeverSkipsTheLastPageOrFinishesTheFlow() {
        for (page in 1..OnboardingFlow.PAGE_LAST) {
            val target = OnboardingFlow.backTarget(page)
            assertNotNull("Geri hedefi boş olmamalı: $page", target)
            assertEquals(page - 1, target)
            assertFalse(OnboardingFlow.isLastPage(target!!))
        }
    }

    @Test
    fun onlyPrimaryButtonOnLastPageFinishesTheFlow() {
        assertFalse(OnboardingFlow.finishOnPrimary(0))
        assertFalse(OnboardingFlow.finishOnPrimary(1))
        assertFalse(OnboardingFlow.finishOnPrimary(2))
        assertTrue(OnboardingFlow.finishOnPrimary(3))
    }

    @Test
    fun devamAndBaslaTogetherAreConsistentWithSkip() {
        // 0-2: "Devam" ilerletir, "Atla" her zaman görünür; 3: "Başla" bitirir, "Atla" yok.
        for (page in 0..OnboardingFlow.PAGE_LAST) {
            val finishes = OnboardingFlow.finishOnPrimary(page)
            assertEquals(finishes, !OnboardingFlow.showSkip(page))
            assertEquals(finishes, OnboardingFlow.isLastPage(page))
        }
    }
}
