package com.streakguard.app.util

import kotlinx.coroutines.CancellationException

/**
 * [runCatching] for suspending work: failures become a [Result], but coroutine cancellation still
 * propagates so a cancelled scope stops instead of running the next step.
 */
internal inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
