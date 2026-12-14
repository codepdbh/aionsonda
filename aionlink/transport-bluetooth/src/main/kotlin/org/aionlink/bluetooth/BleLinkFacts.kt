package org.aionlink.bluetooth

enum class ClientInfoFailure {
    WRITE_UNCONFIRMED, REMOTE_CLOSED_AFTER_WRITE, LINK_LOST_AFTER_WRITE, SERVER_INFO_TIMEOUT
}

/**
 * Plain-language facts about a BLE link for the diagnostic and the owner. Pure functions so they can be tested
 * without Android; no names, addresses or payloads.
 */
object BleLinkFacts {
    private const val REMOTE_USER_TERMINATED = 0x13

    fun clientInfoDisconnect(status: Int, writeConfirmed: Boolean) = when {
        !writeConfirmed -> ClientInfoFailure.WRITE_UNCONFIRMED
        status == REMOTE_USER_TERMINATED -> ClientInfoFailure.REMOTE_CLOSED_AFTER_WRITE
        else -> ClientInfoFailure.LINK_LOST_AFTER_WRITE
    }

    /** Known factory ICCOA/CarLink clients built into some phones. A second client may keep the car's link busy. */
    val OEM_CARLINK = listOf("com.miui.carlink", "com.samsung.android.carlink", "com.heytap.opluscarlink")

    /** Android's BluetoothDevice.type: 1 classic, 2 LE, 3 dual. */
    fun deviceType(type: Int) = when (type) {
        1 -> "clásico"
        2 -> "solo LE"
        3 -> "dual (también Bluetooth clásico del coche)"
        else -> "tipo desconocido"
    }

    /** Bluetooth HCI/GATT disconnect reasons seen by onConnectionStateChange, in the owner's words. */
    fun disconnectReason(status: Int): String = when (status) {
        0 -> "cierre normal"
        5 -> "autenticación fallida (0x05)"
        6 -> "el coche no reconoce la clave del vínculo guardado (0x06)"
        8 -> "el coche dejó de responder: tiempo de supervisión agotado (0x08)"
        REMOTE_USER_TERMINATED -> "el coche cerró la conexión (0x13)"
        22 -> "el teléfono cerró la conexión (0x16)"
        34 -> "el coche no respondió a un procedimiento del enlace, a menudo el cifrado (0x22)"
        61 -> "fallo de cifrado: las claves del vínculo no coinciden (0x3D)"
        62 -> "no se pudo establecer la conexión (0x3E)"
        133 -> "error genérico de Android (133)"
        else -> "código $status"
    }

    /** Disconnect reasons that point at the stored pairing (bond) not matching the car's. */
    fun bondMismatch(status: Int) = status in setOf(5, 6, 34, 61)

    /** Services discovered this fast never left the phone: Android served its cached copy of the car's table. */
    fun fromCache(discoveryMs: Long) = discoveryMs < 40

    /** Short local key for one car (hash of its Bluetooth address): settings per car without storing the address. */
    fun carKey(address: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(("aionsonda:" + address.uppercase()).toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    const val FORGET_CAR_ADVICE = "Prueba esto: en Ajustes > Bluetooth del teléfono, olvida/desvincula el coche y vuelve a " +
        "pulsar «Buscar mi coche». Si Android muestra una ventana de emparejamiento, escribe el código que muestra el coche. " +
        "Después puedes volver a vincular el coche para llamadas"

    fun oemAdvice(installed: List<String>) = if (installed.isEmpty()) "" else
        ". Este teléfono trae su propio cliente CarLink (${installed.joinToString()}); si el coche se conecta a él, " +
            "cierra o desactiva esa función antes de usar AionSonda"
}
