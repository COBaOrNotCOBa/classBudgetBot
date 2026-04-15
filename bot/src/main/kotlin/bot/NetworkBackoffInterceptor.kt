package bot

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * OkHttp-интерсептор, предотвращающий tight-loop при потере сети.
 *
 * Когда запрос завершается с IOException (нет интернета, DNS-ошибка и т.д.),
 * интерсептор увеличивает задержку перед следующим запросом по экспоненте
 * (1 с → 2 с → 4 с → … → 30 с). При успешном запросе задержка сбрасывается.
 */
class NetworkBackoffInterceptor : Interceptor {

    @Volatile
    private var backoffMs: Long = 0L

    override fun intercept(chain: Interceptor.Chain): Response {
        if (backoffMs > 0) {
            try {
                Thread.sleep(backoffMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        return try {
            val response = chain.proceed(chain.request())
            backoffMs = 0L
            response
        } catch (e: IOException) {
            backoffMs = if (backoffMs == 0L) 1_000L else (backoffMs * 2).coerceAtMost(30_000L)
            println("Сеть недоступна, следующая попытка через ${backoffMs / 1000} с: ${e.message}")
            throw e
        }
    }
}
