package io.github.mr3sepz.wristpad.backend

import android.system.Os
import android.system.OsConstants
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Ein virtuelles HID-Gerät über das Linux-Kernelmodul UHID (/dev/uhid).
 * Android behandelt es wie eine echte, per USB/Bluetooth angeschlossene
 * Maus oder Tastatur, also auch in Samsung DeX.
 *
 * Darf nur der Shell-Nutzer (adb/Shizuku) öffnen. Dasselbe Verfahren nutzt
 * scrcpy für "--mouse=uhid" und "--keyboard=uhid".
 *
 * Aufbau nach linux/uhid.h (gepackte Strukturen, Little Endian).
 */
class UhidDevice(name: String, private val reportDescriptor: ByteArray) : AutoCloseable {

    private companion object {
        const val UHID_DESTROY = 1
        const val UHID_CREATE2 = 11
        const val UHID_INPUT2 = 12
        const val BUS_VIRTUAL = 0x06
    }

    private val fd: FileDescriptor =
        Os.open("/dev/uhid", OsConstants.O_RDWR, 0)

    init {
        // struct uhid_create2_req: name[128] phys[64] uniq[64] rd_size u16 bus u16
        // vendor u32 product u32 version u32 country u32 rd_data[...]
        val buf = ByteBuffer.allocate(4 + 128 + 64 + 64 + 2 + 2 + 4 * 4 + reportDescriptor.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(UHID_CREATE2)
        val nameBytes = name.toByteArray(Charsets.US_ASCII).copyOf(127)
        buf.put(nameBytes.copyOf(128))
        buf.position(buf.position() + 64 + 64) // phys, uniq leer
        buf.putShort(reportDescriptor.size.toShort())
        buf.putShort(BUS_VIRTUAL.toShort())
        buf.putInt(0) // vendor
        buf.putInt(0) // product
        buf.putInt(0) // version
        buf.putInt(0) // country
        buf.put(reportDescriptor)
        writeFully(buf.array())
    }

    fun send(report: ByteArray) {
        val buf = ByteBuffer.allocate(4 + 2 + report.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(UHID_INPUT2)
        buf.putShort(report.size.toShort())
        buf.put(report)
        writeFully(buf.array())
    }

    override fun close() {
        try {
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(UHID_DESTROY)
            writeFully(buf.array())
        } catch (_: Exception) {
        }
        try {
            Os.close(fd)
        } catch (_: Exception) {
        }
    }

    private fun writeFully(bytes: ByteArray) {
        // UHID verarbeitet jedes write() als genau ein Ereignis.
        val n = Os.write(fd, bytes, 0, bytes.size)
        if (n != bytes.size) throw IllegalStateException("uhid: nur $n von ${bytes.size} Bytes geschrieben")
    }
}

object HidDescriptors {
    /** Relative Maus: 3 Tasten, X, Y, Rad. Report = [Tasten, dx, dy, Rad]. */
    val MOUSE = bytes(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01,       // Generic Desktop, Mouse, Collection(App)
        0x09, 0x01, 0xA1, 0x00,                   //   Pointer, Collection(Physical)
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03,       //     Buttons 1..3
        0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x03,       //     5 Bit Füllung
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, // X, Y, Wheel
        0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06, // relativ, -127..127
        0xC0, 0xC0,
    )

    /** Boot-Tastatur. Report = [Modifier, 0, Taste1..Taste6]. */
    val KEYBOARD = bytes(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95, 0x08, 0x81, 0x02,       // Modifier-Bits
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,       // reserviert
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00, // 6 Tasten
        0xC0,
    )

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}
