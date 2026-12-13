package com.noop.protocol

/** Which checksum guards the frame header for a given device family. */
enum class HeaderCRCKind {
    /** CRC8 (poly 0x07) over the two declared-length bytes — Whoop 4.0. */
    CRC8,

    /** CRC16-Modbus (poly 0xA001, init 0xFFFF, reflected) over the header prefix — Whoop 5.0. */
    CRC16_MODBUS,
}

/**
 * Which WHOOP hardware generation a connection / capture belongs to.
 *
 * This module is platform-pure: it never imports Android Bluetooth types, so the protocol code runs
 * on a plain JVM (and in tests). The GATT UUIDs live in the BLE layer.
 */
enum class DeviceFamily {
    /** Whoop 4.0 — 0x07 CRC8 header check. */
    WHOOP4,

    /** Whoop 5.0 / MG — CRC16-Modbus header check, "puffin" packet types. */
    WHOOP5;

    /** The header-CRC algorithm this family uses; the payload CRC32 is identical for both. */
    val headerCRCKind: HeaderCRCKind
        get() = when (this) {
            WHOOP4 -> HeaderCRCKind.CRC8
            WHOOP5 -> HeaderCRCKind.CRC16_MODBUS
        }

    /**
     * Static CLIENT_HELLO frame this family writes immediately after GATT discovery to start a
     * session, or `null` for families that do not use a fixed hello.
     *
     * The Whoop 5.0 hello is a fully-formed type-35 (COMMAND) frame with CRC16-Modbus header and
     * CRC32 payload trailer. Transcribed verbatim from the Goose reverse-engineering
     * (`GooseHello.clientHelloFrameHex` = "aa0108000001e67123019101363e5c8d").
     */
    val clientHello: ByteArray?
        get() = when (this) {
            WHOOP4 -> null
            WHOOP5 -> WHOOP5_CLIENT_HELLO.copyOf()
        }

    companion object {
        /** Whoop 5.0 CLIENT_HELLO bytes (16 bytes). Exposed as a named constant for test/debug use. */
        val WHOOP5_CLIENT_HELLO: ByteArray = byteArrayOf(
            0xAA.toByte(), 0x01, 0x08, 0x00, 0x00, 0x01, 0xE6.toByte(), 0x71,
            0x23, 0x01, 0x91.toByte(), 0x01, 0x36, 0x3E, 0x5C, 0x8D.toByte(),
        )
    }
}

/**
 * Whoop 5.0 "puffin" packet types mirror existing 4.0 types on the new transport. These map onto
 * the canonical base type names so they decode like their 4.0 counterparts instead of falling
 * through to an "unknown" label.
 */
object PuffinPacketType {
    /** Puffin command response — behaves like COMMAND_RESPONSE (type 36). */
    const val PUFFIN_COMMAND_RESPONSE: Int = 38

    /** Puffin metadata — behaves like METADATA (type 49). */
    const val PUFFIN_METADATA: Int = 56
}
