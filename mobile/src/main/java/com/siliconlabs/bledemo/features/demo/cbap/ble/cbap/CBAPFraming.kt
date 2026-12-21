package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

/**
 * CBAP+ fragment framing. Every value starts with a one-byte flag:
 * 0x01 when more fragments follow, 0x00 on the last fragment.
 * Each fragment carries at least one payload byte.
 */
object CBAPFraming {
    const val CERTIFICATE_MAX_SIZE = 700
    const val SESSION_LENGTH = 129
    const val PAIRING_PARAMETERS_LENGTH = 21

    /** Payload bytes that fit in one ATT value (MTU − 1 flag − 3 ATT header). */
    fun payloadLimit(attMtu: Int): Int = (attMtu - 4).coerceAtLeast(1)

    /** Largest ATT value this MTU accepts. A longer write becomes a prepared write. */
    fun attValueLimit(attMtu: Int): Int = (attMtu - 3).coerceAtLeast(2)

    fun frame(
        payload: ByteArray,
        payloadLimit: Int,
    ): List<ByteArray> {
        require(payloadLimit >= 1)
        if (payload.isEmpty()) return emptyList()
        val frames = ArrayList<ByteArray>((payload.size + payloadLimit - 1) / payloadLimit)
        var offset = 0
        while (offset < payload.size) {
            val take = minOf(payloadLimit, payload.size - offset)
            val last = offset + take >= payload.size
            val fragment = ByteArray(take + 1)
            fragment[0] = if (last) 0 else 1
            System.arraycopy(payload, offset, fragment, 1, take)
            frames.add(fragment)
            offset += take
        }
        return frames
    }

    class Assembler(
        private val maxSize: Int,
    ) {
        private var buffer = ByteArray(0)

        fun reset() {
            buffer.fill(0)
            buffer = ByteArray(0)
        }

        fun accept(fragment: ByteArray): AssembleResult {
            if (fragment.size < 2) {
                return AssembleResult.Invalid(
                    "fragment is ${fragment.size} B; need a flag and at least 1 payload byte",
                )
            }
            val flag = fragment[0].toInt() and 0xFF
            if (flag != 0 && flag != 1) {
                return AssembleResult.Invalid("continuation flag $flag")
            }
            val payloadLength = fragment.size - 1
            if (buffer.size + payloadLength > maxSize) {
                return AssembleResult.Invalid("value exceeds $maxSize B")
            }
            val combined = ByteArray(buffer.size + payloadLength)
            System.arraycopy(buffer, 0, combined, 0, buffer.size)
            System.arraycopy(fragment, 1, combined, buffer.size, payloadLength)
            buffer.fill(0)
            buffer = combined
            return if (flag == 0) {
                val done = buffer
                buffer = ByteArray(0)
                AssembleResult.Complete(done)
            } else {
                AssembleResult.NeedMore(buffer.size)
            }
        }
    }
}

sealed class AssembleResult {
    data class NeedMore(
        val assembled: Int,
    ) : AssembleResult()

    data class Complete(
        val value: ByteArray,
    ) : AssembleResult()

    data class Invalid(
        val reason: String,
    ) : AssembleResult()
}
