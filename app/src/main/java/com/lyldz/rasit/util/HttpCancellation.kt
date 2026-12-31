package com.lyldz.rasit.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * HTTP iptal yardımcıları.
 *
 * JDK `HttpURLConnection.disconnect()` gövde okuması askıdayken `MeteredStream` kilidini
 * bekleyebilir ve `InputStream.read()` iptal edilemez. Bu nedenle:
 * - İptal handler'ı `disconnect()` çağrısını **çağıran thread'de senkron çalıştırmaz**;
 *   daemon iş parçacıklarına devreder.
 * - Gövde okuması ayrı bir daemon okuyucu iş parçacığında yapılır ve coroutine'e kanal
 *   üzerinden aktarılır; coroutine iptal edildiğinde çağıran taraf beklemeden sonlanır,
 *   geçici dosya/tampon temizliği hemen yapılır.
 *
 * Thread sınırları (D1): okuyucu görevler sınırlı sayıda daemon thread kullanan bir havuza
 * (`IO_POOL_MAX_THREADS`, kuyruk yok) verilir; havuz dolduğunda istek askıda bırakılmaz,
 * hızlı bir `IOException` ile reddedilir. İptal temizliği (`disconnectAsync`) bu havuzdan
 * ayrı, küçük ve garantili bir daemon havuzunda çalışır; böylece okuyucular askıda kalsa
 * bile iptaller sıraya girmez ve `disconnectAsync` çağıran thread'i bloklamaz.
 *
 * Sınır: Alttaki JDK soketi doğrudan kapatılamadığı için askıda kalan okuyucu thread ve
 * async `disconnect()` çağrısı, sunucu bağlantıyı kapatana veya yapılandırılmış `readTimeout`
 * dolana kadar daemon olarak bekleyebilir; kullanıcıya dönük state/dosya sızıntısı olmaz.
 * Okuyucu thread'ler en fazla [IO_POOL_MAX_THREADS] ile sınırlıdır.
 */
object HttpCancellation {
    /** Eşzamanlı gövde okuyucu thread üst sınırı. */
    internal const val IO_POOL_MAX_THREADS = 8

    /** İptal/temizlik (`disconnectAsync`) için ayrılmış thread üst sınırı. */
    internal const val DISCONNECT_POOL_MAX_THREADS = 2

    private const val KEEP_ALIVE_SECONDS = 30L

    /**
     * Okuyucu havuzu: core 0 / max [IO_POOL_MAX_THREADS], 30 sn keep-alive, kuyruk yok
     * (`SynchronousQueue`). Boşta kalan thread'ler kapanır; sınır aşılırsa görev
     * reddedilir (çağıran bunu hızlı bir ağ hatasına çevirir).
     */
    private val ioExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        0,
        IO_POOL_MAX_THREADS,
        KEEP_ALIVE_SECONDS,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        daemonThreadFactory("rasit-http-io")
    )

    /**
     * `disconnectAsync` havuzu: okuyuculardan bağımsız, sabit [DISCONNECT_POOL_MAX_THREADS]
     * thread + kuyruk. Kuyruk sınırsız olduğundan görev reddedilmez; `disconnect()` bir
     * süre kilitte beklerse diğer temizlikler sıraya girer, çağıranlar bloklanmaz.
     */
    private val disconnectExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        DISCONNECT_POOL_MAX_THREADS,
        DISCONNECT_POOL_MAX_THREADS,
        KEEP_ALIVE_SECONDS,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(),
        daemonThreadFactory("rasit-http-disconnect")
    )

    private fun daemonThreadFactory(prefix: String): ThreadFactory {
        val counter = AtomicInteger(0)
        return ThreadFactory { runnable ->
            Thread(runnable, "$prefix-${counter.incrementAndGet()}").apply { isDaemon = true }
        }
    }

    /**
     * Bağlantıyı iptal edildiğinde çağıran thread'i bloklamadan kapatır.
     * Okuyucu havuzundan bağımsız temizlik havuzunda çalışır; görev kabul edilemezse
     * (yalnız kapanma sırasında) sessizce yutulur.
     */
    fun disconnectAsync(connection: HttpURLConnection) {
        runCatching {
            disconnectExecutor.execute { runCatching { connection.disconnect() } }
        }
    }

    /**
     * Bir coroutine Job'ına bağlı bağlantıları iptal handler'ıyla yönetir.
     *
     * [attach] edilen her bağlantı için `disconnectAsync` **en fazla bir kez** çağrılır:
     * iptal handler'ı aktif bağlantıyı atomik olarak sahiplenip kapatır; ardından gelen
     * [disposeAndDisconnect] aynı bağlantıyı ikinci kez kapatmaz. Ters sırada da
     * (normal çıkış önce kapatır, iptal handler'ı sonra çalışır) handler `compareAndSet`
     * başarısız olduğu için tekrar kapatmaz.
     */
    class CancelScope(private val job: Job?) {
        private val current = AtomicReference<HttpURLConnection?>(null)
        private var handle: DisposableHandle? = null

        @OptIn(InternalCoroutinesApi::class)
        fun attach(connection: HttpURLConnection) {
            val previous = current.getAndSet(connection)
            handle?.dispose()
            if (previous != null && previous !== connection) {
                disconnectAsync(previous)
            }
            val newHandle = job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) {
                if (current.compareAndSet(connection, null)) {
                    disconnectAsync(connection)
                }
            }
            handle = newHandle
        }

        /**
         * Handler'ı devre dışı bırakır ve aktif bağlantı referansını bırakır; kapatma
         * sorumluluğu çağırana aittir (ör. yönlendirme sonrası eski bağlantıyı kapatmak).
         */
        fun detachCurrent() {
            handle?.dispose()
            handle = null
            current.set(null)
        }

        /** İptal handler'ını devre dışı bırakır; kapatma çağrısı [disposeAndDisconnect] ile yapılır. */
        fun dispose() {
            handle?.dispose()
            handle = null
        }

        /**
         * Handler'ı kaldırır ve hâlâ bu kapsama ait olan aktif bağlantıyı daemon iş
         * parçacığında kapatır; daha önce iptal handler'ı tarafından kapatılmış bağlantı
         * için ikinci bir `disconnectAsync` çağrısı yapılmaz. Normal veya iptal çıkışında
         * çağıran coroutine/IO thread'i bloklanmaz.
         */
        fun disposeAndDisconnect() {
            dispose()
            current.getAndSet(null)?.let(::disconnectAsync)
        }
    }

    class HttpBodyTooLargeException : IOException("Yanıt gövdesi boyut sınırını aştı")

    suspend fun readBodyText(
        connection: HttpURLConnection,
        maxBytes: Long = Long.MAX_VALUE
    ): String {
        val output = ByteArrayOutputStream()
        readBody(connection, maxBytes = maxBytes) { buffer, length ->
            output.write(buffer, 0, length)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    /**
     * Gövdeyi parça parça okur. Blocking okuma ayrı daemon okuyucu thread'dedir; iptal
     * edildiğinde coroutine beklemeden [CancellationException] alır ve `finally`
     * bloklarındaki temizlik hemen çalışır. Gövde [maxBytes] aşılırsa
     * [HttpBodyTooLargeException] fırlatılır. Okuyucu havuzu doluysa görev sıraya
     * alınmadan `IOException` ile reddedilir.
     */
    suspend fun readBody(
        connection: HttpURLConnection,
        bufferSize: Int = 32 * 1024,
        maxBytes: Long = Long.MAX_VALUE,
        onChunk: suspend (buffer: ByteArray, length: Int) -> Unit
    ): Long {
        val chunks = Channel<ByteArray>(capacity = 8)
        val reader = Runnable {
            try {
                connection.inputStream.use { input ->
                    val buffer = ByteArray(bufferSize)
                    var produced = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (produced + read > maxBytes) throw HttpBodyTooLargeException()
                        produced += read
                        val result = try {
                            chunks.trySendBlocking(buffer.copyOf(read))
                        } catch (_: Throwable) {
                            break
                        }
                        if (result.isClosed) break
                    }
                }
                chunks.close()
            } catch (t: Throwable) {
                chunks.close(t)
            }
        }
        val submitted = try {
            ioExecutor.execute(reader)
            true
        } catch (_: RejectedExecutionException) {
            false
        }
        if (!submitted) {
            chunks.cancel()
            throw IOException("HTTP okuyucu havuzu dolu; istek askıda bırakılmadı.")
        }
        var total = 0L
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val received = chunks.receiveCatching()
                if (received.isClosed) {
                    received.exceptionOrNull()?.let { throw it }
                    break
                }
                val chunk = received.getOrThrow()
                total += chunk.size
                onChunk(chunk, chunk.size)
            }
        } finally {
            chunks.cancel()
        }
        return total
    }
}
