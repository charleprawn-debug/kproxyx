package dev.shizzi

/** A failed pm command (or the word "success" in an error) never proves staging. */
internal fun isSuccessfulApexStage(exitCode: Int, output: String): Boolean =
    exitCode == 0 && output.lineSequence().any { it.trim() == "Success" } &&
        !output.contains("Failure", ignoreCase = true) &&
        !output.contains("Error:", ignoreCase = true)
