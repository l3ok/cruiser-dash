package za.lc79.dash

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.VictronDecoder

class VictronDecoderTest {
    private val key = VictronDecoder.parseKey("a0112233445566778899aabbccddeeff")!!

    private fun put(d: ByteArray, offset: Int, len: Int, value: Long) {
        for (i in 0 until len) if ((value shr i) and 1L == 1L) {
            val b = offset + i
            d[b / 8] = (d[b / 8].toInt() or (1 shl (b % 8))).toByte()
        }
    }

    /** Builds an advertisement the way a SmartShunt would (independent bit packing + AES). */
    private fun advert(
        ttg: Long, mv10: Long, auxMode: Long, aux: Long, curMa: Long, consumed01: Long, soc01: Long,
        nonce: Int = 0x1234, k: ByteArray = key,
    ): ByteArray {
        val p = ByteArray(15)
        put(p, 0, 16, ttg); put(p, 16, 16, mv10 and 0xFFFF); put(p, 48, 16, aux)
        put(p, 64, 2, auxMode); put(p, 66, 22, curMa and 0x3FFFFF)
        put(p, 88, 20, consumed01); put(p, 108, 10, soc01)
        val block = ByteArray(16).also { it[0] = (nonce and 0xFF).toByte(); it[1] = (nonce shr 8).toByte() }
        val ks = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES")) }.doFinal(block)
        val enc = ByteArray(15) { (p[it].toInt() xor ks[it].toInt()).toByte() }
        return byteArrayOf(0x10, 0x02, 0x89.toByte(), 0xA3.toByte(), 0x02, (nonce and 0xFF).toByte(), (nonce shr 8).toByte(), k[0]) + enc
    }

    @Test fun decodesCharging() {
        val r = VictronDecoder.decode(advert(0xFFFF, 1352, 3, 0xFFFF, 19_500, 214, 823), key) as VictronDecoder.Result.Ok
        assertEquals(13.52f, r.battery.voltage, 0.001f)
        assertEquals(19.5f, r.battery.currentA, 0.001f)
        assertEquals(-21.4f, r.battery.consumedAh, 0.001f)
        assertEquals(82.3f, r.battery.socPct!!, 0.001f)
        assertNull(r.battery.timeToGoMin)
    }

    @Test fun decodesDischargeAndAuxVoltage() {
        val r = VictronDecoder.decode(advert(435, 1204, 0, 1263, -7_250, 900, 640), key) as VictronDecoder.Result.Ok
        assertEquals(-7.25f, r.battery.currentA, 0.001f)
        assertEquals(435, r.battery.timeToGoMin)
        assertEquals(12.63f, r.battery.auxVolts!!, 0.001f)
        assertNull(r.battery.tempC)
    }

    @Test fun decodesAuxTemperature() {
        val r = VictronDecoder.decode(advert(0xFFFF, 1300, 2, 29815, 0, 0, 1000), key) as VictronDecoder.Result.Ok
        assertEquals(25, r.battery.tempC)
    }

    @Test fun wrongKeyIsDetected() {
        val other = VictronDecoder.parseKey("b0f0e1d2c3b4a5968778695a4b3c2d1e")!!
        assertTrue(VictronDecoder.decode(advert(0, 1300, 3, 0, 0, 0, 500), other) === VictronDecoder.Result.WrongKey)
    }

    @Test fun badKeyHexRejected() {
        assertNull(VictronDecoder.parseKey("xyz"))
        assertNull(VictronDecoder.parseKey("a0112233445566778899aabbccddee"))
    }

    @Test fun garbageFromAMistypedKeyIsRejectedNotShown() {
        // Same first byte (passes the key-check byte) but a wrong remainder -> decrypts to nonsense.
        val typo = VictronDecoder.parseKey("a0ffeeddccbbaa998877665544332211")!!
        var insane = 0
        for (nonce in 1..200) {
            val r = VictronDecoder.decode(advert(0xFFFF, 1352, 3, 0xFFFF, 19_500, 214, 823, nonce = nonce, k = key), typo)
            if (r === VictronDecoder.Result.Insane) insane++
            if (r is VictronDecoder.Result.Ok) assertTrue("garbage must not look like a real reading", r.battery.voltage in 3f..95f && (r.battery.socPct ?: 0f) <= 100f)
        }
        assertTrue("most garbage should be rejected, got $insane/200", insane > 120)
    }

    @Test fun unsynchronisedShuntStillShowsVoltageAndCurrent() {
        // SoC raw 0x3FF = "n/a" until the shunt has synchronised; that used to be rejected as malformed.
        val r = VictronDecoder.decode(advert(0xFFFF, 1281, 3, 0xFFFF, -4_200, 0xFFFFF, 0x3FF), key) as VictronDecoder.Result.Ok
        assertNull(r.battery.socPct)
        assertEquals(12.81f, r.battery.voltage, 0.001f)
        assertEquals(-4.2f, r.battery.currentA, 0.001f)
    }

    @Test fun malformedCarriesAReason() {
        val short = byteArrayOf(0x10, 0x02, 0x89.toByte(), 0xA3.toByte(), 0x02, 0x34, 0x12, key[0]) + ByteArray(6)
        val r = VictronDecoder.decode(short, key) as VictronDecoder.Result.Malformed
        assertTrue(r.why.contains("too short"))
    }

    /**
     * Regression test with a REAL advert captured from the user's SmartShunt (battery idle/charging, engine running).
     * The key is read from the git-ignored victron.properties, so it is never hard-coded; skipped if absent.
     */
    @Test fun decodesARealSmartShuntAdvert() {
        val f = java.io.File("../victron.properties")
        org.junit.Assume.assumeTrue(f.exists())
        val props = java.util.Properties().apply { f.inputStream().use { load(it) } }
        val realKey = VictronDecoder.parseKey(props.getProperty("key", ""))
        org.junit.Assume.assumeTrue(realKey != null)
        val adv = "100289A302A5CAA0FF259C1AF448E3E00ADF12591B4465".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        org.junit.Assume.assumeTrue(adv[7] == realKey!![0])
        val r = VictronDecoder.decode(adv, realKey) as VictronDecoder.Result.Ok
        assertEquals(13.62f, r.battery.voltage, 0.001f)
        assertEquals(0.604f, r.battery.currentA, 0.001f)
        assertEquals(100.0f, r.battery.socPct!!, 0.001f)
        assertEquals(13.87f, r.battery.auxVolts!!, 0.001f)
        assertNull(r.battery.timeToGoMin)
    }
}
