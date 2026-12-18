package io.github.wg2038.qinggallery.data.exif

import java.io.ByteArrayOutputStream

/**
 * Bare-bones CBOR subset: enough to read COSE_Sign1 headers and to re-encode the
 * signature structure. Zero dependencies, defensive against malformed input.
 */
internal sealed interface CborValue {
    data class UnsignedInt(val value: Long) : CborValue
    data class NegativeInt(val value: Long) : CborValue
    data class ByteString(val value: ByteArray) : CborValue {
        override fun equals(other: Any?): Boolean =
            other is ByteString && value.contentEquals(other.value)

        override fun hashCode(): Int = value.contentHashCode()
    }

    data class TextString(val value: String) : CborValue
    data class ArrayValue(val items: List<CborValue>) : CborValue
    data class MapValue(val entries: List<Pair<CborValue, CborValue>>) : CborValue {
        fun value(key: Long): CborValue? = entries.firstOrNull { entry ->
            (entry.first as? UnsignedInt)?.value == key ||
                (entry.first as? NegativeInt)?.value == key
        }?.second

        fun value(key: String): CborValue? = entries.firstOrNull { entry ->
            (entry.first as? TextString)?.value == key
        }?.second
    }

    data class TagValue(val tag: Long, val value: CborValue) : CborValue
    data object NullValue : CborValue
    data class BoolValue(val value: Boolean) : CborValue

    /** Strips nested CBOR tags iteratively (COSE_Sign1 arrives tagged with 18). */
    fun untagged(): CborValue {
        var current: CborValue = this
        while (current is TagValue) current = current.value
        return current
    }

    fun asBytes(): ByteArray? = (this as? ByteString)?.value

    fun asLong(): Long? = when (this) {
        is UnsignedInt -> value
        is NegativeInt -> value
        else -> null
    }
}

internal class CborDecoder(
    private val data: ByteArray,
    private var offset: Int = 0,
) {

    fun decode(): CborValue = decode(depth = 0)

    private fun decode(depth: Int): CborValue {
        if (depth > MAX_NESTING_DEPTH) throw CborFormatException("nesting depth exceeded")
        if (offset >= data.size) throw CborFormatException("truncated input")
        val initial = data[offset++].toInt() and 0xFF
        val major = initial ushr 5
        val additional = initial and 0x1F

        return when (major) {
            0 -> CborValue.UnsignedInt(readLength(additional))
            1 -> CborValue.NegativeInt(-1L - readLength(additional))
            2 -> CborValue.ByteString(readBytes(readBoundedLength(additional, MAX_BYTE_STRING_LENGTH, "byte string too large")))
            3 -> CborValue.TextString(
                String(
                    readBytes(readBoundedLength(additional, MAX_BYTE_STRING_LENGTH, "text string too large")),
                    Charsets.UTF_8,
                ),
            )
            4 -> {
                val count = readBoundedLength(additional, MAX_CONTAINER_ITEMS, "array too large")
                CborValue.ArrayValue(List(count) { decode(depth + 1) })
            }
            5 -> {
                val count = readBoundedLength(additional, MAX_CONTAINER_ITEMS, "map too large")
                CborValue.MapValue(List(count) { decode(depth + 1) to decode(depth + 1) })
            }
            6 -> CborValue.TagValue(readLength(additional), decode(depth + 1))
            7 -> when (additional) {
                20 -> CborValue.BoolValue(false)
                21 -> CborValue.BoolValue(true)
                22, 23 -> CborValue.NullValue
                else -> throw CborFormatException("unsupported simple value $additional")
            }
            else -> throw CborFormatException("unsupported major type $major")
        }
    }

    private fun readBoundedLength(additional: Int, max: Int, errorMessage: String): Int {
        val raw = readLength(additional)
        if (raw < 0L || raw > max.toLong()) throw CborFormatException(errorMessage)
        return raw.toInt()
    }

    private fun readLength(additional: Int): Long = when {
        additional < 24 -> additional.toLong()
        additional == 24 -> readByte().toLong()
        additional == 25 -> ((readByte().toLong() shl 8) or readByte().toLong())
        additional == 26 -> {
            var value = 0L
            repeat(4) { value = (value shl 8) or readByte().toLong() }
            value
        }
        additional == 27 -> {
            var value = 0L
            repeat(8) { value = (value shl 8) or readByte().toLong() }
            value
        }
        else -> throw CborFormatException("indefinite length not supported")
    }

    private fun readByte(): Int {
        if (offset >= data.size) throw CborFormatException("truncated input")
        return data[offset++].toInt() and 0xFF
    }

    private fun readBytes(length: Int): ByteArray {
        if (length < 0 || length > MAX_BYTE_STRING_LENGTH) {
            throw CborFormatException("byte string too large")
        }
        if (offset + length > data.size) throw CborFormatException("truncated input")
        val result = data.copyOfRange(offset, offset + length)
        offset += length
        return result
    }

    private companion object {
        const val MAX_NESTING_DEPTH = 64
        const val MAX_CONTAINER_ITEMS = 4096
        const val MAX_BYTE_STRING_LENGTH = 8 * 1024 * 1024
    }
}

internal class CborFormatException(message: String) : IllegalArgumentException(message)

internal object CborEncoder {

    /** COSE Sig_structure for a detached-payload signature, per RFC 9052 §4.4. */
    fun signatureStructure(protectedHeaders: ByteArray, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(protectedHeaders.size + payload.size + 32)
        out.write(0x84) // array(4)
        writeText(out, "Signature1")
        writeByteString(out, protectedHeaders)
        writeByteString(out, ByteArray(0))
        writeByteString(out, payload)
        return out.toByteArray()
    }

    private fun writeText(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeHeader(out, 0x60, bytes.size)
        out.write(bytes)
    }

    private fun writeByteString(out: ByteArrayOutputStream, value: ByteArray) {
        writeHeader(out, 0x40, value.size)
        out.write(value)
    }

    private fun writeHeader(out: ByteArrayOutputStream, major: Int, length: Int) {
        when {
            length < 24 -> out.write(major or length)
            length < 0x100 -> {
                out.write(major or 24)
                out.write(length)
            }
            length < 0x10000 -> {
                out.write(major or 25)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
            else -> {
                out.write(major or 26)
                out.write((length ushr 24) and 0xFF)
                out.write((length ushr 16) and 0xFF)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
        }
    }
}
