package org.opira.book.application.usecase.utils

import arrow.core.NonEmptyList
import arrow.core.leftIor
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.RaiseAccumulate
import arrow.core.raise.accumulate
import arrow.core.raise.fold
import arrow.core.rightIor
import arrow.core.separateIor

/**
 * Maps each element in the collection using the provided block that runs in a [RaiseAccumulate] context.
 * Partitions the results into a [Pair] of:
 * - A [List] of [NonEmptyList] of accumulated errors for failed elements.
 * - A [List] of successfully processed elements.
 */
@OptIn(ExperimentalRaiseAccumulateApi::class)
inline fun <T, E, R> Iterable<T>.mapWithFailuresAndSuccessAccumulation(
    crossinline block: RaiseAccumulate<E>.(T) -> R
): Pair<List<NonEmptyList<E>>, List<R>> = map { item ->
    fold(
        { accumulate { block(item) } },
        { errors -> errors.leftIor() },
        { success -> success.rightIor() }
    )
}.separateIor()
