package com.proxyplatform.app

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/** Parser for standard vless:// share links; the URI is stored in encrypted profile credentials. */
internal object VlessShareLink {
    data class Parsed(val host: String, val port: Int, val uuid: String, val name: String)
    fun parse(link: String): Parsed {
        val uri = runCatching { URI(link.trim()) }.getOrElse { throw IllegalArgumentException("رابط VLESS غير صالح.") }
        require(uri.scheme.equals("vless", true)) { "أدخل رابط VLESS يبدأ بـ vless://." }
        val uuid = uri.rawUserInfo?.substringBefore(':')?.takeIf(String::isNotBlank) ?: throw IllegalArgumentException("رابط VLESS لا يحتوي على UUID.")
        val host = uri.host?.takeIf(String::isNotBlank) ?: throw IllegalArgumentException("رابط VLESS لا يحتوي على عنوان خادم صالح.")
        val port = uri.port
        require(port in 1..65535) { "منفذ VLESS غير صالح." }
        val encryption = query(uri, "encryption")
        require(encryption.isNullOrBlank() || encryption == "none") { "قيمة encryption غير مدعومة؛ يجب أن تكون none." }
        runCatching { java.util.UUID.fromString(uuid) }.getOrElse { throw IllegalArgumentException("معرّف UUID في رابط VLESS غير صالح.") }
        val transport = query(uri, "type")?.lowercase() ?: "tcp"
        require(transport in setOf("tcp", "ws", "grpc", "httpupgrade", "h2", "http")) { "نقل VLESS غير مدعوم: $transport" }
        val security = query(uri, "security")?.lowercase()
        require(security.isNullOrBlank() || security in setOf("none", "tls", "reality")) { "أمن VLESS غير مدعوم: $security" }
        if (security == "reality") require(!query(uri, "pbk").isNullOrBlank() || !query(uri, "publicKey").isNullOrBlank()) { "رابط REALITY لا يحتوي على pbk (public key)." }
        val fragment = uri.rawFragment?.let { decode(it) }
        return Parsed(host, port, uuid, fragment?.takeIf(String::isNotBlank) ?: "VLESS · $host")
    }
    fun outbound(link: String, uuid: String, host: String, port: Int): JSONObject {
        val uri = URI(link.trim())
        val q: (String) -> String? = { query(uri, it)?.takeIf(String::isNotBlank) }
        val result = JSONObject().put("type", "vless").put("tag", "proxy").put("server", host).put("server_port", port).put("uuid", uuid)
        q("flow")?.let { result.put("flow", it) }
        val transport = q("type")?.lowercase() ?: "tcp"
        require(transport in setOf("tcp", "ws", "grpc", "httpupgrade", "h2", "http")) { "نقل VLESS غير مدعوم: $transport" }
        if (transport != "tcp") {
            val cfg = JSONObject().put("type", if (transport == "http") "http" else transport)
            when (transport) {
                "ws", "httpupgrade" -> { q("path")?.let { cfg.put("path", it) }; q("host")?.let { cfg.put("headers", JSONObject().put("Host", it)) } }
                "grpc" -> q("serviceName")?.let { cfg.put("service_name", it) }
                "h2", "http" -> { q("path")?.let { cfg.put("path", it) }; q("host")?.let { cfg.put("host", JSONArray().put(it)) } }
            }
            result.put("transport", cfg)
        }
        when (q("security")?.lowercase()) {
            null, "", "none" -> Unit
            "tls" -> {
                val tls = tlsOptions(q)
                (q("allowInsecure") == "1" || q("insecure") == "1").takeIf { it }?.let { tls.put("insecure", true) }
                result.put("tls", tls)
            }
            "reality" -> {
                val tls = tlsOptions(q)
                val reality = JSONObject().put("enabled", true)
                (q("pbk") ?: q("publicKey"))?.let { reality.put("public_key", it) }
                (q("sid") ?: q("shortId"))?.let { reality.put("short_id", it) }
                require(reality.has("public_key")) { "رابط REALITY لا يحتوي على pbk (public key)." }
                tls.put("reality", reality)
                result.put("tls", tls)
            }
            else -> throw IllegalArgumentException("أمن VLESS غير مدعوم: ${q("security")}")
        }
        return result
    }
    fun hasFlow(link: String): Boolean = query(URI(link.trim()), "flow")?.isNotBlank() == true

    private fun query(uri: URI, key: String): String? = uri.rawQuery?.split('&')?.firstNotNullOfOrNull { entry ->
        val parts = entry.split('=', limit = 2)
        if (decode(parts[0]) == key) decode(parts.getOrElse(1) { "" }) else null
    }
    private fun decode(value: String): String = runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)

    private fun tlsOptions(q: (String) -> String?): JSONObject {
        val tls = JSONObject().put("enabled", true)
        (q("sni") ?: q("serverName"))?.let { tls.put("server_name", it) }
        q("fp")?.let { tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", it)) }
        q("alpn")?.split(',')?.filter(String::isNotBlank)?.let { tls.put("alpn", JSONArray(it)) }
        return tls
    }
}
