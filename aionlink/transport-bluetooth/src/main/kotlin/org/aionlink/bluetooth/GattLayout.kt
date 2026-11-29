package org.aionlink.bluetooth

import org.aionlink.iccoa.AdvertisementEvidence

/** Pure formatter for a receiver's GATT layout, so a new vehicle's diagnostics show what it offers. No values. */
object GattLayout {
    private const val FAMILY = "2abcc850-9935-4f8a-ba84-123456789"

    /** [services]: service UUID to its characteristics (UUID, Android property bits). */
    fun summary(services: List<Pair<String, List<Pair<String, Int>>>>): String {
        val union = services.any { it.first.equals(AdvertisementEvidence.GATT_SERVICE, true) }
        val known = services.flatMap { (service, chars) -> chars.map { Triple(service, it.first, it.second) } }
            .filter { it.second.lowercase().startsWith(FAMILY) }
            .joinToString(", ") { (service, uuid, props) ->
                val where = if (service.equals(AdvertisementEvidence.GATT_SERVICE, true)) "" else "@" + short(service)
                "${short(uuid)}$where=${properties(props)}"
            }.ifEmpty { "ninguna" }
        val all = services.joinToString(",") { short(it.first) }
        return "servicio UnionShare=${if (union) "sí" else "no"}; servicios=${services.size} [$all]; características=$known"
    }

    /** Last block of a UnionShare UUID (…101), or the 16-bit part of a SIG base UUID (0x1800). */
    fun short(uuid: String): String {
        val u = uuid.lowercase()
        return when {
            u.startsWith(FAMILY) -> "…" + u.removePrefix(FAMILY)
            u.startsWith("0000") && u.endsWith("-0000-1000-8000-00805f9b34fb") -> "0x" + u.substring(4, 8)
            else -> u
        }
    }

    /** Android BluetoothGattCharacteristic property bits that matter for the bootstrap. */
    fun properties(bits: Int): String = listOfNotNull(
        "READ".takeIf { bits and 0x02 != 0 }, "WRITE_NR".takeIf { bits and 0x04 != 0 }, "WRITE".takeIf { bits and 0x08 != 0 },
        "NOTIFY".takeIf { bits and 0x10 != 0 }, "INDICATE".takeIf { bits and 0x20 != 0 }
    ).joinToString("|").ifEmpty { "ninguna" }
}
