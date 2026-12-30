package com.lyldz.rasit.di

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Uygulama görünürlük durumu sınırı.
 *
 * Bu sınır mevcut `activityLifecycleCallbacks` / `foregroundActivities` mantığının
 * birebir karşılığıdır: `onActivityStarted` sayacı artırır, `onActivityStopped` azaltır
 * (0'da kenetlenir). Sayaç, başlatılmış (started) ve henüz durdurulmamış Activity
 * sayısıdır; yani "görünürlük / ön plan" yaklaşımıdır, "etkileşim / resumed" göstergesi
 * değildir. Çoklu pencerede odak dışındaki görünür Activity de sayılır; onPause/onResume
 * arasındaki geçişler (ör. izin iletişim kutusu) sayacı değiştirmez.
 *
 * Aşama 2'de ViewModel'ler bu `StateFlow<Boolean>` sınırını tüketebilir. Davranış
 * değişikliği yoktur ve ProcessLifecycleOwner bağımlılığı eklenmez.
 */
interface AppForegroundState {
    val isForeground: StateFlow<Boolean>
}

/** Started/durdurulmuş Activity sayacından `StateFlow<Boolean>` üretir. */
internal class StartedActivityCounter {
    private val startedActivities = AtomicInteger(0)
    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    fun onActivityStarted() {
        _isForeground.value = startedActivities.incrementAndGet() > 0
    }

    fun onActivityStopped() {
        val remaining = startedActivities.updateAndGet { count -> (count - 1).coerceAtLeast(0) }
        _isForeground.value = remaining > 0
    }
}

class ActivityForegroundState(private val application: Application) : AppForegroundState {
    private val counter = StartedActivityCounter()
    override val isForeground: StateFlow<Boolean> = counter.isForeground

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            counter.onActivityStarted()
        }

        override fun onActivityStopped(activity: Activity) {
            counter.onActivityStopped()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    init {
        application.registerActivityLifecycleCallbacks(callbacks)
    }
}
