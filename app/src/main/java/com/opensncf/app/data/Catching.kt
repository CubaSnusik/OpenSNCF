package com.opensncf.app.data

import kotlinx.coroutines.CancellationException

/**
 * Как runCatching, но отмену корутины НЕ глотает: отмена (например, когда новая загрузка
 * заменила старую) — это не ошибка, и она не должна попадать пользователю в виде «Job was cancelled».
 */
inline fun <T> catching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
