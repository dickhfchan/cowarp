package dev.cowarp

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.math.BigInteger

class CidrsTest {
    private fun cidrs(vararg s: String) = s.map(Cidr::parse)

    /** Every address is in exactly one of [skip] + complement, and the complement is in order. */
    private fun assertPartition(skip: List<Cidr>, bits: Int) {
        val routes = Cidrs.complement(skip, bits)
        val all = (skip + routes).sortedBy { it.start }
        var next = BigInteger.ZERO
        for (c in all) {
            assertEquals("gap or overlap at $c", next, c.start)
            next = c.end + BigInteger.ONE
        }
        assertEquals(BigInteger.ONE.shiftLeft(bits), next)
    }

    @Test
    fun parse() {
        val c = Cidr.parse("1.0.8.0/21")
        assertEquals("1.0.8.0/21", c.toString())
        assertEquals(BigInteger.valueOf(0x01000800), c.start)
        assertEquals(BigInteger.valueOf(0x01000FFF), c.end)
        assertEquals(128, Cidr.parse("240e::/20").bits)
    }

    @Test
    fun complementOfNothingIsEverything() {
        assertEquals(cidrs("0.0.0.0/0"), Cidrs.complement(emptyList(), 32))
    }

    @Test
    fun complementOfHalf() {
        assertEquals(cidrs("128.0.0.0/1"), Cidrs.complement(cidrs("0.0.0.0/1"), 32))
        assertEquals(cidrs("0.0.0.0/1"), Cidrs.complement(cidrs("128.0.0.0/1"), 32))
    }

    @Test
    fun complementOfOneAddress() {
        val routes = Cidrs.complement(cidrs("0.0.0.1/32"), 32)
        assertEquals(32, routes.size)
        assertPartition(cidrs("0.0.0.1/32"), 32)
    }

    @Test
    fun complementOfLan() {
        val lan4 = cidrs("10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/4", "240.0.0.0/4")
        assertPartition(lan4, 32)
        val lan6 = cidrs("fc00::/7", "fe80::/10", "ff00::/8")
        assertPartition(lan6, 128)
    }

    @Test
    fun complementWithOverlaps() {
        // Overlapping and repeated ranges skip the same as their union.
        val skip = cidrs("10.1.0.0/16", "10.0.0.0/8", "10.0.0.0/8", "10.200.0.0/24")
        assertEquals(Cidrs.complement(cidrs("10.0.0.0/8"), 32), Cidrs.complement(skip, 32))
    }

    /** The real list, compacted as on Android before 13: 3,329 routes, as counted with Python's ipaddress. */
    @Test
    fun chinaCompact() {
        val china = File("src/main/assets/china-ipv4.txt").readLines().filter(String::isNotBlank).map(Cidr::parse)
        val lan4 = cidrs("10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/4", "240.0.0.0/4")
        val skip = lan4 + china.filter { it.length <= 20 }
        assertEquals(1672, china.count { it.length <= 20 })
        assertEquals(3329, Cidrs.complement(skip, 32).size)
        assertPartition(skip, 32)
    }
}
