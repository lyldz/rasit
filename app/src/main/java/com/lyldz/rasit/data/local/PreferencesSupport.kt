package com.lyldz.rasit.data.local

import androidx.datastore.core.CorruptionHandler
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences

/** Yanlış tipli tercih kaydında ClassCastException yerine güvenle null döner. */
internal inline fun <reified T> Preferences.getOrNull(key: Preferences.Key<T>): T? =
    asMap()[key] as? T

/**
 * DataStore bozulmasında kalıcı `CorruptionException` kilidini önler.
 *
 * `AppContainer` üretici çağrılarında [ReplaceFileCorruptionHandler] kullanır. Bu yardımcı,
 * başka bir fabrika/çağıran tarafından handler'sız oluşturulmuş bir `DataStore` verildiğinde
 * aynı kurtarma davranışını (bozuk dosyayı boş tercihlerle değiştirme) güvenceye alır.
 */
internal fun DataStore<Preferences>.ensureCorruptionRecovery() {
    installCorruptionHandler(this, HashSet())
}

private fun installCorruptionHandler(store: Any, visited: MutableSet<Any>) {
    if (!visited.add(store)) return
    runCatching {
        var type: Class<*>? = store.javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull {
                it.name == CORRUPTION_HANDLER_FIELD &&
                    CorruptionHandler::class.java.isAssignableFrom(it.type)
            }
            if (field != null) {
                field.isAccessible = true
                val current = field.get(store)
                if (current == null || current.javaClass.name.endsWith("NoOpCorruptionHandler")) {
                    field.set(store, ReplaceFileCorruptionHandler { emptyPreferences() })
                }
                return
            }
            type = type.superclass
        }
    }
    runCatching {
        var type: Class<*>? = store.javaClass
        while (type != null) {
            for (field in type.declaredFields) {
                if (!DataStore::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                val inner = field.get(store) ?: continue
                installCorruptionHandler(inner, visited)
            }
            type = type.superclass
        }
    }
}

private const val CORRUPTION_HANDLER_FIELD = "corruptionHandler"
