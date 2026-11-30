package za.lc79.dash.data

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Decodes Victron "Instant Readout" BLE advertisements for battery monitors (SmartShunt/BMV).
 *
 * Manufacturer data (after the 0x02E1 company id), layout verified against a real SmartShunt 500A advert:
 *   [0]=0x10  [1]=0x02 (unused here)  [2..3]=model (LE)  [4]=record type (0x02 = battery monitor)
 *   [5..6]=nonce (LE)  [7]=first byte of the key (sanity check)  [8..]=AES-CTR encrypted payload (15 bytes)
 * Payload is a little-endian bit stream, LSB first:
 *   time-to-go 16 | voltage 16s (10mV) | alarm 16 | aux 16 | aux mode 2 | current 22s (mA)
 *   | consumed 20 (0.1Ah) | SoC 10 (0.1%)
 */
object VictronDecoder {
    const val COMPANY_ID = 0x02E1

    sealed interface Result {
        data class Ok(val battery: BatteryState) : Result
        data object WrongKey : Result
        data object NotBatteryMonitor : Result
        data class Malformed(val why: String) : Result
        /** Decrypted into nonsense: almost certainly the wrong key. */
        data object Insane : Result
    }

    /** Human-readable raw fields of the most recent decrypted payload (for diagnostics only). */
    @Volatile var lastRaw: String = ""

    fun decode(m: ByteArray, key: ByteArray): Result {
        if (key.size != 16) return Result.Malformed("bad key length")
        if (m.size < 9) return Result.Malformed("advert too short (${m.size} bytes)")
        if ((m[0].toInt() and 0xFF) != 0x10) return Result.Malformed("unexpected prefix %02X".format(m[0]))
        if ((m[4].toInt() and 0xFF) != 0x02) return Result.NotBatteryMonitor
        if (m[7] != key[0]) return Result.WrongKey
        val enc = m.copyOfRange(8, m.size)
        if (enc.size < 15) return Result.Malformed("payload too short (${enc.size} bytes, need 15)")

        // Counter block = nonce (LE) padded with zeros; payload < 16 bytes so only block 0 matters.
        val block = ByteArray(16).also { it[0] = m[5]; it[1] = m[6] }
        val ks = Cipher.getInstance("AES/ECB/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
            .doFinal(block)
        val p = ByteArray(minOf(enc.size, 16)) { (enc[it].toInt() xor ks[it].toInt()).toByte() }

        val ttg = bits(p, 0, 16)
        val volt = signed(bits(p, 16, 16), 16)
        val aux = bits(p, 48, 16)
        val auxMode = bits(p, 64, 2).toInt()
        val curRaw = bits(p, 66, 22)
        val consumed = bits(p, 88, 20)
        val soc = bits(p, 108, 10)
        lastRaw = "len=${enc.size} ttg=$ttg volt=$volt aux=$aux auxMode=$auxMode cur=$curRaw consumed=$consumed soc=$soc"
        if (volt == 0x7FFFL) return Result.Malformed("voltage n/a (0x7FFF)")
        val socUnknown = soc == 0x3FFL                       // shunt has not synchronised yet
        if (volt !in 300L..9500L || (!socUnknown && soc > 1000L)) return Result.Insane   // 3-95 V, <=100%

        val temp = if (auxMode == 2 && aux != 0xFFFFL) Math.round(aux * 0.01 - 273.15).toInt() else null
        val auxV = if (auxMode == 0 && aux != 0xFFFFL) (aux * 0.01).toFloat() else null
        return Result.Ok(
            BatteryState(
                voltage = (volt * 0.01).toFloat(),
                currentA = if (curRaw == 0x3FFFFFL) 0f else (signed(curRaw, 22) * 0.001).toFloat(),
                socPct = if (socUnknown) null else (soc * 0.1).toFloat(),
                consumedAh = if (consumed == 0xFFFFFL) 0f else (-consumed * 0.1).toFloat(),
                timeToGoMin = if (ttg == 0xFFFFL) null else ttg.toInt(),
                tempC = temp,
                auxVolts = auxV,
            ),
        )
    }

    private fun bits(d: ByteArray, offset: Int, len: Int): Long {
        var v = 0L
        for (i in 0 until len) {
            val b = offset + i
            val bit = (d[b / 8].toInt() shr (b % 8)) and 1
            v = v or (bit.toLong() shl i)
        }
        return v
    }

    private fun signed(v: Long, len: Int) = if (v and (1L shl (len - 1)) != 0L) v - (1L shl len) else v

    fun parseKey(hex: String): ByteArray? {
        val h = hex.trim()
        if (h.length != 32 || !h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(16) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
