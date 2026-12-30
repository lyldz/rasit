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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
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
 * Sınır: Alttaki JDK soketi doğrudan kapatılamadığı için askıda kalan okuyucu thread ve
 * async `disconnect()` çağrısı, sunucu bağlantıyı kapatana veya yapılandırılmış `readTimeout`
 * dolana kadar daemon olarak bekleyebilir; kullanıcıya dönük state/dosya sızıntısı olmaz.
 */
object HttpCancellation {
    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "rasit-http-io").apply { isDaemon = true }
    }

    /** Bağlantıyı iptal edildiğinde çağıran thread'i bloklamadan kapatır. */
    fun disconnectAsync(connection: HttpURLConnection) {
        runCatching {
            ioExecutor.execute { runCatching { connection.disconnect() } }
        }
    }

    /** Bir coroutine Job'ına bağlı bağlantıları iptal handler'ıyla yönetir. */
    class CancelScope(private val job: Job?) {
        private val current = AtomicReference<HttpURLConnection?>(null)
        private var handle: DisposableHandle? = null

        @OptIn(InternalCoroutinesApi::class)
        fun attach(connection: HttpURLConnection) {
            current.set(connection)
            handle?.dispose()
            handle = job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) {
                disconnectAsync(connection)
            }
        }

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
         * Handler'ı kaldırır ve aktif bağlantıyı daemon iş parçacığında kapatır; normal
         * veya iptal çıkışında çağıran coroutine/IO thread'i bloklanmaz.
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
     * [HttpBodyTooLargeException] fırlatılır.
     */
    suspend fun readBody(
        connection: HttpURLConnection,
        bufferSize: Int = 32 * 1024,
        maxBytes: Long = Long.MAX_VALUE,
        onChunk: suspend (buffer: ByteArray, length: Int) -> Unit
    ): Long {
        val chunks = Channel<ByteArray>(capacity = 8)
        ioExecutor.execute {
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
