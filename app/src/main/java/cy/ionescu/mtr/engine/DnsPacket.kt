// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import java.security.SecureRandom

/** Small bounded PTR codec. Never trusts compression offsets or record lengths. */
internal object DnsPacket {
    private val transactionIds = SecureRandom()

    /** Encodes one ordinary recursive PTR/IN question for the platform DNS resolver. */
    fun ptrQuery(query: String): ByteArray {
        require(query.length in 1..254) { "Invalid DNS name length" }
        val labels = query.removeSuffix(".").split('.')
        require(labels.all { label ->
            label.length in 1..63 && label.all { it.code in 33..126 && it != '\\' }
        }) { "DNS labels must contain 1..63 printable ASCII characters" }
        val nameLength = labels.sumOf { it.length + 1 } + 1
        require(nameLength <= 255) { "DNS name exceeds 255 bytes" }

        val packet = ByteArray(12 + nameLength + 4)
        val id = transactionIds.nextInt(65536)
        packet[0] = (id ushr 8).toByte()
        packet[1] = id.toByte()
        packet[2] = 1 // RD; all other header flags are zero.
        packet[5] = 1 // QDCOUNT; answer, authority and additional counts are zero.
        var at = 12
        for (label in labels) {
            packet[at++] = label.length.toByte()
            for (character in label) packet[at++] = character.code.toByte()
        }
        at++ // Root label is the zero-initialized byte after the final label.
        packet[at + 1] = 12 // QTYPE PTR.
        packet[at + 3] = 1 // QCLASS IN.
        return packet
    }

    fun ptrName(packet: ByteArray, question: String): String? = runCatching {
        require(packet.size in 12..65535)
        fun u16(offset: Int): Int {
            require(offset >= 0 && offset + 1 < packet.size)
            return ((packet[offset].toInt() and 255) shl 8) or (packet[offset + 1].toInt() and 255)
        }
        fun name(start: Int): Pair<String, Int> {
            var at = start
            var next = -1
            var hops = 0
            var length = 0
            val seen = HashSet<Int>()
            val labels = ArrayList<String>()
            while (true) {
                require(at in packet.indices && seen.add(at) && ++hops <= 128)
                val size = packet[at].toInt() and 255
                if (size == 0) { if (next < 0) next = at + 1; break }
                if (size and 0xc0 == 0xc0) {
                    require(at + 1 < packet.size)
                    if (next < 0) next = at + 2
                    at = ((size and 63) shl 8) or (packet[at + 1].toInt() and 255)
                    continue
                }
                require(size in 1..63 && at + 1 + size <= packet.size)
                val bytes = packet.copyOfRange(at + 1, at + 1 + size)
                require(bytes.all { (it.toInt() and 255) in 33..126 })
                val label = bytes.toString(Charsets.US_ASCII)
                require(label.none { it == '.' || it == '\\' })
                length += size + 1
                require(length <= 254)
                labels += label
                at += size + 1
            }
            return labels.joinToString(".") to next
        }
        val flags = u16(2)
        require(flags and 0x8000 != 0 && flags and 0x7800 == 0 && flags and 0x020f == 0 && u16(4) == 1)
        val q = name(12)
        require(q.first.equals(question.trimEnd('.'), ignoreCase = true))
        require(u16(q.second) == 12 && u16(q.second + 2) == 1)
        var at = q.second + 4
        val aliases = mutableMapOf<String, String>()
        val ptrs = mutableMapOf<String, String>()
        val answers = u16(6)
        require(answers <= 256)
        repeat(answers) {
            val owner = name(at); at = owner.second
            val type = u16(at); val clazz = u16(at + 2)
            val size = u16(at + 8); at += 10
            require(at + size <= packet.size)
            if (clazz == 1 && (type == 12 || type == 5)) {
                val target = name(at)
                require(target.second == at + size)
                if (type == 12) ptrs[owner.first.lowercase()] = target.first
                else aliases[owner.first.lowercase()] = target.first.lowercase()
            }
            at += size
        }
        var current = question.trimEnd('.').lowercase()
        val visited = HashSet<String>()
        repeat(16) {
            require(visited.add(current))
            ptrs[current]?.let { return@runCatching it.takeIf(String::isNotEmpty) }
            current = aliases[current] ?: return@runCatching null
        }
        null
    }.getOrNull()
}
