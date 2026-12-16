package com.example.ui.screens

internal const val ADMOB_NATIVE_UNIT = "ca-app-pub-4967618709234736/9709848254"
internal const val ADMOB_REWARDED_UNIT = "ca-app-pub-4967618709234736/3529426596"
internal const val ADMOB_TEST_NATIVE = "ca-app-pub-3940256099942544/2247696110"
internal const val ADMOB_TEST_REWARDED = "ca-app-pub-3940256099942544/5224354917"

internal fun confirmedAdUnit(
    enabled: Boolean, remote: String, real: String, test: String,
    debug: Boolean, qa: Boolean, productionBackend: Boolean,
): String? = when {
    !enabled -> null
    debug && qa && !productionBackend && (remote == test || remote == real) -> test
    debug -> null
    productionBackend && remote == real -> real
    else -> null
}

// Index is zero-based; a boundary of 6 is between organic indices 5 and 6.
internal fun nearbyReelAdBoundary(index: Int, count: Int, lastAttempted: Int): Int? {
    if (index < 0 || count < 7) return null
    val next = (index / 6 + 1) * 6
    return next.takeIf { it > lastAttempted && it < count && it - index in 1..2 }
}
