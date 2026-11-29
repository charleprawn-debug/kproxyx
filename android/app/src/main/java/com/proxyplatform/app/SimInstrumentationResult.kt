package com.proxyplatform.app

/** `am instrument` can exit zero even when the telephony operation failed. */
internal object SimInstrumentationResult {
    fun succeeded(output: String): Boolean {
        val status = Regex("(?m)^INSTRUMENTATION_CODE:\\s*(-?\\d+)\\s*$")
            .find(output)?.groupValues?.get(1)?.toIntOrNull()
        val success = Regex("(?im)^INSTRUMENTATION_RESULT:\\s*success=true\\s*$").containsMatchIn(output)
        val failure = Regex(
            "(?im)^INSTRUMENTATION_(?:RESULT|STATUS):\\s*(?:error|shortMsg|failure)\\s*[:=]"
        ).containsMatchIn(output)
        return success && !failure && (status == -1 || status == 0)
    }
}
