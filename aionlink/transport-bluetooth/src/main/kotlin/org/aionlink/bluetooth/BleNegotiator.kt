package org.aionlink.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aionlink.iccoa.*
import java.util.UUID

enum class BootstrapStage { IDLE, CONNECTING, MTU, SERVICES, SUBSCRIBING, WRITING, WAITING_SERVER, READING_SERVER, SERVER_RECEIVED, ERROR, CANCELLED }
data class BootstrapStatus(val stage: BootstrapStage = BootstrapStage.IDLE, val mtu: Int = 23,
                           val bytesSent: Int = 0, val bytesReceived: Int = 0, val message: String = "Sin intercambio",
                           val mode: String = "NONE", val writeConfirmed: Boolean = false) {
    val busy get() = stage in setOf(BootstrapStage.CONNECTING, BootstrapStage.MTU, BootstrapStage.SERVICES,
        BootstrapStage.SUBSCRIBING, BootstrapStage.WRITING, BootstrapStage.WAITING_SERVER, BootstrapStage.READING_SERVER)
}

/** One bounded, user-authorized normal bootstrap. No OEM code, auth credentials or raw logging. */
@SuppressLint("MissingPermission")
class BleNegotiator(context: Context) {
    private val context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val mutable = MutableStateFlow(BootstrapStatus())
    val state = mutable.asStateFlow()
    private var generation = 0
    private var active: BluetoothGatt? = null
    private var payload: ByteArray? = null
    private var output: ((ServerInfo) -> Unit)? = null
    private var client: BluetoothGattCharacteristic? = null
    private var server: BluetoothGattCharacteristic? = null
    private val delivery = BootstrapDelivery()
    private var timeout: Runnable? = null
    private val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb") // Bluetooth SIG CCCD
    private companion object {
        const val CCCD_WAIT_MS = 4000L
        const val WRITE_WAIT_MS = 6000L
        /** Time to read the car's code and type it into Android's pairing window. */
        const val PAIRING_WAIT_MS = 90_000L
    }
    /** Listens for Android's Bluetooth pairing of the receiver while an exchange runs; null when idle. */
    private var pairingReceiver: android.content.BroadcastReceiver? = null
    @Volatile private var pairing = false
    private val manager = context.getSystemService(BluetoothManager::class.java)
    /** Start of the current GATT step, for timings in the diagnostic. */
    private var stepAt = 0L
    /** Bonded when this link was opened: a silent car then usually means the stored pairing doesn't match. */
    private var bondedAtStart = false
    /** When the subscription written after ClientInfo was sent, for its timing in the diagnostic. */
    private var lateCccdAt = 0L

    /** The car accepted Android's pairing during this attempt: forgetting it again would only loop. */
    private var pairedThisRun = false

    fun start(device: BluetoothDevice, info: ClientInfo, onServer: (ServerInfo) -> Unit) {
        pairedThisRun = false
        // Always read the car's GATT table from the car. Seen on an AION UT: Android's saved copy was stale (the car
        // reported 4 services one time and 3 the next), the subscription went to the wrong place and the car stayed
        // silent; with the table read again, the same car confirmed ClientInfo at once.
        startInternal(device, info, onServer, fresh = true)
    }

    /** What to tell the owner when a bonded car stays silent. */
    private fun bondedAdvice(): String = if (pairedThisRun)
        ". El coche aceptó el emparejamiento pero no respondió después; no hace falta olvidarlo otra vez. Exporta este diagnóstico"
        else ". ${BleLinkFacts.FORGET_CAR_ADVICE}"
    /** A public read of the characteristic observed as READ, without an invented ClientInfo MAC.
     * The receiver may return empty/not-ready. This does not perform or bypass authentication.
     */
    fun readAvailableServerInfo(device: BluetoothDevice, onServer: (ServerInfo) -> Unit) {
        startInternal(device, null, onServer)
    }
    /**
     * [localSubscribeOnly]: Samsung's client (BluetoothLeService p0) only enables notifications locally and never writes
     * the CCCD. AionLink writes it first, as on the i60; a receiver that does not answer that write within
     * [CCCD_WAIT_MS] (seen on an AION UT) or rejects it is retried once on a new link the Samsung way.
     */
    private fun startInternal(device: BluetoothDevice, info: ClientInfo?, onServer: (ServerInfo) -> Unit,
                              localSubscribeOnly: Boolean = false, fresh: Boolean = false) {
        check(Looper.myLooper() == Looper.getMainLooper())
        cleanup()
        val ticket = generation
        payload = info?.encode(); output = onServer
        val bond = when (device.bondState) { BluetoothDevice.BOND_BONDED -> "vinculado"; BluetoothDevice.BOND_BONDING -> "vinculando"; else -> "sin vincular" }
        bondedAtStart = device.bondState == BluetoothDevice.BOND_BONDED
        mutable.value = BootstrapStatus(BootstrapStage.CONNECTING, message = "Abriendo enlace BLE; Bluetooth LE $bond; ${linkFacts(device)}",
            mode = when {
                info == null -> "READ_ONLY_NO_PIN"
                info.usesAnonymizedMetadata -> "CLIENT_INFO_PLATFORM_ANONYMIZED_EXPERIMENT"
                else -> "NORMAL_CLIENT_INFO"
            })
        listenForPairing(device, ticket) { onBonded ->
            // Bonded while an operation was stalled: give Android 3 s to resume it on the encrypted link. Seen on an
            // AION UT: it does not, and restarting on that same link stalls again, so start on a brand-new one.
            if (onBonded) handler.postDelayed({
                if (ticket == generation && mutable.value.stage in setOf(BootstrapStage.SUBSCRIBING, BootstrapStage.WRITING))
                    restartFresh(device, info, onServer, localSubscribeOnly, "Emparejado; reconectando en un enlace nuevo y cifrado")
            }, 3000)
        }
        fun dispatch(gatt: BluetoothGatt, block: () -> Unit) { handler.post {
            if (generation == ticket && active === gatt) try { block() }
            catch (_: SecurityException) { fail("Permisos Bluetooth revocados") }
            catch (_: IllegalArgumentException) { fail("Parámetros BLE no admitidos; datos omitidos") }
            catch (_: IllegalStateException) { fail("Bluetooth no disponible") }
        } }
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = dispatch(gatt) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    val stalled = bondedAtStart && mutable.value.stage in setOf(BootstrapStage.SUBSCRIBING, BootstrapStage.WRITING)
                    val advice = when {
                        BleLinkFacts.bondMismatch(status) || stalled -> "${bondedAdvice()}${BleLinkFacts.oemAdvice(oemInstalled())}"
                        // The car got ClientInfo and hung up before any reply: it refused something in it.
                        mutable.value.writeConfirmed && mutable.value.stage == BootstrapStage.WAITING_SERVER ->
                            ". El coche recibió ClientInfo y cerró sin responder. Revisa que el código escrito sea el que muestra el coche en ese momento"
                        else -> ""
                    }
                    fail("Enlace BLE cerrado tras ${elapsed()} ms en ${mutable.value.stage}: ${BleLinkFacts.disconnectReason(status)}; estado Android=$newState; escritura confirmada=${mutable.value.writeConfirmed}$advice")
                }
                else if (newState == BluetoothProfile.STATE_CONNECTED && mutable.value.stage == BootstrapStage.CONNECTING) {
                    stepAt = SystemClock.elapsedRealtime()
                    update(BootstrapStage.MTU, "Negociando tamaño GATT")
                    if (!gatt.requestMtu(512)) discover(gatt, fresh)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) fail("El receptor cerró BLE durante el intercambio")
            }
            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = dispatch(gatt) {
                if (mutable.value.stage == BootstrapStage.MTU) {
                    if (status == BluetoothGatt.GATT_SUCCESS) mutable.value = mutable.value.copy(mtu = mtu)
                    update(BootstrapStage.MTU, "MTU $mtu en ${elapsed()} ms (estado $status)")
                    discover(gatt, fresh)
                }
            }
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = dispatch(gatt) {
                if (mutable.value.stage != BootstrapStage.SERVICES) return@dispatch
                if (status != BluetoothGatt.GATT_SUCCESS) { fail("Descubrimiento GATT falló ($status)"); return@dispatch }
                val took = elapsed()
                val source = if (BleLinkFacts.fromCache(took)) "copia guardada de Android" else "leídos del coche"
                update(BootstrapStage.SERVICES, "Servicios en $took ms ($source); ${gatt.services.size} servicios")
                // Samsung (BluetoothLeService p0/s0) looks the characteristics up in every discovered service.
                client = findCharacteristic(gatt, AdvertisementEvidence.CLIENT_INFO)
                server = findCharacteristic(gatt, AdvertisementEvidence.SERVER_INFO)
                val tx = client; val rx = server
                if (info == null) {
                    if (rx == null || rx.properties and BluetoothGattCharacteristic.PROPERTY_READ == 0) {
                        fail("ServerInfo no permite lectura; hace falta ClientInfo con datos P2P locales reales"); return@dispatch
                    }
                    update(BootstrapStage.READING_SERVER, "Consultando ServerInfo legible; no se envía ClientInfo ni PIN")
                    timeout?.let(handler::removeCallbacks)
                    timeout = Runnable {
                        if (ticket == generation) fail("ServerInfo no respondió a la lectura en 15 segundos. No se envió ClientInfo ni PIN")
                    }.also { handler.postDelayed(it, 15000) }
                    if (!gatt.readCharacteristic(rx)) fail("Android no inició lectura ServerInfo")
                    return@dispatch
                }
                // Samsung subscribes and writes without checking properties; only presence is required here, and the
                // write type and subscription follow what the receiver declares (other models may differ from the i60).
                if (tx == null || rx == null) {
                    fail("Faltan características UnionShare (${gattSummary(gatt)})"); return@dispatch
                }
                if (!canWrite(tx) || !canNotify(rx)) update(BootstrapStage.SERVICES,
                    "Propiedades distintas al i60; se intenta como Samsung (${gattSummary(gatt)})")
                if ((payload?.size ?: 0) > minOf(512, mutable.value.mtu - 3)) {
                    fail("MTU insuficiente para ClientInfo; no se fragmenta sin protocolo verificado"); return@dispatch
                }
                update(BootstrapStage.SUBSCRIBING, "Preparando respuesta ServerInfo")
                if (!gatt.setCharacteristicNotification(rx, true)) { fail("No se habilitó notificación local"); return@dispatch }
                val descriptor = rx.getDescriptor(cccd)
                // Indication-only receivers need the indication value; otherwise notifications as observed on the i60.
                val enable = if (rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0 &&
                    rx.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                if (descriptor == null || localSubscribeOnly) write(gatt) // OEM inspected client also enables local notifications only.
                else {
                    handler.postDelayed({
                        if (ticket != generation || mutable.value.stage != BootstrapStage.SUBSCRIBING || pairing) return@postDelayed
                        // A silent receiver may be waiting for Bluetooth pairing: ask for it first, and only if that
                        // starts nothing fall back to the Samsung-style link without the subscription write.
                        if (requestPairing(device)) handler.postDelayed({
                            if (ticket == generation && mutable.value.stage == BootstrapStage.SUBSCRIBING && !pairing)
                                retryWithoutCccd(device, info, onServer, "el receptor no respondió a la suscripción ni pidió emparejar")
                        }, 8000)
                        else retryWithoutCccd(device, info, onServer, "el receptor no respondió a la suscripción en ${CCCD_WAIT_MS / 1000} s")
                    }, CCCD_WAIT_MS)
                    val ok = if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS
                    else { @Suppress("DEPRECATION")
                        descriptor.value = enable
                        @Suppress("DEPRECATION") gatt.writeDescriptor(descriptor)
                    }
                    if (!ok) fail("Android rechazó la solicitud de suscripción")
                }
            }
            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = dispatch(gatt) {
                if (mutable.value.stage == BootstrapStage.SUBSCRIBING && descriptor.uuid == cccd) {
                    if (status == BluetoothGatt.GATT_SUCCESS) write(gatt)
                    else if (!localSubscribeOnly && info != null) retryWithoutCccd(device, info, onServer, "suscripción rechazada ($status)")
                    else fail("Suscripción GATT falló ($status)")
                } else if (mutable.value.stage == BootstrapStage.WAITING_SERVER && descriptor.uuid == cccd) {
                    val took = SystemClock.elapsedRealtime() - lateCccdAt
                    update(BootstrapStage.WAITING_SERVER, if (status == BluetoothGatt.GATT_SUCCESS)
                        "Suscripción después de ClientInfo aceptada en $took ms; esperando ServerInfo"
                        else "Suscripción después de ClientInfo rechazada ($status) en $took ms; esperando ServerInfo")
                }
            }
            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = dispatch(gatt) {
                if (mutable.value.stage != BootstrapStage.WRITING || characteristic.uuid != client?.uuid) return@dispatch
                if (status != BluetoothGatt.GATT_SUCCESS) { fail("ClientInfo no fue confirmado ($status)"); return@dispatch }
                mutable.value = mutable.value.copy(writeConfirmed = true)
                payload?.fill(0); payload = null
                update(BootstrapStage.WAITING_SERVER, "ClientInfo confirmado; esperando respuesta del receptor")
                delivery.acknowledge()?.let { accept(it); return@dispatch }
                // Seen on an AION UT: it never answers the subscription before ClientInfo, and without one it closes
                // ~220 ms after ClientInfo. Same standard subscription, written right after ClientInfo instead.
                val rx = server
                val descriptor = rx?.getDescriptor(cccd)
                if (localSubscribeOnly && rx != null && descriptor != null) {
                    lateCccdAt = SystemClock.elapsedRealtime()
                    val enable = if (rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0 &&
                        rx.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    val ok = if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS
                        else { @Suppress("DEPRECATION")
                            descriptor.value = enable
                            @Suppress("DEPRECATION") gatt.writeDescriptor(descriptor)
                        }
                    update(BootstrapStage.WAITING_SERVER, if (ok) "ClientInfo confirmado; suscribiendo después de ClientInfo"
                        else "ClientInfo confirmado; Android no aceptó la suscripción posterior")
                }
            }
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                receive(gatt, characteristic, value)
            }
            override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                readResult(gatt, characteristic, value, status)
            }
            @Deprecated("Legacy Android callback")
            override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION")
                    readResult(gatt, characteristic, characteristic.value ?: byteArrayOf(), status)
                }
            }
            private fun readResult(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (characteristic.uuid != UUID.fromString(AdvertisementEvidence.SERVER_INFO)) return
                if (value.size > 4096) { dispatch(gatt) { fail("ServerInfo excede el límite") }; return }
                val copy = value.copyOf()
                handler.post {
                    try {
                        if (ticket != generation || active !== gatt || mutable.value.stage != BootstrapStage.READING_SERVER) return@post
                        if (status != BluetoothGatt.GATT_SUCCESS) { fail("Lectura ServerInfo rechazada ($status); no se intenta eludirla"); return@post }
                        mutable.value = mutable.value.copy(bytesReceived = copy.size)
                        val parsed = try { ServerInfo.parseForNetwork(copy) } catch (error: IllegalArgumentException) {
                            val reason = (error as? ServerInfoException)?.fault?.name ?: "UNKNOWN"
                            fail("ServerInfo no v\u00e1lido en READ ($reason); no se envi\u00f3 ClientInfo ni PIN. Contenido omitido")
                            return@post
                        }
                        accept(parsed)
                    } finally { copy.fill(0) }
                }
            }
            @Deprecated("Legacy Android callback")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION")
                    receive(gatt, characteristic, characteristic.value ?: byteArrayOf())
                }
            }
            private fun receive(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                if (characteristic.uuid != UUID.fromString(AdvertisementEvidence.SERVER_INFO)) return
                if (value.size > 4096) { dispatch(gatt) { fail("ServerInfo excede el límite") }; return }
                val copy = value.copyOf()
                handler.post {
                    try {
                        if (generation != ticket || active !== gatt || mutable.value.stage !in setOf(BootstrapStage.WRITING, BootstrapStage.WAITING_SERVER)) return@post
                        mutable.value = mutable.value.copy(bytesReceived = copy.size)
                        val parsed = try { ServerInfo.parseForNetwork(copy) } catch (error: IllegalArgumentException) {
                            val reason = (error as? ServerInfoException)?.fault?.name ?: "UNKNOWN"
                            fail("ServerInfo rechazado por nuestro parser ($reason); contenido omitido"); return@post
                        }
                        delivery.response(parsed)?.let { accept(it) }
                    } finally { copy.fill(0) }
                }
            }
        }
        // The last try waits past Bluetooth's own 30 s request timeout, so the car's real disconnect reason is recorded.
        val limit = if (localSubscribeOnly) 42_000L else 30_000L
        timeout = Runnable {
            if (ticket != generation) return@Runnable
            val advice = if (bondedAtStart) ". El coche nunca respondió en un enlace vinculado${bondedAdvice()}" else ""
            fail("Intercambio BLE agotó ${limit / 1000} segundos en ${mutable.value.stage}; no prueba rechazo de autenticación$advice${BleLinkFacts.oemAdvice(oemInstalled())}")
        }.also { handler.postDelayed(it, limit) }
        try {
            active = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (active == null) fail("Android no creó el enlace BLE")
        } catch (_: SecurityException) { fail("Permisos Bluetooth pendientes") }
        catch (_: IllegalArgumentException) { fail("Dispositivo BLE no válido") }
        catch (_: IllegalStateException) { fail("Bluetooth no disponible") }
    }
    private fun discover(gatt: BluetoothGatt, fresh: Boolean) {
        // On a retry, drop Android's saved copy of the car's GATT table so it is read from the car again: that also
        // shows whether the car answers requests at all. refresh() is not public API; skipped quietly if unavailable.
        val refreshed = fresh && try { gatt.javaClass.getMethod("refresh").invoke(gatt) == true } catch (_: Exception) { false }
        stepAt = SystemClock.elapsedRealtime()
        val note = when { !fresh -> ""; refreshed -> "; copia guardada borrada"; else -> "; no se pudo borrar la copia guardada" }
        update(BootstrapStage.SERVICES, "Buscando características UnionShare$note")
        if (!gatt.discoverServices()) fail("No se inició descubrimiento GATT")
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - stepAt

    /** True while any app or the system still holds a BLE link to the car. */
    private fun linkOpen(device: BluetoothDevice) = try {
        manager?.getConnectionState(device, BluetoothProfile.GATT) == BluetoothProfile.STATE_CONNECTED
    } catch (_: RuntimeException) { false }

    private fun oemInstalled() = BleLinkFacts.OEM_CARLINK.filter {
        try { context.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false }
    }

    /** Facts for the diagnostic only: device type, a link already open by someone else, factory CarLink clients. */
    private fun linkFacts(device: BluetoothDevice): String {
        val type = try { BleLinkFacts.deviceType(device.type) } catch (_: SecurityException) { "tipo desconocido" }
        val open = if (linkOpen(device)) "; ya había un enlace BLE abierto con el coche (otra app o el sistema)" else ""
        val oem = oemInstalled().let { if (it.isEmpty()) "" else "; cliente CarLink de fábrica instalado: ${it.joinToString()}" }
        return "dispositivo $type$open$oem"
    }
    private fun write(gatt: BluetoothGatt) {
        val tx = client ?: return fail("ClientInfo no disponible")
        val bytes = payload ?: return fail("Mensaje inicial no disponible")
        update(BootstrapStage.WRITING, "Enviando ClientInfo propio")
        mutable.value = mutable.value.copy(bytesSent = bytes.size)
        val type = if (tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 &&
            tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ticket = generation
        handler.postDelayed({
            if (ticket == generation && mutable.value.stage == BootstrapStage.WRITING && !mutable.value.writeConfirmed && !pairing)
                requestPairing(gatt.device)
        }, WRITE_WAIT_MS)
        val ok = if (Build.VERSION.SDK_INT >= 33) gatt.writeCharacteristic(tx, bytes, type) == BluetoothStatusCodes.SUCCESS
        else { @Suppress("DEPRECATION")
            tx.writeType = type
            @Suppress("DEPRECATION")
            tx.value = bytes
            @Suppress("DEPRECATION") gatt.writeCharacteristic(tx)
        }
        if (!ok) fail("Android no aceptó la escritura ClientInfo")
    }
    /**
     * Android's own pairing of the receiver (bonding). Some receivers (seen on an AION UT) only answer GATT writes on an
     * encrypted link and show a 6-digit code to type into Android's pairing window. Returns false if already bonded.
     */
    private fun requestPairing(device: BluetoothDevice): Boolean {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return false
        if (device.bondState == BluetoothDevice.BOND_BONDING) return true
        update(mutable.value.stage, "El coche no responde; pidiendo emparejamiento Bluetooth. Si Android muestra una ventana, escribe el código de 6 dígitos que se ve en el coche")
        return try { device.createBond() } catch (_: SecurityException) { false }
    }

    private fun listenForPairing(device: BluetoothDevice, ticket: Int, onBonded: (Boolean) -> Unit) {
        stopListeningForPairing()
        pairing = device.bondState == BluetoothDevice.BOND_BONDING
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                @Suppress("DEPRECATION")
                val target = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (target.address != device.address || ticket != generation) return
                when (intent.action) {
                    BluetoothDevice.ACTION_PAIRING_REQUEST -> startPairingWait()
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                        BluetoothDevice.BOND_BONDING -> startPairingWait()
                        BluetoothDevice.BOND_BONDED -> {
                            pairing = false
                            pairedThisRun = true
                            update(mutable.value.stage, "Emparejado con el coche; continuando el intercambio")
                            onBonded(true)
                        }
                        BluetoothDevice.BOND_NONE -> if (pairing) fail("Emparejamiento Bluetooth cancelado o código incorrecto. Vuelve a intentar con el código que muestra ahora el coche")
                    }
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_EXPORTED)
            else context.registerReceiver(receiver, filter)
            pairingReceiver = receiver
        } catch (_: RuntimeException) { }
    }

    /** The receiver asked for pairing: keep the link and give the owner time to type the code. */
    private fun startPairingWait() {
        if (pairing) return
        pairing = true
        update(mutable.value.stage, "El coche pide emparejar: escribe en la ventana de Android el código de 6 dígitos que muestra el coche")
        val ticket = generation
        timeout?.let(handler::removeCallbacks)
        timeout = Runnable { if (ticket == generation) fail("No se completó el emparejamiento Bluetooth en ${PAIRING_WAIT_MS / 1000} s") }
            .also { handler.postDelayed(it, PAIRING_WAIT_MS) }
    }

    private fun stopListeningForPairing() {
        pairingReceiver?.let { try { context.unregisterReceiver(it) } catch (_: RuntimeException) { } }
        pairingReceiver = null
        pairing = false
    }

    private fun retryWithoutCccd(device: BluetoothDevice, info: ClientInfo?, onServer: (ServerInfo) -> Unit, reason: String) =
        restartFresh(device, info, onServer, localSubscribeOnly = true, "Reintento como Samsung, sin escribir la suscripción: $reason")

    /**
     * Seen on an AION UT: a retry reconnected in 70 ms on the same Bluetooth link, where the car's unanswered request
     * still blocked everything (also right after pairing). Close ours, wait until the link is really down, then start
     * clean with the car's GATT table read again.
     */
    private fun restartFresh(device: BluetoothDevice, info: ClientInfo?, onServer: (ServerInfo) -> Unit,
                             localSubscribeOnly: Boolean, label: String) {
        cleanup()
        val ticket = generation
        val started = SystemClock.elapsedRealtime()
        update(BootstrapStage.CONNECTING, "$label; esperando a que se cierre el enlace anterior")
        lateinit var check: Runnable
        check = Runnable {
            if (ticket != generation) return@Runnable
            val waited = SystemClock.elapsedRealtime() - started
            if (linkOpen(device) && waited < 8000) { handler.postDelayed(check, 250); return@Runnable }
            val note = if (linkOpen(device)) "el enlace anterior sigue abierto tras 8 s (otra app o el sistema lo mantiene)"
                else "enlace anterior cerrado en $waited ms"
            startInternal(device, info, onServer, localSubscribeOnly, fresh = true)
            update(BootstrapStage.CONNECTING, "$label; $note")
        }
        handler.postDelayed(check, 300)
    }

    private fun findCharacteristic(gatt: BluetoothGatt, uuid: String): BluetoothGattCharacteristic? {
        val id = UUID.fromString(uuid)
        gatt.getService(UUID.fromString(AdvertisementEvidence.GATT_SERVICE))?.getCharacteristic(id)?.let { return it }
        return gatt.services.firstNotNullOfOrNull { it.getCharacteristic(id) }
    }
    private fun canWrite(c: BluetoothGattCharacteristic) = c.properties and
        (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    private fun canNotify(c: BluetoothGattCharacteristic) = c.properties and
        (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0

    /** Receiver GATT layout for diagnostics: public service/characteristic UUIDs and properties only, no values. */
    private fun gattSummary(gatt: BluetoothGatt): String = GattLayout.summary(gatt.services.map { service ->
        service.uuid.toString() to service.characteristics.map { it.uuid.toString() to it.properties }
    })

    private fun accept(info: ServerInfo) {
        val next = output
        cleanup()
        update(BootstrapStage.SERVER_RECEIVED, "ServerInfo de red recibido; modo=${info.mode}; puerto=${info.portStatus}; rango=${info.portRange}. BLE cerrado; autenticación ICCOA pendiente")
        next?.invoke(info)
    }
    private fun update(stage: BootstrapStage, message: String) { mutable.value = mutable.value.copy(stage = stage, message = message) }
    private fun fail(message: String) { cleanup(); update(BootstrapStage.ERROR, message) }
    fun reset() {
        cancel("Nuevo intento")
        mutable.value = BootstrapStatus(message = "Intercambio del nuevo intento todavía no iniciado")
    }
    fun cancel(reason: String = "Cancelación solicitada") {
        check(Looper.myLooper() == Looper.getMainLooper())
        val busy = mutable.value.busy
        cleanup()
        if (busy) update(BootstrapStage.CANCELLED, "$reason; etapa anterior=${mutable.value.stage}; modo=${mutable.value.mode}")
    }
    private fun cleanup() {
        stopListeningForPairing()
        generation++
        timeout?.let(handler::removeCallbacks); timeout = null
        payload?.fill(0); payload = null; output = null; delivery.clear()
        client = null; server = null
        val link = active; active = null
        try { link?.disconnect() } catch (_: SecurityException) { }
        try { link?.close() } catch (_: SecurityException) { }
    }
}
