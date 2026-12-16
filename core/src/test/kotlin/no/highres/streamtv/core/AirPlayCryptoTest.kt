package no.highres.streamtv.core

import no.highres.streamtv.core.airplay.Bplist
import no.highres.streamtv.core.airplay.HapCrypto
import no.highres.streamtv.core.airplay.HapSession
import no.highres.streamtv.core.airplay.HttpMessage
import no.highres.streamtv.core.airplay.SrpClient
import no.highres.streamtv.core.airplay.Tlv8
import no.highres.streamtv.core.airplay.fromHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class AirPlayCryptoTest {
    @Test fun tlv8SplitsAndJoinsLongValues() {
        val long = ByteArray(600) { it.toByte() }
        val enc = Tlv8.encode(Tlv8.SEQ_NO to byteArrayOf(1), Tlv8.PUBLIC_KEY to long)
        assertEquals(3 + 2 + 255 + 2 + 255 + 2 + 90, enc.size)
        val dec = Tlv8.decode(enc)
        assertArrayEquals(long, dec[Tlv8.PUBLIC_KEY])
        assertArrayEquals(byteArrayOf(1), dec[Tlv8.SEQ_NO])
    }

    /** RFC 5054 appendix B test vector (SHA-1, 1024-bit group). */
    @Test fun srpMatchesRfc5054Vector() {
        val n = BigInteger(
            "EEAF0AB9ADB38DD69C33F80AFA8FC5E86072618775FF3C0B9EA2314C9C256576D674DF7496EA81D3383B4813D692C6E0E0D5D8E250B98BE48E495C1D6089DAD15DC7D7B46154D6B6CE8EF4AD69B15D4982559B297BCF1885C529F566660E57EC68EDBC3C05726CC02FD4CBF4976EAA9AFD5138FE8376435B9FC61D2FC0EB06E3",
            16,
        )
        val client = SrpClient(
            "alice", "password123", SrpClient.Group(n, BigInteger.valueOf(2)), "SHA-1",
            "60975527035CF2AD1989806F0407210BC81EDC04E2762A56AFD529DDDA2D4393".fromHex(),
        )
        assertTrue(client.publicA.toString(16).uppercase().startsWith("61D5E490F6F1B79547B0704C436F523D"))
        val b = "BD0C61512C692C0CB6D041FA01BB152D4916A1E77AF46AE105393011BAF38964DC46A0670DD125B95A981652236F99D9B681CBF87837EC996C6DA04453728610D0C6DDB58B318885D7D82C7F8DEB75CE7BD4FBAA37089E6F9C6059F388838E7A00030B331EB76840910440B1B27AAEAEEB4012B7D7665238A8E3FB004B117B58"
        client.process("BEB25379D1A8581EB5A727673A2441EE".fromHex(), b.fromHex())
        assertTrue(client.premasterSecret.toString(16).uppercase().startsWith("B0DC82BABCF30674AE450C0287745E7990A3381F63B387AAF271A10D233861E359B48220F7C4693C9AE12B0A6F67809F"))
    }

    @Test fun hapSessionFramesRoundTrip() {
        val k1 = HapCrypto.randomBytes(32)
        val k2 = HapCrypto.randomBytes(32)
        val a = HapSession(k1, k2)
        val b = HapSession(k2, k1)
        val msg = ByteArray(3000) { (it % 251).toByte() }
        val enc = a.encrypt(msg)
        assertEquals(3000 + 3 * (2 + 16), enc.size)
        // Deliver in awkward pieces to exercise buffering.
        val part1 = b.decrypt(enc.copyOfRange(0, 1500))
        val part2 = b.decrypt(enc.copyOfRange(1500, enc.size))
        assertArrayEquals(msg, part1 + part2)
        val reply = b.encrypt("ok".toByteArray())
        assertArrayEquals("ok".toByteArray(), a.decrypt(reply))
    }

    @Test fun ed25519AndX25519Work() {
        val sk = HapCrypto.randomBytes(32)
        val sig = HapCrypto.ed25519Sign(sk, "hello".toByteArray())
        assertTrue(HapCrypto.ed25519Verify(HapCrypto.ed25519Public(sk), "hello".toByteArray(), sig))
        val x = HapCrypto.newX25519()
        val y = HapCrypto.newX25519()
        assertArrayEquals(x.agree(y.public), y.agree(x.public))
    }

    @Test fun bplistRoundTrip() {
        val src = mapOf(
            "Content-Location" to "http://192.168.1.5:8080/s/1/master.m3u8",
            "Start-Position-Seconds" to 12.5,
            "streamType" to 1,
            "big" to 5_000_000_000L,
            "flag" to true,
            "name" to "Stue – æøå",
            "nested" to mapOf("value" to listOf(1, 2, 3)),
            "data" to byteArrayOf(1, 2, 3),
        )
        @Suppress("UNCHECKED_CAST")
        val back = Bplist.decode(Bplist.encode(src)) as Map<String, Any?>
        assertEquals(src["Content-Location"], back["Content-Location"])
        assertEquals(12.5, back["Start-Position-Seconds"])
        assertEquals(1L, back["streamType"])
        assertEquals(5_000_000_000L, back["big"])
        assertEquals(true, back["flag"])
        assertEquals("Stue – æøå", back["name"])
        assertEquals(listOf(1L, 2L, 3L), (back["nested"] as Map<*, *>)["value"])
        assertArrayEquals(byteArrayOf(1, 2, 3), back["data"] as ByteArray)
    }

    /** Generated with Python: plistlib.dumps({'duration': 5400.25, 'position': 61.5, 'rate': 1.0, 'readyToPlay': True}, fmt=FMT_BINARY). */
    @Test fun bplistReadsPythonOutput() {
        val hex = "62706c6973743030d40102030405060708586475726174696f6e58706f736974696f6e54726174655b7265616479546f506c6179" +
            "2340b518400000000023404ec00000000000233ff00000000000000908111a2328343d464f00000000000001010000000000000009" +
            "00000000000000000000000000000050"
        @Suppress("UNCHECKED_CAST")
        val m = Bplist.decode(hex.fromHex()) as Map<String, Any?>
        assertEquals(5400.25, m["duration"])
        assertEquals(61.5, m["position"])
        assertEquals(1.0, m["rate"])
        assertEquals(true, m["readyToPlay"])
    }

    @Test fun httpMessageParsesResponseWithBody() {
        val raw = "RTSP/1.0 200 OK\r\nCSeq: 3\r\nContent-Length: 4\r\n\r\nabcdEXTRA".toByteArray()
        val (msg, used) = HttpMessage.parse(raw)!!
        assertEquals(200, msg.statusCode)
        assertEquals("3", msg.header("cseq"))
        assertEquals("abcd", String(msg.body))
        assertEquals(raw.size - 5, used)
        assertEquals(null, HttpMessage.parse("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nabc".toByteArray()))
    }
}
