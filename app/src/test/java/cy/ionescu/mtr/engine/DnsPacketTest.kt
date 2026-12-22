// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.engine

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

/** Focused wire-format and hostile-packet tests for our original bounded PTR codec. */
class DnsPacketTest {
    private val question = "1.2.0.192.in-addr.arpa"

    private data class Record(
        val owner: ByteArray,
        val type: Int = 12,
        val clazz: Int = 1,
        val data: ByteArray,
        val declaredLength: Int = data.size,
    )

    private fun name(value: String): ByteArray {
        val out = ByteArrayOutputStream()
        if (value.isNotEmpty()) for (label in value.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        return out.toByteArray()
    }

    private fun pointer(offset: Int): ByteArray = byteArrayOf((0xc0 or (offset ushr 8)).toByte(), offset.toByte())

    private fun response(
        records: List<Record> = listOf(Record(pointer(12), data = name("router.example"))),
        wireQuestion: ByteArray = name(question),
        flags: Int = 0x8180,
        questionType: Int = 12,
        questionClass: Int = 1,
        questions: Int = 1,
        answerCount: Int = records.size,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val data = DataOutputStream(output)
        data.writeShort(0x1234)
        data.writeShort(flags)
        data.writeShort(questions)
        data.writeShort(answerCount)
        data.writeShort(0)
        data.writeShort(0)
        data.write(wireQuestion)
        data.writeShort(questionType)
        data.writeShort(questionClass)
        for (record in records) {
            data.write(record.owner)
            data.writeShort(record.type)
            data.writeShort(record.clazz)
            data.writeInt(60)
            data.writeShort(record.declaredLength)
            data.write(record.data)
        }
        return output.toByteArray()
    }

    @Test fun encodesOneRecursivePtrQuestionWithNoOtherRecords() {
        val packet = DnsPacket.ptrQuery(question)
        // Transaction ID may vary; every remaining header byte is specified.
        assertArrayEquals(byteArrayOf(1, 0, 0, 1, 0, 0, 0, 0, 0, 0), packet.copyOfRange(2, 12))
        assertArrayEquals(name(question) + byteArrayOf(0, 12, 0, 1), packet.copyOfRange(12, packet.size))
    }

    @Test fun encodesIpv6ReverseNamesAndOptionalRootDotWithoutExtraLabels() {
        val ipv6Question = "1." + "0.".repeat(31) + "ip6.arpa"
        val packet = DnsPacket.ptrQuery(ipv6Question)
        val absolute = DnsPacket.ptrQuery(ipv6Question + ".")
        assertArrayEquals(name(ipv6Question) + byteArrayOf(0, 12, 0, 1), packet.copyOfRange(12, packet.size))
        assertArrayEquals(packet.copyOfRange(2, packet.size), absolute.copyOfRange(2, absolute.size))
    }

    @Test fun rejectsInvalidQueryLabelsBeforeEncoding() {
        for (invalid in listOf(
            "", ".", ".in-addr.arpa", "1..in-addr.arpa", "1.in-addr.arpa..",
            "a".repeat(64) + ".arpa", "caf\u00e9.arpa", "space here.arpa",
            "line\nfeed.arpa", "nul\u0000.arpa", "delete\u007f.arpa", "escaped\\.arpa",
        )) {
            assertThrows("query $invalid", IllegalArgumentException::class.java) { DnsPacket.ptrQuery(invalid) }
        }
    }

    @Test fun queryNameLimitIncludesLabelLengthsAndTheRootTerminator() {
        val maximum = listOf("a".repeat(63), "b".repeat(63), "c".repeat(63), "d".repeat(61)).joinToString(".")
        val packet = DnsPacket.ptrQuery(maximum)
        assertEquals(12 + 255 + 4, packet.size)
        assertArrayEquals(name(maximum), packet.copyOfRange(12, 12 + 255))
        assertEquals(packet.size, DnsPacket.ptrQuery(maximum + ".").size)
        // The labels are individually legal, but their wire name is one byte too long.
        assertThrows(IllegalArgumentException::class.java) { DnsPacket.ptrQuery(maximum + "d") }
        assertThrows(IllegalArgumentException::class.java) { DnsPacket.ptrQuery(maximum + ".e") }
    }

    @Test fun readsOnlyTheMatchingPtrOwnerAndQuestion() {
        assertEquals("router.example", DnsPacket.ptrName(response(), question))
        assertEquals("router.example", DnsPacket.ptrName(response(), question.uppercase() + "."))
        assertNull(DnsPacket.ptrName(response(), "2.2.0.192.in-addr.arpa"))
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(name("another-owner.example"), data = name("spoofed.example")),
        )), question))
    }

    @Test fun followsAValidCnameChainButDoesNotReturnAnUnrelatedPtr() {
        val alias = "reverse.alias.example"
        val valid = response(records = listOf(
            Record(pointer(12), type = 5, data = name(alias)),
            Record(name(alias), data = name("host.example")),
            Record(name("unrelated.example"), data = name("wrong.example")),
        ))
        assertEquals("host.example", DnsPacket.ptrName(valid, question))
    }

    @Test fun supportsCompressedRdataPointingToAPrecedingName() {
        val firstOwner = 12 + name(question).size + 4
        val compressed = response(records = listOf(
            Record(name("router.example"), type = 1, data = byteArrayOf(192.toByte(), 0, 2, 1)),
            Record(pointer(12), data = pointer(firstOwner)),
        ))
        assertEquals("router.example", DnsPacket.ptrName(compressed, question))
    }

    @Test fun rejectsQuestionCompressionCyclesWithoutHanging() {
        assertNull(DnsPacket.ptrName(response(records = emptyList(), wireQuestion = pointer(12)), question))
    }

    @Test fun rejectsAnswerOwnerAndRdataCompressionCycles() {
        val answerStart = 12 + name(question).size + 4
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(answerStart), data = name("router.example")),
        )), question))
        val rdataStart = answerStart + 2 + 10
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = pointer(rdataStart)),
        )), question))
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = pointer(rdataStart + 2) + pointer(rdataStart)),
        )), question))
    }

    @Test fun rejectsCnameCyclesEvenWithoutWireCompression() {
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), type = 5, data = name("alias.example")),
            Record(name("alias.example"), type = 5, data = name(question)),
        )), question))
    }

    @Test fun everyTruncatedPrefixIsRejected() {
        val complete = response()
        for (length in complete.indices) {
            assertNull("prefix length $length", DnsPacket.ptrName(complete.copyOf(length), question))
        }
    }

    @Test fun rejectsOutOfBoundsPointersAndOversizedRecordLengths() {
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = pointer(0x3fff)),
        )), question))
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = name("router.example"), declaredLength = 65535),
        )), question))
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = name("router.example"), declaredLength = 1),
        )), question))
    }

    @Test fun requiresAnOrdinaryCompleteSuccessfulDnsResponse() {
        for (flags in listOf(0x0180, 0x8380, 0x8183, 0xa980)) {
            assertNull("flags ${flags.toString(16)}", DnsPacket.ptrName(response(flags = flags), question))
        }
    }

    @Test fun ptrAndCnameRdataCannotContainUnparsedTrailingBytes() {
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), data = name("router.example") + byteArrayOf(0x7f)),
        )), question))
        assertNull(DnsPacket.ptrName(response(records = listOf(
            Record(pointer(12), type = 5, data = name("alias.example") + byteArrayOf(0x7f)),
            Record(name("alias.example"), data = name("router.example")),
        )), question))
    }

    @Test fun rejectsWrongQuestionClassOrTypeAndUnexpectedQuestionCounts() {
        assertNull(DnsPacket.ptrName(response(questionType = 1), question))
        assertNull(DnsPacket.ptrName(response(questionClass = 3), question))
        assertNull(DnsPacket.ptrName(response(questions = 0), question))
        assertNull(DnsPacket.ptrName(response(questions = 2), question))
        assertNull(DnsPacket.ptrName(response(answerCount = 257), question))
    }

    @Test fun rejectsControlBytesAndAmbiguousLabelCharacters() {
        for (data in listOf(
            name("router\u001b.example"),
            byteArrayOf(3) + "a.b".toByteArray() + byteArrayOf(0),
            byteArrayOf(3) + "a\\b".toByteArray() + byteArrayOf(0),
            byteArrayOf(0x40, 0),
        )) {
            assertNull(DnsPacket.ptrName(response(records = listOf(Record(pointer(12), data = data))), question))
        }
    }

    @Test fun acceptsMaximumLengthNameButRejectsALongerName() {
        val maximum = listOf("a".repeat(63), "b".repeat(63), "c".repeat(63), "d".repeat(61)).joinToString(".")
        assertEquals(maximum, DnsPacket.ptrName(response(records = listOf(Record(pointer(12), data = name(maximum)))), question))
        assertNull(DnsPacket.ptrName(response(records = listOf(Record(pointer(12), data = name(maximum + "d")))), question))
    }
}
