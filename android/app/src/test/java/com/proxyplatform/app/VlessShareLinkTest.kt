package com.proxyplatform.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VlessShareLinkTest {
    @Test fun parsesTlsWebSocketShareLink() {
        val parsed = VlessShareLink.parse("vless://11111111-1111-1111-1111-111111111111@example.com:443?encryption=none&security=tls&sni=cdn.example&type=ws&host=cdn.example&path=%2Fedge#Main")
        assertEquals("example.com", parsed.host)
        assertEquals(443, parsed.port)
        assertEquals("11111111-1111-1111-1111-111111111111", parsed.uuid)
        assertEquals("Main", parsed.name)
    }

    @Test fun parsesRealityAndGrpc() {
        val parsed = VlessShareLink.parse("vless://11111111-1111-1111-1111-111111111111@example.com:443?security=reality&sni=example.org&fp=chrome&pbk=PUBLICKEY&sid=ABCD&type=grpc&serviceName=tunnel")
        assertEquals("example.com", parsed.host)
        assertEquals(443, parsed.port)
    }

    @Test fun rejectsUnknownEncryptionUnsupportedTransportAndMissingRealityKey() {
        val uuid = "11111111-1111-1111-1111-111111111111"
        assertTrue(runCatching { VlessShareLink.parse("vless://$uuid@example.com:443?encryption=aes-128-gcm") }.isFailure)
        assertTrue(runCatching { VlessShareLink.parse("vless://$uuid@example.com:443?type=quic") }.isFailure)
        assertTrue(runCatching { VlessShareLink.parse("vless://$uuid@example.com:443?security=reality") }.isFailure)
    }
}
