package org.aionlink.bluetooth

/**
 * The car's ICCOA advertisement (service data under 0x0001), as built by the UCar receiver code observed statically
 * in MiAuto 0.1.1 (com/share/connect/ble/BleAdvertisementBuilder): version (2) + serial (1) + car id (6) + model id (4)
 * + vendor data (2) + RSSI threshold (1), plus 2 bytes (CRC16 of the expected phone's Bluetooth address hash) only when
 * the car waits for one specific phone ("directed" reconnection). In that mode the same receiver code cancels the
 * connection of any other phone right after its ClientInfo. Only non-identifying fields are kept: never the car id,
 * model id, vendor data or the CRC.
 */
data class CarAdvertisement(val protocol: String, val rssiThreshold: Int, val directed: Boolean) {
    fun summary() = "protocolo $protocol; umbral RSSI=$rssiThreshold dBm; reconexión dirigida a otro teléfono=${if (directed) "sí" else "no"}"

    companion object {
        const val SERVICE_DATA_UUID = "00000001-0000-1000-8000-00805f9b34fb"
        private const val BASE = 16

        fun parse(data: ByteArray?): CarAdvertisement? {
            if (data == null || (data.size != BASE && data.size != BASE + 2)) return null
            return CarAdvertisement("${data[0].toInt() and 0xff}.${data[1].toInt() and 0xff}", data[15].toInt(), data.size == BASE + 2)
        }
    }
}
