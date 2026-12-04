package com.proxyplatform.app

/**
 * The repair dialog previously replaced every download, validation, Binder, and
 * PackageManager failure with the same generic sentence. Keep the useful local
 * exception detail visible without allowing an unbounded error to fill the UI.
 */
internal fun broadcastRepairFailureMessage(failure: Throwable, arabic: Boolean): String {
    val detail = generateSequence(failure) { it.cause }
        .mapNotNull { cause -> cause.message?.takeIf { it.isNotBlank() } }
        .distinct()
        .joinToString(" — ")
        .replace(Regex("\\s+"), " ")
        .take(MAX_DETAIL_CHARS)
        .ifBlank { failure.javaClass.simpleName }

    return if (arabic) {
        "تعذر تجهيز تحديث التوافق. السبب: $detail. افتح سجل التشخيص أسفل الصفحة لعرض التفاصيل الكاملة."
    } else {
        "Could not stage the compatibility update. Reason: $detail. Open the diagnostics log below for full details."
    }
}

private const val MAX_DETAIL_CHARS = 280
