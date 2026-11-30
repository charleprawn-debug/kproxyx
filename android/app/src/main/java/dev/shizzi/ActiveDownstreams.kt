package dev.shizzi

/** Backported from carlelieser/shizzi, c22f24f (MIT; see THIRD_PARTY_NOTICES.md). */
private val TETHERABLE_REGEXES = Regex(
    """^\s*tetherable(Usb|Ncm|Wifi|WifiP2p|Bluetooth)Regexs:\s*\[(.*)]\s*$""",
    RegexOption.MULTILINE,
)

private val TYPE_BY_CONFIG = mapOf(
    "Usb" to TetheringType.USB,
    "Ncm" to TetheringType.NCM,
    "Wifi" to TetheringType.WIFI,
    "WifiP2p" to null,
    "Bluetooth" to TetheringType.BLUETOOTH,
)

fun typedTetheredInterfaces(output: String): Map<String, TetheringType?>? {
    val regexes = TETHERABLE_REGEXES.findAll(output).map { match ->
        TYPE_BY_CONFIG.getValue(match.groupValues[1]) to
            match.groupValues[2].split(",").map(String::trim).filter(String::isNotEmpty).map(::Regex)
    }.toList()
    if (regexes.isEmpty()) return null
    return tetheredInterfaces(output).associateWith { name ->
        val claimed = regexes.firstOrNull { (_, patterns) -> patterns.any { it.matches(name) } }
        if (claimed == null) TetheringType.ETHERNET else claimed.first
    }
}

fun typedTetheredInterfacesOrGuess(output: String): Map<String, TetheringType?> =
    typedTetheredInterfaces(output) ?: tetheredInterfaces(output).associateWith(::tetheringTypeOf)

fun activeDownstreamTypes(output: String): Set<TetheringType>? =
    typedTetheredInterfaces(output)?.values?.filterNotNull()?.toSet()
