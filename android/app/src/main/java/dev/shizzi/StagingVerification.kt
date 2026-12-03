package dev.shizzi

/** A failed pm command (or the word "success" in an error) never proves staging. */
internal fun isSuccessfulApexStage(exitCode: Int, output: String): Boolean =
    exitCode == 0 && output.lineSequence().any {
        it.trim() in setOf("Success", "Success. Reboot device to apply staged session")
    } &&
        !output.contains("Failure", ignoreCase = true) &&
        !output.contains("Error:", ignoreCase = true)
