package dev.cowarp

import java.math.BigInteger
import java.net.InetAddress

/** An address range, as "1.0.1.0/24" or "240e::/20". */
class Cidr(val address: InetAddress, val length: Int) {
    val bits = address.address.size * 8
    val start: BigInteger = BigInteger(1, address.address)
    val end: BigInteger = start + BigInteger.ONE.shiftLeft(bits - length) - BigInteger.ONE

    override fun toString() = "${address.hostAddress}/$length"
    override fun equals(other: Any?) = other is Cidr && other.address == address && other.length == length
    override fun hashCode() = address.hashCode() * 31 + length

    companion object {
        fun parse(text: String): Cidr {
            val slash = text.indexOf('/')
            require(slash > 0) { "not a range: $text" }
            // A literal address: getByName doesn't look anything up.
            val address = InetAddress.getByName(text.substring(0, slash))
            val length = text.substring(slash + 1).toInt()
            require(length in 0..address.address.size * 8) { "bad length: $text" }
            return Cidr(address, length)
        }

        fun of(start: BigInteger, length: Int, bits: Int): Cidr {
            val raw = start.toByteArray()
            val bytes = ByteArray(bits / 8)
            // BigInteger may add a leading zero byte, or need fewer bytes.
            val n = minOf(raw.size, bytes.size)
            System.arraycopy(raw, raw.size - n, bytes, bytes.size - n, n)
            return Cidr(InetAddress.getByAddress(bytes), length)
        }
    }
}

object Cidrs {
    /**
     * The ranges that together cover everything in a [bits]-bit address
     * space except [skip]: for Android before 13, where a VPN can only add
     * routes, not exclude them.
     */
    fun complement(skip: List<Cidr>, bits: Int): List<Cidr> {
        val out = ArrayList<Cidr>()
        val last = BigInteger.ONE.shiftLeft(bits) - BigInteger.ONE
        var pos = BigInteger.ZERO
        for (c in skip.sortedBy { it.start }) {
            if (c.start > pos) cover(pos, c.start - BigInteger.ONE, bits, out)
            if (c.end >= pos) pos = c.end + BigInteger.ONE
        }
        if (pos <= last) cover(pos, last, bits, out)
        return out
    }

    /** Adds the fewest ranges that exactly cover [start]..[end]. */
    private fun cover(start: BigInteger, end: BigInteger, bits: Int, out: MutableList<Cidr>) {
        var s = start
        while (s <= end) {
            // The biggest block that starts at s and stays within end.
            var size = if (s.signum() == 0) bits else s.lowestSetBit
            while (s + BigInteger.ONE.shiftLeft(size) - BigInteger.ONE > end) size--
            out += Cidr.of(s, bits - size, bits)
            s += BigInteger.ONE.shiftLeft(size)
        }
    }
}
