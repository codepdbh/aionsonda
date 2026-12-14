package org.aionlink.open

import androidx.compose.runtime.rememberCoroutineScope

import androidx.compose.material.icons.rounded.Warning

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aionlink.bluetooth.BluetoothDiscovery
import org.aionlink.bluetooth.GattInspector
import org.aionlink.bluetooth.BleNegotiator
import org.aionlink.bluetooth.BootstrapStage
import org.aionlink.bluetooth.ClientInfoFailure
import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.AddressDisclosure
import org.aionlink.iccoa.NormalLinkReadiness
import org.aionlink.iccoa.normalLinkReadiness
import org.aionlink.wifi.LocalP2p
import org.aionlink.wifi.P2pConnector
import org.aionlink.wifi.NetworkStage
import org.aionlink.core.*
import org.aionlink.iccoa.ICCOAProtocolAdapter
import org.aionlink.iccoa.GattStage
import org.aionlink.vehicles.VehicleProfiles
import org.aionlink.usb.UsbAccessoryClient

class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    val discovery = BluetoothDiscovery(application)
    val gatt = GattInspector(application)
    val bootstrap = BleNegotiator(application)
    val network = P2pConnector(application)
    val session = SessionCoordinator(ICCOAProtocolAdapter())
    private val mutableEvents = MutableStateFlow(listOf("Cliente de investigación iniciado. Compatibilidad sin verificar."))
    val events = mutableEvents.asStateFlow()
    private val lastSession = diagnosticJournal(application)
    private var recordingAttempt = false
    val usb = UsbAccessoryClient(application, ::event)
    val savings = PhoneSavings(application, ::event)
    val projection = ProjectionSession(application, savings, ::event)
    private var displayProbe: OwnDisplayProbe? = null
    private val virtualProbeJournal = VirtualProbeJournal(application)
    private val probeEnd = Runnable { stopDisplayProbe() }
    private val probeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val mutableProbeRunning = MutableStateFlow(false)
    val probeRunning = mutableProbeRunning.asStateFlow()
    /** Local test without the car: lets the owner lock the phone and read in the export whether frames continue. */
    fun startDisplayProbe() {
        if (displayProbe != null || VirtualProbeService.running.value) return
        if (projection.active || ProjectionService.captureReady) {
            event("Detén la proyección y la captura antes de iniciar la sonda local")
            return
        }
        // Long enough for several reports with the phone locked: a brief lock says little.
        try {
            displayProbe = OwnDisplayProbe(getApplication(), onReport = ::event)
            displayProbe?.start()
            mutableProbeRunning.value = true
            event("Sonda local iniciada durante un máximo de 11 minutos; apaga la pantalla y después exporta el diagnóstico")
            probeHandler.postDelayed(probeEnd, 11 * 60_000L)
        } catch (error: RuntimeException) {
            displayProbe?.close(); displayProbe = null
            event("Sonda de pantalla propia falló: ${error.javaClass.simpleName}")
        }
    }
    fun stopDisplayProbe() {
        stopOwnDisplayProbe()
        VirtualProbeService.stop(getApplication())
    }
    /** The activity-bound probe only; the foreground-service probe deliberately outlives the ViewModel. */
    private fun stopOwnDisplayProbe() {
        probeHandler.removeCallbacks(probeEnd)
        displayProbe?.let { event("Sonda de pantalla propia terminada; vista=${it.framesRendered}; dibujo directo=${it.framesDrawn}; cuadros al encoder=${it.framesSubmitted}; H264=${it.framesEncoded}; reloj H264 no creciente=${it.timestampRegressions}"); it.close() }
        displayProbe = null
        mutableProbeRunning.value = false
    }
    private var headunitDisplay: CarModeDisplay? = null
    private var headunitPreviewBridge: HeadunitSurfaceBridge? = null
    private var headunitPreviewAudio: BridgeAudio? = null
    private val mutableHeadunitPreview = MutableStateFlow(false)
    val headunitPreview = mutableHeadunitPreview.asStateFlow()
    private val mutableAaVerified = MutableStateFlow(AndroidAutoOnboarding.verified(application))
    /** Android Auto has rendered at least once on this phone (first-use assistant finished). */
    val aaVerified = mutableAaVerified.asStateFlow()

    fun resetAaOnboarding() { AndroidAutoOnboarding.reset(getApplication()); mutableAaVerified.value = false }

    /**
     * Without the car: Open Headunit on AionLink's 1920x960 virtual display, encoded into an in-memory TS/RTP sink.
     * Reports frames every 5 s so the owner (or ADB) can see whether Android Auto renders there, also with the screen off.
     */
    fun startHeadunitPreview(activity: android.content.Context) {
        if (headunitDisplay != null || projection.active) { event("Prueba local de Android Auto no iniciada: hay otra sesión activa"); return }
        val units = java.util.concurrent.atomic.AtomicLong()
        val streamer = org.aionlink.projection.TsRtpStreamer({ }, audio = true)
        val peak = java.util.concurrent.atomic.AtomicInteger(-1)
        try {
            // Same bitrate as a car session in car mode, so the test measures what the car receives.
            val display = CarModeDisplay(getApplication(), 1920, 960, 30, org.aionlink.projection.WfdFormats.relayBitrate(1920, 960, 30),
                onAccessUnit = { unit, pts, key -> units.incrementAndGet(); synchronized(streamer) { streamer.onAccessUnit(unit, pts, key) } },
                onError = { error -> probeHandler.post { event("Prueba Android Auto: error $error"); stopHeadunitPreview() } },
                externalContent = true, onNote = { note -> probeHandler.post { event("Prueba Android Auto: $note") } })
            display.start()
            headunitDisplay = display
            mutableHeadunitPreview.value = true
            CarModeService.start(getApplication())
            val input = display.externalInputSurface() ?: error("Falta superficie de codificador")
            event("Prueba local Android Auto: puente de superficie sin pantalla virtual")
            val sound = try {
                BridgeAudio({ frame, pts -> synchronized(streamer) { streamer.onAudioFrame(frame, pts) } },
                    { error -> probeHandler.post { event("Prueba Android Auto: audio del puente detenido: $error") } },
                    onLevel = { peak.set(it) }).also { headunitPreviewAudio = it; it.start() }
            } catch (error: Exception) { event("Prueba Android Auto: audio del puente no iniciado: ${error.javaClass.simpleName}"); null }
            HeadunitSurfaceBridge(getApplication(), input, sound) { result -> event("Prueba Android Auto: $result") }
                .also { headunitPreviewBridge = it; it.start() }
            var last = 0L
            val tick = object : Runnable {
                override fun run() {
                    if (headunitDisplay !== display) return
                    val now = units.get()
                    val power = getApplication<Application>().getSystemService(android.os.PowerManager::class.java)
                    event("Prueba Android Auto: H264 en 5 s=${now - last}; total=$now; cuadros del relé=${display.relayedFrames}; datagramas=${streamer.datagramsSent}; pantalla interactiva=${power.isInteractive}; " +
                        "audio puente=${(headunitPreviewAudio?.bytesReceived ?: 0) / 1024} KiB, AAC=${streamer.audioFrames}, pico=${peak.get()}%")
                    last = now
                    // First-use assistant: two seconds of Android Auto pictures prove the whole chain on this phone.
                    if (!mutableAaVerified.value && now >= 60) {
                        AndroidAutoOnboarding.markVerified(getApplication()); mutableAaVerified.value = true
                        event("Android Auto funciona en este teléfono: primeros pasos completados")
                        probeHandler.postDelayed({ if (headunitDisplay === display) stopHeadunitPreview() }, 2000)
                    }
                    probeHandler.postDelayed(this, 5000)
                }
            }
            probeHandler.postDelayed(tick, 5000)
        } catch (error: Exception) {
            headunitPreviewAudio?.close(); headunitPreviewAudio = null
            headunitDisplay?.close(); headunitDisplay = null; mutableHeadunitPreview.value = false
            event("Prueba local de Android Auto falló: ${error.javaClass.simpleName}")
        }
    }

    /** Sends the same bridge key a steering-wheel "next" would, so the key path can be checked without the car. */
    fun testHeadunitKey() {
        val bridge = headunitPreviewBridge ?: return
        val next = org.aionlink.projection.CarKeys.KEYCODE_MEDIA_NEXT
        val sent = bridge.key(0, next) && bridge.key(1, next)
        event("Prueba Android Auto: tecla siguiente ${if (sent) "enviada por el puente" else "no enviada (puente sin conexión)"}")
    }

    fun stopHeadunitPreview() {
        headunitPreviewBridge?.close(); headunitPreviewBridge = null
        headunitPreviewAudio?.close(); headunitPreviewAudio = null
        headunitDisplay?.close()
        headunitDisplay = null
        if (mutableHeadunitPreview.value) { CarModeService.stop(getApplication()); event("Prueba local de Android Auto detenida") }
        mutableHeadunitPreview.value = false
    }

    /** The virtual-display probe lives in a foreground service so it keeps running with the screen off. */
    fun startVirtualDisplayProbe() {
        if (displayProbe != null || VirtualProbeService.running.value) return
        if (projection.active || ProjectionService.captureReady) {
            event("Detén la proyección y la captura antes de iniciar la sonda local")
            return
        }
        VirtualProbeService.onReport = { message -> probeHandler.post { event(message) } }
        VirtualProbeService.start(getApplication())
        event("Sonda de pantalla virtual 1920x960 iniciada en servicio en primer plano; hasta 12 minutos; no es DeX ni transmite al coche")
    }
    fun captureGranted(resultCode: Int, data: android.content.Intent?) {
        if (resultCode != android.app.Activity.RESULT_OK || data == null) { event("Captura de pantalla no autorizada"); return }
        ProjectionService.start(getApplication(), resultCode, data)
        event("Captura de pantalla autorizada para esta sesión; se usará tras PLAY del receptor")
    }
    @Synchronized fun event(message: String) {
        // Events are already anonymized for export; mirroring them to the local log lets ADB follow a test.
        android.util.Log.i("AionLink", message)
        val line = "${java.time.Instant.now()} $message"
        val next = mutableEvents.value + line
        droppedEvents += (next.size - 500).coerceAtLeast(0)
        mutableEvents.value = next.takeLast(500)
        lastSession.record(line)
    }
    private fun beginDiagnosticAttempt(kind: String) {
        val app = getApplication<Application>()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        lastSession.begin("$version | Android API ${Build.VERSION.SDK_INT} | ${java.time.Instant.now()} UTC | $kind")
        recordingAttempt = true
    }

    private fun finishDiagnosticAttempt() {
        lastSession.finish()
        recordingAttempt = false
    }

    private companion object {
        private var journal: LastSessionJournal? = null

        @Synchronized fun diagnosticJournal(app: Application): LastSessionJournal = journal ?: LastSessionJournal(
            app.noBackupFilesDir.resolve("aionlink-last-session.txt"),
            java.util.concurrent.Executors.newSingleThreadExecutor(),
        ).also { journal = it }
    }
    private val exportCapture = DiagnosticExport()
    private val mutablePinRequest = MutableStateFlow<String?>(null)
    val pinRequest = mutablePinRequest.asStateFlow()
    private val mutableCodeReadiness = MutableStateFlow(CodeReadiness.IDLE)
    val codeReadiness = mutableCodeReadiness.asStateFlow()
    private val runId = java.util.UUID.randomUUID().toString().take(8)
    private var droppedEvents = 0
    private val mutableConnectionNotice = MutableStateFlow("Comprueba los requisitos antes de introducir un c\u00f3digo")
    val connectionNotice = mutableConnectionNotice.asStateFlow()
    private class Prepared(val peerId: String, val local: LocalP2p)
    private var prepared: Prepared? = null
    private var attemptNumber = 0
    private val pendingAutoPin = PendingAuthCode()
    private val autoAuthExpiry = Runnable { clearAutoAuth("AUTH automático caducó antes de conectar") }
    private fun clearAutoAuth(reason: String? = null) {
        prepareHandler.removeCallbacks(autoAuthExpiry)
        if (!pendingAutoPin.clear()) return
        if (reason != null) event(reason)
    }
    private val prepareHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val backgroundExpiry = Runnable { stopAll("Tiempo máximo del enlace en segundo plano agotado (50 s)") }
    private val prepareExpiry = Runnable { cancelPrepared("La preparaci\u00f3n para introducir el c\u00f3digo caduc\u00f3") }
    private fun operationBusy() = bootstrap.state.value.busy || network.state.value.busy || usb.state.value.busy ||
        network.authProbe.value.busy || network.authExchange.value.busy ||
        gatt.state.value.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    fun captureExport(): Boolean {
        if (operationBusy()) { event("Exportaci\u00f3n aplazada: espera el resultado o pulsa Detener"); return false }
        event("Exportaci\u00f3n solicitada: snapshot previo al selector Android")
        exportCapture.capture { export() }
        return true
    }
    fun consumeExport() = exportCapture.consume()
    fun scan(iccoaOnly: Boolean = true) {
        clearAutoAuth("AUTH automático cancelado por nueva búsqueda"); cancelPrepared(); gatt.cancel(); bootstrap.reset(); network.stop("Nueva b\u00fasqueda")
        discovery.stop()
        beginDiagnosticAttempt(if (iccoaOnly) "ICCOA search / Búsqueda ICCOA" else "General Bluetooth search / Búsqueda Bluetooth general")
        session.startDiscovery(); event("Modo: ${if (iccoaOnly) "ICCOA FCFB" else "general Classic/BLE"}"); event("Descubrimiento Bluetooth solicitado por el usuario")
        discovery.start(iccoaOnly) { error ->
            if (error != null) { session.transportError(); event(error) }
            else { session.discoveryFinished(); event("Candidatos UUID: ${discovery.devices.value.count { it.recognizedServices.isNotEmpty() }}"); event("Descubrimiento finalizado: ${discovery.devices.value.size} observaciones") }
        }
    }
    fun stop() { stopAll("Detenido por el usuario") }
    private fun stopAll(reason: String) {
        prepareHandler.removeCallbacks(backgroundExpiry)
        if (recordingAttempt) {
            val video = projection.stream.value
            val touch = projection.touch.value
            event("Resumen al cerrar: BLE=${bootstrap.state.value.stage}; red=${network.state.value.stage}; " +
                "AUTH=${network.authExchange.value.stage}; CONTROL=${projection.control.value.stage}; " +
                "RTSP=${projection.rtsp.value.stage}; vídeo=${video.stage}; H264=${video.accessUnits}; " +
                "AAC=${video.audioFrames}; táctil=${touch.events}/${touch.injected}")
        }
        clearAutoAuth("AUTH automático cancelado: $reason")
        cancelPrepared(reason); discovery.stop(); gatt.cancel(); bootstrap.cancel(reason); network.stop(reason)
        projection.stop(reason)
        usb.stop(); session.disconnect(); event(reason)
        finishDiagnosticAttempt()
    }
    fun inspect(peerId: String) {
        if (!recordingAttempt) beginDiagnosticAttempt("BLE inspection / Inspección BLE")
        val peer = discovery.observedBleDevice(peerId)
        if (peer == null) { event("Dispositivo no disponible; realiza una nueva búsqueda"); return }
        discovery.stop()
        event("Conexión GATT solicitada al ID temporal $peerId")
        gatt.inspect(peerId, peer) { result ->
            if (result.stage == GattStage.INSPECTED) {
                event("GATT comprobado y cerrado: servicios=${result.serviceCount}; UnionShare=${result.unionSharePresent}; sin sesión ICCOA")
            } else event("Inspección GATT: ${result.stage}; ${result.error ?: "sin detalle"}")
        }
    }
    fun prepareConnection(peerId: String, readOnly: Boolean = false) {
        if (!recordingAttempt) beginDiagnosticAttempt("Connection attempt / Intento de conexión")
        if (discovery.observedBleDevice(peerId) == null) { event("Receptor no disponible; busca de nuevo"); return }
        cancelPrepared(); discovery.stop(); gatt.cancel(); bootstrap.reset()
        attemptNumber++; event("Intento local #$attemptNumber; modo=${if (readOnly) "READ_ONLY_NO_PIN" else "NORMAL_CLIENT_INFO"}")
        event(if (readOnly) "Consulta de lectura solicitada: no usa PIN" else "Comprobaci\u00f3n local antes de solicitar PIN")
        mutableConnectionNotice.value = "Comprobando Wi-Fi Direct local..."
        if (!readOnly) {
            mutableCodeReadiness.value = CodeReadiness.PREPARING
            mutablePinRequest.value = peerId
        }
        network.prepare { local ->
            if (readOnly) {
                mutableConnectionNotice.value = "Consulta de diagn\u00f3stico sin PIN ni ClientInfo; no es autenticaci\u00f3n"
                val peer = discovery.observedBleDevice(peerId)
                if (peer == null) { network.stop(); return@prepare }
                bootstrap.readAvailableServerInfo(peer) { info ->
                    event("ServerInfo obtenido por READ; red=${info.mode}; puerto=${info.portStatus}; rango=${info.portRange}; sin sesión ICCOA")
                    network.connect(info)
                }
            } else if (local.platformAddress.disclosure == AddressDisclosure.UNAVAILABLE) {
                val message = "Android no devolvi\u00f3 un dato P2P local utilizable. No se fabricar\u00e1 uno ni se enviar\u00e1 la clave sin ese dato."
                mutableCodeReadiness.value = CodeReadiness.BLOCKED
                mutableConnectionNotice.value = message; event(message); network.stop("Requisito local no disponible")
            } else {
                prepared = Prepared(peerId, local)
                val anonymous = local.platformAddress.disclosure == AddressDisclosure.ANDROID_ANONYMIZED
                mutableCodeReadiness.value = if (anonymous) CodeReadiness.ANONYMIZED_EXPERIMENT else CodeReadiness.READY
                mutablePinRequest.value = peerId
                mutableConnectionNotice.value = if (anonymous)
                    ANONYMIZED_EXPERIMENT_DETAIL
                    else "Requisitos locales disponibles. Introduce el c\u00f3digo de tu receptor"
                event("Metadatos locales: ${local.platformAddress.disclosure}; valor omitido")
                prepareHandler.postDelayed(prepareExpiry, 60000)
            }
        }
    }
    /** Hashed key of the car of the current attempt, for its ClientInfo variant; never exported. */
    private var lastCarKey: String? = null
    /** The car advertised that it waits for one specific other phone. */
    private var lastDirected = false
    fun cancelPrepared(reason: String = "Entrada de c\u00f3digo cancelada") {
        prepareHandler.removeCallbacks(prepareExpiry)
        val existed = prepared != null
        val hadDialog = mutablePinRequest.value != null
        val wasPreparing = mutableCodeReadiness.value == CodeReadiness.PREPARING
        prepared = null; mutablePinRequest.value = null; mutableCodeReadiness.value = CodeReadiness.IDLE
        if (existed || hadDialog) network.stop(reason)
        if (existed || wasPreparing) { mutableConnectionNotice.value = reason; event(reason) }
    }
    fun submitPin(pin: String, consentToAnonymized: Boolean, automaticAuth: Boolean) {
        val request = prepared ?: return
        // Without capture the car receives no video and closes the session after about 10 s, showing an error.
        if (automaticAuth && !ProjectionService.captureReady && !projection.quality.carMode.value) {
            cancelPrepared(if (displayProbe != null || VirtualProbeService.running.value)
                "Conexión no iniciada: hay una prueba local en curso. Detenla, pulsa 'Preparar captura de pantalla y audio' y vuelve a conectar"
                else "Conexión no iniciada: pulsa 'Preparar captura de pantalla y audio' antes de cada conexión. No se envió nada al coche")
            return
        }
        val disclosure = request.local.platformAddress.disclosure
        val permitted = disclosure == AddressDisclosure.AVAILABLE && mutableCodeReadiness.value == CodeReadiness.READY ||
            disclosure == AddressDisclosure.ANDROID_ANONYMIZED && mutableCodeReadiness.value == CodeReadiness.ANONYMIZED_EXPERIMENT && consentToAnonymized
        if (!permitted || network.state.value.stage != NetworkStage.READY) {
            cancelPrepared("La preparaci\u00f3n de red ya no est\u00e1 disponible; c\u00f3digo descartado")
            return
        }
        prepareHandler.removeCallbacks(prepareExpiry)
        prepared = null; mutablePinRequest.value = null; mutableCodeReadiness.value = CodeReadiness.IDLE
        val peer = discovery.observedBleDevice(request.peerId)
        if (peer == null || disclosure == AddressDisclosure.UNAVAILABLE) { network.stop(); return }
        try {
            val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
            val id = preferences.getString("id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(6).also {
                preferences.edit().putString("id", it).apply()
            }
            // Car that hung up after a previous ClientInfo: alternate the observed band value (0 = 2.4 GHz only).
            lastCarKey = ClientInfoVariant.carKey(peer.address)
            lastDirected = discovery.devices.value.firstOrNull { it.id == request.peerId }?.advertisement?.directed == true
            if (lastDirected) event("Aviso: el coche anuncia reconexión dirigida a otro teléfono; puede rechazar este")
            val band24 = ClientInfoVariant.band24(getApplication(), lastCarKey)
            val supports5Ghz = request.local.supports5Ghz && !band24
            val hello = ClientInfo(id, Build.MODEL, pin, request.local.platformAddress, supports5Ghz, consentToAnonymized)
            event("Variante ClientInfo: banda=${if (supports5Ghz) "5 GHz admitido" else "solo 2,4 GHz"}${if (band24) " (variante tras cierre BLE)" else ""}")
            mutableConnectionNotice.value = "Intentando ClientInfo normal; espera confirmaci\u00f3n de escritura"
            event("Identidad local=$disclosure; consentimiento experimental=$consentToAnonymized; sin valor de direcci\u00f3n")
            event("PIN entregado al intercambio normal; valor omitido, env\u00edo todav\u00eda sin confirmar")
            if (automaticAuth) {
                clearAutoAuth()
                pendingAutoPin.set(pin.toByteArray(Charsets.US_ASCII))
                prepareHandler.postDelayed(autoAuthExpiry, 60000)
                event("AUTH automático autorizado para este intento; esperando red P2P; código omitido")
            }
            bootstrap.start(peer, hello) { info ->
                mutableConnectionNotice.value = "Respuesta BLE recibida; red ${info.mode}; puerto=${info.portStatus}; autenticación pendiente"
                event("ServerInfo recibido tras ClientInfo; solicitando red ${info.mode}; puerto=${info.portStatus}; rango=${info.portRange}")
                network.connect(info)
            }
        } catch (_: IllegalArgumentException) {
            clearAutoAuth("AUTH automático cancelado por datos inválidos")
            network.stop(); mutableConnectionNotice.value = "ClientInfo no v\u00e1lido; no se enviaron datos"
            event(mutableConnectionNotice.value)
        }
    }
    fun resumed() { prepareHandler.removeCallbacks(backgroundExpiry) }
    fun background() {
        if (projection.active) {
            discovery.stop(); gatt.cancel(); usb.stop()
            event("Sesión de proyección activa; se conserva en segundo plano hasta Detener")
        } else if (preserveBackgroundHandoff(bootstrap.state.value.busy, network.systemWifiHandoff)) {
            discovery.stop(); gatt.cancel(); usb.stop()
            event("Enlace BLE o red en curso; se conserva hasta 50 s en segundo plano, sin sesión ICCOA")
            prepareHandler.removeCallbacks(backgroundExpiry)
            prepareHandler.postDelayed(backgroundExpiry, 50000)
        } else stopAll("Activity en segundo plano (puede incluir selector de archivos o cambio de app)")
    }
    fun denied() {
        beginDiagnosticAttempt("Bluetooth permissions / Permisos Bluetooth")
        session.permissionDenied()
        event("Permisos de descubrimiento denegados")
        finishDiagnosticAttempt()
    }
    fun noteSetupBlocked(kind: String, reason: String) {
        if (!recordingAttempt) beginDiagnosticAttempt(kind)
        event(reason)
        finishDiagnosticAttempt()
    }
    fun sendExperimentalAuth(pin: String) = sendExperimentalAuthBytes(pin.toByteArray(Charsets.US_ASCII))
    private fun sendExperimentalAuthBytes(pin: ByteArray) {
        val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
        val id = preferences.getString("id", null)
        if (id == null) { pin.fill(0); event("No hay identidad local del intento; solicitud AUTH no iniciada"); return }
        network.startAuthExchange(pin, id.toByteArray(Charsets.US_ASCII), Build.MODEL)
    }
    fun export(): String = buildString {
        val app = getApplication<Application>()
        // The installed package's real name and version, so a shared diagnostic never shows a stale constant.
        appendLine("${app.applicationInfo.loadLabel(app.packageManager)} ${app.packageManager.getPackageInfo(app.packageName, 0).versionName}")
        appendLine("Snapshot UTC: ${java.time.Instant.now()}; capturado antes del selector de archivos")
        appendLine("Android API ${Build.VERSION.SDK_INT}")
        appendLine("Estado: ${session.state.value}")
        appendLine("Permisos: ${discovery.hasPermissions()}")
        appendLine("Búsqueda activa: ${discovery.isScanning.value}")
        appendLine("ICCOA: sin sesión verificada")
        appendLine("Observaciones actuales: ${discovery.devices.value.size} (no equivale a dispositivos únicos)")
        appendLine("Proceso local: $runId; eventos=${mutableEvents.value.size}; eventos anteriores omitidos=$droppedEvents")
        appendLine("Formulario: ${mutableCodeReadiness.value}; solicitud visible=${mutablePinRequest.value != null}; valor de clave omitido")
        appendLine("Intento local: $attemptNumber")
        appendLine("Candidatos UUID: ${discovery.devices.value.count { it.recognizedServices.isNotEmpty() }}")
        discovery.devices.value.forEach { peer ->
            appendLine("ID temporal=${peer.id}; transporte=${peer.transport}; RSSI=${peer.rssi}; conectable=${peer.connectable}; servicios anunciados=${peer.observedServiceCount}")
            appendLine("Indicios UUID estáticos=${peer.recognizedServices.sorted().joinToString().ifEmpty { "ninguno" }}; compatibilidad=DESCONOCIDA")
            appendLine("Anuncio del coche: ${peer.advertisement?.summary() ?: "sin datos ICCOA reconocibles"}")
        }
        appendLine("No se incluyen nombres, MAC, PIN ni datos crudos de anuncios.")
        val inspection = gatt.state.value
        appendLine("Última inspección GATT: ${inspection.stage}; ID temporal=${inspection.peerId}; servicios=${inspection.serviceCount}; UnionShare=${inspection.unionSharePresent}; código=${inspection.statusCode}")
        inspection.knownCharacteristics.forEach {
            appendLine("Característica conocida=${it.uuid}; propiedades=${it.properties}; sin lectura de valor")
        }
        appendLine("Resultado GATT no equivale a sesión ICCOA; enlace de inspección se cierra al terminar.")
        val negotiation = bootstrap.state.value
        appendLine("Intercambio BLE: ${negotiation.stage}; MTU=${negotiation.mtu}; enviados=${negotiation.bytesSent}; recibidos=${negotiation.bytesReceived}")
        appendLine("Intercambio modo=${negotiation.mode}; escritura confirmada=${negotiation.writeConfirmed}; fallo ClientInfo=${negotiation.clientInfoFailure ?: "ninguno"}")
        appendLine("Intercambio detalle=${negotiation.message}")
        appendLine("Preparaci\u00f3n: ${mutableConnectionNotice.value}")
        appendLine("Red: ${network.state.value.stage}; modo=${network.state.value.mode}; ${network.state.value.message}")
        appendLine("Prueba TCP AUTH: ${network.authProbe.value.stage}; resultado=${network.authProbe.value.detail}; duración ms=${network.authProbe.value.elapsedMs}; sin payload")
        appendLine("Pruebas TCP AUTH en este proceso: ${network.authProbeCount}; último resultado conservado=${network.lastAuthProbe?.detail ?: "ninguno"}; duración ms=${network.lastAuthProbe?.elapsedMs}")
        appendLine("AUTH automático pendiente: ${pendingAutoPin.pending}; sólo este intento; código omitido")
        appendLine("Solicitud AUTH experimental: ${network.authExchange.value.stage}; ${network.authExchange.value.detail}; sesión no confirmada")
        appendLine("PIN, MAC, SSID, PSK y contenido ServerInfo omitidos. Red conectada no implica autenticaci\u00f3n ICCOA.")
        val control = projection.control.value
        appendLine("Canal CONTROL: ${control.stage}; recibidos=${control.received}; heartbeats recibidos=${control.heartbeatsReceived}; enviados=${control.heartbeatsSent}; ACK=${control.acksSent}; fallos descifrado=${control.decryptFailures}; categoría*1000+método=${control.lastMethods}")
        appendLine("Configuración del coche: ${control.carConfig}")
        val rtsp = projection.rtsp.value
        appendLine("RTSP WFD: ${rtsp.stage}; ${rtsp.detail}")
        appendLine("Receptor wfd_video_formats=${rtsp.sinkVideoFormats}")
        appendLine("Receptor wfd_client_rtp_ports=${rtsp.sinkRtpPorts}")
        appendLine("Receptor otros parámetros M3=${rtsp.sinkOther}")
        appendLine("Receptor wfd_audio_codecs=${rtsp.sinkAudioCodecs}; wfd_car_display_mode=${rtsp.carDisplayMode}")
        appendLine("Receptor wfd_uibc_capability=${rtsp.sinkUibc}")
        appendLine(projection.auxiliary.value)
        val video = projection.stream.value
        appendLine("Modo de proyección: ${if (projection.quality.carMode.value) "MODO COCHE (panel propio, pantalla apagada)" else "ESPEJO"}; " +
            "acceso a música/navegación=${CarInfoListener.granted(getApplication())}; receptor Android Auto=${OpenHeadunit.label(getApplication())}")
        appendLine("Calidad de imagen elegida: ${if (projection.quality.high.value) "ALTA (resolución de la pantalla del coche)" else "COMPATIBLE (1280x720)"}")
        appendLine("Vídeo: ${video.stage}; ${video.detail}; unidades=${video.accessUnits}; datagramas RTP=${video.datagrams}; captura preparada=${ProjectionService.projection != null}; cuadros/s=${video.fps}; escrituras lentas=${video.slowWrites}")
        val captured = ProjectionService.observation.value
        appendLine("Captura Android: etapa=${captured.stage}; tamaño=${captured.width ?: "desconocido"}x${captured.height ?: "desconocido"}; visible=${captured.visible ?: "desconocido"}; no identifica aplicación")
        appendLine("Lanzador: activado=${savings.launcher.value}; horizontal=${savings.landscape.value}; apps elegidas=${CarLauncherActivity.chosenCount(getApplication())}")
        appendLine("Ahorro: brillo mínimo=${savings.enabled.value}; permiso ajustes=${savings.canWrite}; batería: ${savings.summary()}")
        appendLine("Audio: ${video.audio}; tramas AAC=${video.audioFrames}")
        val touch = projection.touch.value
        appendLine("Táctil UIBC: ${touch.stage}; eventos=${touch.events}; aplicados=${touch.injected}; fuera de imagen=${touch.outside}; accesibilidad activa=${TouchInjectionService.instance != null}; sin coordenadas")
        val cable = usb.state.value
        appendLine("USB: etapa=${cable.stage}; accesorios=${cable.accessories.size}; dispositivos en modo host=${cable.hostDevices}; alimentación reportada USB=${cable.usbPower}")
        cable.accessories.forEach { appendLine("Accesorio temporal=${it.id}; identificador ICCOA observado=${it.observedIccoa}; permiso=${it.permission}") }
        appendLine("USB recibidos=${cable.bytesRead}; frames=${cable.frames}; solicitudes experimentales enviadas=${cable.requestsSent}; puertos conocidos=${cable.knownPorts.sorted()}")
        appendLine("USB detalle=${cable.message ?: "sin incidencias registradas"}")
        appendLine("No se incluye serial USB ni payload. USB abierto no implica sesión ICCOA.")
        appendLine(virtualProbeJournal.snapshot())
        appendLine(events.value.joinToString("\n"))
        val saved = lastSession.currentAttempt() ?: lastSession.previousAttempt()
        if (saved != null) {
            appendLine()
            appendLine("--- Last recorded attempt / Último intento guardado ---")
            append(saved)
        }
    }
    init {
        savings.restorePending()
        viewModelScope.launch { bootstrap.state.collect {
            event("Intercambio BLE: ${it.stage}; ${it.message}")
            if (bootstrap.state.value == it && it.stage == BootstrapStage.ERROR) {
                mutableConnectionNotice.value = it.message
                if (it.clientInfoFailure == ClientInfoFailure.REMOTE_CLOSED_AFTER_WRITE) lastCarKey?.let { key ->
                    if (lastDirected) {
                        mutableConnectionNotice.value = DIRECTED_ADVICE
                        event(DIRECTED_ADVICE)
                    } else {
                        val next = ClientInfoVariant.alternateAfterRemoteClose(getApplication(), key)
                        event("Variante para el próximo intento manual: ${if (next) "solo 2,4 GHz" else "banda normal"}")
                    }
                }
            }
            if (it.stage == BootstrapStage.SERVER_RECEIVED && it.writeConfirmed) lastCarKey?.let { key ->
                event("ServerInfo recibido con la variante ${if (ClientInfoVariant.band24(getApplication(), key)) "2,4 GHz" else "normal"}; se conserva")
            }
            if (it.stage in setOf(BootstrapStage.ERROR, BootstrapStage.CANCELLED) && bootstrap.state.value == it) {
                clearAutoAuth("AUTH automático cancelado por fin de intercambio BLE")
                if (network.state.value.stage == NetworkStage.READY) network.stop()
            }
        } }
        viewModelScope.launch { network.state.collect {
            event("Red: ${it.stage}; ${it.message}")
            // The car's network vanished during a session (typically: the owner left the car). Close everything so a
            // later connection does not meet a half-open session.
            if (it.stage == NetworkStage.ERROR && projection.active) stopAll("La red del coche se perdió; sesión cerrada")
            if (network.state.value == it && pendingAutoPin.pending) {
                if (it.stage == NetworkStage.CONNECTED && it.mode == org.aionlink.iccoa.NetworkMode.P2P) {
                    val pin = pendingAutoPin.take() ?: return@collect
                    prepareHandler.removeCallbacks(autoAuthExpiry)
                    event("Red P2P lista; iniciando AUTH automático autorizado para el intento #$attemptNumber")
                    sendExperimentalAuthBytes(pin)
                } else if (it.stage in setOf(NetworkStage.ERROR, NetworkStage.CANCELLED) ||
                    (it.stage == NetworkStage.CONNECTED && it.mode != org.aionlink.iccoa.NetworkMode.P2P)) {
                    clearAutoAuth("AUTH automático cancelado: red P2P no disponible")
                }
            }
            if (it.stage == NetworkStage.ERROR && mutablePinRequest.value != null) {
                prepareHandler.removeCallbacks(prepareExpiry); prepared = null
                mutableCodeReadiness.value = CodeReadiness.BLOCKED
                mutableConnectionNotice.value = it.message
            }
        } }
        network.onSessionAuthenticated = { local, key -> projection.onAuthenticated(local, key) }
        viewModelScope.launch { network.authProbe.collect {
            event("Prueba TCP AUTH: ${it.stage}; ${it.detail}; duración ms=${it.elapsedMs}; sin payload ni sesión ICCOA")
        } }
        viewModelScope.launch { network.authExchange.collect {
            event("Solicitud AUTH experimental: ${it.stage}; ${it.detail}; sesión no confirmada")
        } }
        viewModelScope.launch { discovery.devices.collect { devices ->
        if (devices.isNotEmpty() && session.state.value in setOf(ConnectionState.DISCOVERING, ConnectionState.DEVICE_FOUND)) session.deviceFound()
    } } }
    override fun onCleared() { stopHeadunitPreview(); stopOwnDisplayProbe(); VirtualProbeService.onReport = null; stopAll("ViewModel finalizado"); usb.close(); ProjectionService.stop(getApplication()) }
}

class MainActivity : ComponentActivity() {
    private lateinit var diagnostics: DiagnosticsViewModel
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.legacyContext(newBase))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        diagnostics = ViewModelProvider(this)[DiagnosticsViewModel::class.java]
        setContent { AionLinkTheme { AionLinkScreen(diagnostics) } }
    }
    override fun onResume() { super.onResume(); if (::diagnostics.isInitialized) diagnostics.let { it.resumed(); it.usb.refresh() } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); diagnostics.usb.refresh() }
    override fun onStop() { if (!isChangingConfigurations && ::diagnostics.isInitialized) diagnostics.background(); super.onStop() }
}

@Composable fun AionLinkScreen(model: DiagnosticsViewModel = viewModel()) {
    val state by model.session.state.collectAsStateWithLifecycle()
    val devices by model.discovery.devices.collectAsStateWithLifecycle()
    val events by model.events.collectAsStateWithLifecycle()
    val scanning by model.discovery.isScanning.collectAsStateWithLifecycle()
    val inspection by model.gatt.state.collectAsStateWithLifecycle()
    val cable by model.usb.state.collectAsStateWithLifecycle()
    val negotiation by model.bootstrap.state.collectAsStateWithLifecycle()
    val network by model.network.state.collectAsStateWithLifecycle()
    val authProbe by model.network.authProbe.collectAsStateWithLifecycle()
    val authExchange by model.network.authExchange.collectAsStateWithLifecycle()
    val controlChannel by model.projection.control.collectAsStateWithLifecycle()
    val rtspSession by model.projection.rtsp.collectAsStateWithLifecycle()
    val videoStream by model.projection.stream.collectAsStateWithLifecycle()
    val touchState by model.projection.touch.collectAsStateWithLifecycle()
    val auxiliary by model.projection.auxiliary.collectAsStateWithLifecycle()
    val minBrightness by model.savings.enabled.collectAsStateWithLifecycle()
    val ownProbeRunning by model.probeRunning.collectAsStateWithLifecycle()
    val virtualProbeRunning by VirtualProbeService.running.collectAsStateWithLifecycle()
    val probeRunning = ownProbeRunning || virtualProbeRunning
    val carLauncher by model.savings.launcher.collectAsStateWithLifecycle()
    val highQuality by model.projection.quality.high.collectAsStateWithLifecycle()
    val carMode by model.projection.quality.carMode.collectAsStateWithLifecycle()
    val externalHeadunit by model.projection.quality.externalHeadunit.collectAsStateWithLifecycle()
    val headunitPreview by model.headunitPreview.collectAsStateWithLifecycle()
    val aaVerified by model.aaVerified.collectAsStateWithLifecycle()
    val aaServer by CarInfoListener.headunitServer.collectAsStateWithLifecycle()
    val forceLandscape by model.savings.landscape.collectAsStateWithLifecycle()
    val captureObservation by ProjectionService.observation.collectAsStateWithLifecycle()
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.captureGranted(result.resultCode, result.data)
    }
    val captureContext = androidx.compose.ui.platform.LocalContext.current
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.event(if (granted) "Permiso de audio concedido para captura de reproducción" else "Permiso de audio denegado; se proyectará sin sonido")
        val manager = captureContext.getSystemService(android.media.projection.MediaProjectionManager::class.java)
        capture.launch(manager.createScreenCaptureIntent())
    }
    val operationBusy = negotiation.busy || network.busy || authProbe.busy || authExchange.busy || cable.busy || inspection.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    val gattBusy = negotiation.busy || network.busy || network.stage == NetworkStage.CONNECTED || inspection.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    var showOthers by remember { mutableStateOf(false) }
    val candidates = devices.filter { it.recognizedServices.isNotEmpty() }
    var pendingPeer by remember { mutableStateOf<String?>(null) }
    val pendingConnect by model.pinRequest.collectAsStateWithLifecycle()
    val codeReadiness by model.codeReadiness.collectAsStateWithLifecycle()
    val connectionNotice by model.connectionNotice.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    LaunchedEffect(connectionNotice) { scroll.animateScrollTo(0) }
    var pendingRead by remember { mutableStateOf<String?>(null) }
    var pendingAuthProbe by remember { mutableStateOf(false) }
    var pendingAuthExchange by remember { mutableStateOf(false) }
    var showCaptureGuide by remember { mutableStateOf(false) }
    var authorizedConnect by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val networkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val request = authorizedConnect; authorizedConnect = null
        if (request != null && model.network.hasPermissions()) model.prepareConnection(request.first, request.second)
        else if (request != null) model.noteSetupBlocked("Connection requested / Conexión solicitada",
            "Permisos Wi-Fi no concedidos; intercambio no iniciado")
    }
    var pendingUsb by remember { mutableStateOf<Pair<String,Boolean>?>(null) }
    var requestedIccoaOnly by remember { mutableStateOf(true) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (model.discovery.hasPermissions()) model.scan(requestedIccoaOnly) else model.denied()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val languageActivity = context as? MainActivity
    var chooseLanguage by rememberSaveable { mutableStateOf(!AppLanguage.selected(context)) }
    if (chooseLanguage && languageActivity != null) AlertDialog(
        onDismissRequest = { if (AppLanguage.selected(context)) chooseLanguage = false },
        title = { Text("Idioma / Language") },
        text = { Text("Elige tu idioma. / Choose your language.") },
        confirmButton = { TextButton(onClick = { chooseLanguage = false; AppLanguage.select(languageActivity, "en") }) { Text("English") } },
        dismissButton = { TextButton(onClick = { chooseLanguage = false; AppLanguage.select(languageActivity, "es") }) { Text("Español") } },
    )
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val frozen = model.consumeExport()
        if (uri != null && frozen == null) {
            model.event("La captura se perdi\u00f3 al recrear el proceso; vuelve a exportar. Archivo no abierto")
        } else if (uri != null && frozen != null) try {
            val stream = context.contentResolver.openOutputStream(uri) ?: error("No output stream")
            stream.bufferedWriter().use { writer -> writer.write(frozen) }
            model.event("Diagn\u00f3stico previo al selector exportado sin nombres ni direcciones Bluetooth")
        } catch (_: Exception) { model.event("No se pudo exportar el diagn\u00f3stico") }

    }
    pendingPeer?.let { peerId ->
        AlertDialog(
            onDismissRequest = { pendingPeer = null },
            title = { Text(stringResource(R.string.sonda_check_the_link_to_your_vehicle)) },
            text = { Text(stringResource(R.string.sonda_select_your_own_parked_vehicle_this_opens)) },
            confirmButton = { TextButton(onClick = { pendingPeer = null; model.inspect(peerId) }) { Text(stringResource(R.string.sonda_connect_to_my_vehicle)) } },
            dismissButton = { TextButton(onClick = { pendingPeer = null }) { Text(stringResource(R.string.sonda_mainactivity_cancel)) } }
        )
    }
    if (pendingAuthProbe) AuthProbeDialog(
        onConfirm = { pendingAuthProbe = false; model.network.probeAuthChannel() },
        onDismiss = { pendingAuthProbe = false }
    )
    if (pendingAuthExchange) AuthExchangeDialog(onSubmit = { pin -> pendingAuthExchange = false; model.sendExperimentalAuth(pin) },
        onDismiss = { pendingAuthExchange = false })
    if (showCaptureGuide) CaptureAppGuide(onContinue = {
        showCaptureGuide = false
        audioPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }, onDismiss = { showCaptureGuide = false })
    pendingConnect?.let {
        val detail = if (context.resources.configuration.locales[0].language != "en") connectionNotice else when (codeReadiness) {
            CodeReadiness.PREPARING -> stringResource(R.string.sonda_pin_preparing)
            CodeReadiness.ANONYMIZED_EXPERIMENT -> stringResource(R.string.sonda_pin_anonymous)
            CodeReadiness.READY -> stringResource(R.string.sonda_pin_ready)
            CodeReadiness.BLOCKED -> stringResource(R.string.sonda_pin_blocked)
            CodeReadiness.IDLE -> stringResource(R.string.sonda_wait_connection)
        }
        ConnectionCodeDialog(codeReadiness, detail, onSubmit = model::submitPin,
            onClose = { model.cancelPrepared() })
    }
    pendingRead?.let { peerId ->
        AlertDialog(onDismissRequest = { pendingRead = null },
            title = { Text(stringResource(R.string.sonda_read_diagnostics_from_my_vehicle)) },
            text = { Text(stringResource(R.string.sonda_read_only_help)) },
            confirmButton = { TextButton(onClick = {
                pendingRead = null
                if (model.network.hasPermissions()) model.prepareConnection(peerId, true)
                else { authorizedConnect = peerId to true; networkPermission.launch(model.network.requiredPermissions()) }
            }) { Text(stringResource(R.string.sonda_query_my_receiver)) } },
            dismissButton = { TextButton(onClick = { pendingRead = null }) { Text(stringResource(R.string.sonda_mainactivity_cancel)) } })
    }
    pendingUsb?.let { (id,bootstrap) ->
        AlertDialog(onDismissRequest = { pendingUsb = null },
            title = { Text(if (bootstrap) stringResource(R.string.sonda_experimental_usb_startup) else stringResource(R.string.sonda_open_usb_accessory)) },
            text = { Text(stringResource(if (bootstrap) R.string.sonda_usb_bootstrap_help else R.string.sonda_usb_passive_help)) },
            confirmButton = { TextButton(onClick = { pendingUsb = null; model.usb.request(id,bootstrap) }) { Text(stringResource(R.string.sonda_continue_with_my_vehicle)) } },
            dismissButton = { TextButton(onClick = { pendingUsb = null }) { Text(stringResource(R.string.sonda_mainactivity_cancel)) } })
    }
    // Re-read permissions and services when the owner comes back from Android's settings.
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycle.addObserver(observer); onDispose { lifecycle.removeObserver(observer) }
    }
    val linkPermissions = remember { (model.discovery.requiredPermissions() + model.network.requiredPermissions()).distinct().toTypedArray() }
    var specialGuide by remember { mutableStateOf<SpecialAccess.Kind?>(null) }
    val linkPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
    val otherPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
    // Re-checked on every return to this screen, so switching Bluetooth/Wi-Fi or granting a permission updates the list.
    val setup = remember(resumeTick, carMode, externalHeadunit, aaServer) {
        val activity = context as android.app.Activity
        PhoneReadiness.items(context, ReadinessActions(activity, { otherPermissionRequest.launch(it) }, { resumeTick++ },
            { kind -> if (SpecialAccess.restricted(context)) specialGuide = kind else SpecialAccess.openTarget(context, kind) }),
            carMode, externalHeadunit, model.discovery.hasPermissions() && model.network.hasPermissions()) {
            linkPermissionRequest.launch(linkPermissions)
        }
    }
    val streaming = videoStream.stage == "STREAMING"
    val connecting = !streaming && (negotiation.busy || network.busy || pendingConnect != null || videoStream.stage == "STARTING" ||
        state in setOf(ConnectionState.CONNECTING, ConnectionState.PAIRING, ConnectionState.NEGOTIATING,
            ConnectionState.AUTHENTICATING, ConnectionState.SESSION_ESTABLISHED, ConnectionState.PROJECTION_ACTIVE))
    val status = when {
        streaming -> HomeStatus(stringResource(if (carMode && externalHeadunit) R.string.sonda_aa_live else R.string.sonda_projecting),
            stringResource(R.string.sonda_frames_sent, videoStream.accessUnits), HomeTone.LIVE)
        videoStream.stage == "STARTING" && carMode && externalHeadunit ->
            HomeStatus(stringResource(R.string.sonda_starting_aa), stringResource(R.string.sonda_wait_first_aa_frame), HomeTone.BUSY)
        connecting -> HomeStatus(stringResource(R.string.sonda_connecting), stringResource(R.string.sonda_wait_connection), HomeTone.BUSY)
        scanning -> HomeStatus(stringResource(R.string.sonda_searching), stringResource(R.string.sonda_open_carlink), HomeTone.BUSY)
        headunitPreview && !aaVerified -> HomeStatus(stringResource(R.string.sonda_testing_phone),
            stringResource(R.string.sonda_testing_permissions), HomeTone.BUSY)
        probeRunning || headunitPreview -> HomeStatus(stringResource(R.string.sonda_local_test), stringResource(R.string.sonda_local_only), HomeTone.BUSY)
        negotiation.stage == BootstrapStage.ERROR -> HomeStatus(stringResource(R.string.sonda_connection_failed),
            if (connectionNotice == DIRECTED_ADVICE) stringResource(R.string.sonda_car_waits_for_other_phone)
            else when (negotiation.clientInfoFailure) {
                ClientInfoFailure.WRITE_UNCONFIRMED -> stringResource(R.string.sonda_ble_write_unconfirmed)
                ClientInfoFailure.REMOTE_CLOSED_AFTER_WRITE -> stringResource(R.string.sonda_ble_remote_closed_after_write)
                ClientInfoFailure.LINK_LOST_AFTER_WRITE -> stringResource(R.string.sonda_ble_link_lost_after_write)
                ClientInfoFailure.SERVER_INFO_TIMEOUT -> stringResource(R.string.sonda_ble_server_info_timeout)
                null -> stringResource(R.string.sonda_ble_exchange_failed)
            }, HomeTone.PROBLEM)
        state in setOf(ConnectionState.TIMEOUT, ConnectionState.AUTHENTICATION_FAILED, ConnectionState.TRANSPORT_ERROR,
            ConnectionState.PERMISSION_DENIED, ConnectionState.PROTOCOL_UNSUPPORTED) ->
            HomeStatus(stringResource(R.string.sonda_connection_failed), when {
                connectionNotice == DIRECTED_ADVICE -> stringResource(R.string.sonda_car_waits_for_other_phone)
                context.resources.configuration.locales[0].language == "es" -> connectionNotice
                else -> stringResource(R.string.sonda_see_diagnostics)
            }, HomeTone.PROBLEM)
        setup.any { !it.done && it.required } -> HomeStatus(stringResource(R.string.sonda_setup_needed),
            setup.filter { !it.done && it.required }.joinToString(", ") { it.title }, HomeTone.SETUP)
        else -> HomeStatus(stringResource(R.string.sonda_ready), stringResource(R.string.sonda_ready_detail), HomeTone.IDLE)
    }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var serverOffDialog by remember { mutableStateOf(false) }
    val appName = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }
    // Full version (with -alpha3 etc.) so the owner can tell which build is installed at a glance.
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HomeHeader(appName, version)
            if (languageActivity != null) TextButton(onClick = { chooseLanguage = true },
                enabled = !connecting && !streaming && !scanning && !operationBusy && !headunitPreview && !probeRunning) {
                Text(stringResource(R.string.sonda_language))
            }
            StatusCard(status, busy = connecting || scanning || headunitPreview)
            // First use of Android Auto on this phone: guided steps, ending with a real test here before the car.
            if (carMode && externalHeadunit && !aaVerified && !streaming && !connecting) {
                val steps = remember(resumeTick, headunitPreview, aaVerified) { AndroidAutoOnboarding.steps(context) }
                OnboardingCard(steps, testRunning = headunitPreview, onAction = { step ->
                    when (step) {
                        AndroidAutoOnboarding.Step.INSTALL -> AndroidAutoOnboarding.openStore(context)
                        AndroidAutoOnboarding.Step.TEST -> if (!headunitPreview) model.startHeadunitPreview(context)
                        else -> AndroidAutoOnboarding.openAndroidAuto(context)
                    }
                }, onConfirm = { step -> AndroidAutoOnboarding.confirm(context, step); resumeTick++ })
            }
            if (setup.any { !it.done }) SetupCard(setup)
            specialGuide?.let { kind -> RestrictedSettingsGuide(kind, onDismiss = { specialGuide = null; resumeTick++ },
                onTry = { SpecialAccess.openTarget(context, kind) },
                onAppInfo = { SpecialAccess.open(context, SpecialAccess.appInfo(context), android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }) }
            if (streaming || connecting) {
                PrimaryAction(stringResource(R.string.sonda_disconnect), Icons.Rounded.Close, danger = true, onClick = model::stop)
            } else {
                val startSearch = {
                    requestedIccoaOnly = true
                    if (model.discovery.hasPermissions()) model.scan() else permission.launch(model.discovery.requiredPermissions())
                }
                // No connection to Android Auto's head unit server before the search: a connection that closes at once
                // leaves it stuck ("Already connected" on the next real session; measured on a Galaxy S25, AA 18.1).
                PrimaryAction(stringResource(if (scanning) R.string.sonda_searching_short else R.string.sonda_search_car), Icons.Rounded.Search,
                    enabled = !scanning && !gattBusy && !probeRunning && !headunitPreview) {
                    // Known from Android Auto's own notification (no connection to the server): off means no picture.
                    if (carMode && externalHeadunit && ReceiverHost.serverReached?.invoke() == false) {
                        model.noteSetupBlocked("Search requested / Búsqueda solicitada",
                            "Búsqueda no iniciada: AionSonda detectó que el servidor de unidad principal de Android Auto no estaba disponible")
                        serverOffDialog = true
                    } else startSearch()
                }
                if (serverOffDialog) AlertDialog(onDismissRequest = { serverOffDialog = false },
                    icon = { Icon(Icons.Rounded.Warning, contentDescription = null) },
                    title = { Text(stringResource(R.string.sonda_server_start)) },
                    text = { Text(stringResource(R.string.sonda_server_help)) },
                    confirmButton = { Button(onClick = { serverOffDialog = false; AndroidAutoOnboarding.openAndroidAuto(context) }) { Text(stringResource(R.string.sonda_open_aa)) } },
                    // Safety valve: the notification is only a signal; the owner can always search if it is on.
                    dismissButton = { TextButton(onClick = { serverOffDialog = false; startSearch() }) { Text(stringResource(R.string.sonda_search_anyway)) } })
                candidates.forEach { device ->
                    ReceiverRow(device.name, enabled = !gattBusy && device.connectable != false) {
                        if (model.network.hasPermissions()) model.prepareConnection(device.id)
                        else { authorizedConnect = device.id to false; networkPermission.launch(model.network.requiredPermissions()) }
                    }
                }
                if (carMode && externalHeadunit && aaVerified) Text(stringResource(R.string.sonda_video_help),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (showAdvanced) R.string.sonda_hide_advanced else R.string.sonda_advanced))
            }
            if (showAdvanced) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (carMode && externalHeadunit && aaVerified) OutlinedButton(onClick = { model.resetAaOnboarding() },
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_show_android_auto_setup_again)) }
            Text(stringResource(R.string.sonda_internal_status, state.name), style = MaterialTheme.typography.titleSmall)
            Text(connectionNotice, style = MaterialTheme.typography.bodyMedium)
            if (network.stage == NetworkStage.CONNECTED && network.mode == org.aionlink.iccoa.NetworkMode.P2P) {
                Button(onClick = { pendingAuthExchange = true }, enabled = !authProbe.busy && !authExchange.busy) { Text(stringResource(R.string.sonda_try_experimental_authentication)) }
                OutlinedButton(onClick = { pendingAuthProbe = true }, enabled = !authProbe.busy && !authExchange.busy) { Text(stringResource(R.string.sonda_check_port_without_authenticating)) }
            }
            Text(stringResource(R.string.sonda_projection), style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { model.projection.quality.setCarMode(!carMode) }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (carMode) stringResource(R.string.sonda_mode_car_phone_screen_off) else stringResource(R.string.sonda_mode_mirror_phone_screen))
            }
            if (carMode) {
                if (!externalHeadunit) Text(stringResource(R.string.sonda_car_mode_help))
                OutlinedButton(onClick = {
                    if (SpecialAccess.restricted(context)) specialGuide = SpecialAccess.Kind.NOTIFICATIONS else SpecialAccess.openTarget(context, SpecialAccess.Kind.NOTIFICATIONS)
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (CarInfoListener.granted(context)) stringResource(R.string.sonda_music_and_navigation_access_granted) else stringResource(R.string.sonda_allow_music_and_navigation_notification_access))
                }
            } else Text(stringResource(R.string.sonda_allow_screen_capture_before_connecting_video_starts))
            Button(onClick = { audioPermission.launch(android.Manifest.permission.RECORD_AUDIO) }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) { Text(if (carMode) stringResource(R.string.sonda_prepare_aionlink_audio_optional) else stringResource(R.string.sonda_prepare_screen_and_audio_capture)) }
            if (carMode) {
                OutlinedButton(onClick = { model.projection.quality.setExternalHeadunit(!externalHeadunit) },
                    enabled = videoStream.stage != "STREAMING" && videoStream.stage != "STARTING", modifier = Modifier.fillMaxWidth()) {
                    Text(if (externalHeadunit) stringResource(R.string.sonda_next_connection_android_auto) else stringResource(R.string.sonda_next_connection_aionlink_dashboard))
                }
                if (externalHeadunit) {
                    Text(stringResource(R.string.sonda_bridge_help))
                    OutlinedButton(onClick = { model.event(model.projection.showHeadunitOnCarDisplay(context)) },
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_retry_android_auto)) }
                    OutlinedButton(onClick = { if (headunitPreview) model.stopHeadunitPreview() else model.startHeadunitPreview(context) },
                        enabled = videoStream.stage != "STREAMING" && videoStream.stage != "STARTING", modifier = Modifier.fillMaxWidth()) {
                        Text(if (headunitPreview) stringResource(R.string.sonda_stop_local_android_auto_test) else stringResource(R.string.sonda_test_android_auto_on_the_phone))
                    }
                    if (headunitPreview) OutlinedButton(onClick = { model.testHeadunitKey() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sonda_test_steering_wheel_button_next_track))
                    }
                }
            }
            Text("Android Auto", style = MaterialTheme.typography.titleMedium)
            if (OpenHeadunit.installed(context)) {
                Text(stringResource(R.string.sonda_preview_help))
                OutlinedButton(onClick = { model.event(OpenHeadunit.startSelfMode(context)) }, enabled = !carMode,
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_open_android_auto_self_mode)) }
            }
            OutlinedButton(onClick = { model.projection.quality.setHigh(!highQuality) }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (highQuality) stringResource(R.string.sonda_video_quality_high_car_display_resolution) else stringResource(R.string.sonda_video_quality_compatible))
            }
            if (Build.VERSION.SDK_INT >= 34) {
                OutlinedButton(onClick = { showCaptureGuide = true }, enabled = !probeRunning, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_share_one_app_experimental)) }
            }
            Text("Captura: ${captureObservation.stage} • visibilidad: ${captureObservation.visible?.toString() ?: "desconocida"}")
            OutlinedButton(onClick = {
                if (SpecialAccess.restricted(context)) specialGuide = SpecialAccess.Kind.ACCESSIBILITY else SpecialAccess.openTarget(context, SpecialAccess.Kind.ACCESSIBILITY)
            }, modifier = Modifier.fillMaxWidth()) { Text(if (TouchInjectionService.instance == null) stringResource(R.string.sonda_car_touchscreen_is_off_enable_it_in) else stringResource(R.string.sonda_car_touchscreen_is_active)) }
            Button(onClick = { context.startActivity(Intent(context, CarLauncherActivity::class.java)) },
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_open_launcher_and_choose_apps)) }
            OutlinedButton(onClick = { model.savings.setLauncher(!carLauncher) },
                modifier = Modifier.fillMaxWidth()) { Text(if (carLauncher) stringResource(R.string.sonda_launch_apps_when_aionlink_starts_in_the) else stringResource(R.string.sonda_launcher_off_screen_sharing_only)) }
            OutlinedButton(onClick = {
                if (forceLandscape || model.savings.canWrite) model.savings.setLandscape(!forceLandscape)
                else context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (forceLandscape) stringResource(R.string.sonda_force_landscape_while_projecting_on) else stringResource(R.string.sonda_force_landscape_while_projecting_off)) }
            OutlinedButton(onClick = {
                if (minBrightness || model.savings.canWrite) model.savings.setEnabled(!minBrightness)
                else context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (minBrightness) stringResource(R.string.sonda_minimum_brightness_while_projecting_on) else stringResource(R.string.sonda_minimum_brightness_while_projecting_off)) }
            OutlinedButton(onClick = { if (probeRunning) model.stopDisplayProbe() else model.startDisplayProbe() },
                modifier = Modifier.fillMaxWidth()) { Text(if (probeRunning) stringResource(R.string.sonda_stop_local_test) else stringResource(R.string.sonda_local_test_app_drawing_up_to_min)) }
            OutlinedButton(onClick = { model.startVirtualDisplayProbe() }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_local_test_virtual_display_with_phone_screen)) }
            Text(stringResource(R.string.sonda_lab_help))
            if (probeRunning) Text(stringResource(R.string.sonda_lab_running))
            Text("Táctil: ${if (TouchInjectionService.instance != null) "servicio activo" else "servicio no activado"} • UIBC ${touchState.stage} • eventos ${touchState.events} • aplicados ${touchState.injected}")
            Text("CONTROL: ${controlChannel.stage} • recibidos ${controlChannel.received} • heartbeats ${controlChannel.heartbeatsReceived}/${controlChannel.heartbeatsSent}")
            Text(auxiliary)
            Text("RTSP: ${rtspSession.stage} ${rtspSession.detail}")
            Text("Vídeo: ${videoStream.stage} ${videoStream.detail} • ${videoStream.accessUnits} cuadros • ${videoStream.datagrams} RTP")
            Text("Audio: ${videoStream.audio} • ${videoStream.audioFrames} tramas AAC")
            Text("Canal AUTH: ${authProbe.stage} • ${authProbe.detail}")
            Text("Solicitud AUTH: ${authExchange.stage} • ${authExchange.detail}")
            Text(stringResource(R.string.sonda_find_iccoa_receiver), style = MaterialTheme.typography.titleLarge)
            Button(onClick = { requestedIccoaOnly = true; if (model.discovery.hasPermissions()) model.scan() else permission.launch(model.discovery.requiredPermissions()) }, enabled = !scanning && !gattBusy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_find_iccoa_carlink)) }
            if (scanning) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.sonda_searching_for_seconds)) }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.sonda_candidate_count, candidates.size), style = MaterialTheme.typography.titleLarge)
                    if (candidates.isEmpty()) Text(if (scanning) stringResource(R.string.sonda_waiting_for_receiver_advertisements) else stringResource(R.string.sonda_no_iccoa_receiver_found_open_iccoa_in))
                    candidates.forEach { device ->
                        Text(device.name, style = MaterialTheme.typography.titleMedium)
                        Text("${device.transport} | RSSI ${device.rssi ?: "?"} | ID ${device.id}")
                        Text(stringResource(R.string.sonda_compatible_uuid_observed_vehicle_identity_is_unconfirmed))
                        Button(onClick = {
                            if (model.network.hasPermissions()) model.prepareConnection(device.id)
                            else { authorizedConnect = device.id to false; networkPermission.launch(model.network.requiredPermissions()) }
                        }, enabled = !gattBusy && device.connectable != false, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_prepare_normal_connection)) }
                        OutlinedButton(onClick = { pendingPeer = device.id }, enabled = !gattBusy && device.connectable != false, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sonda_check_ble_services_only)) }
                        if (device.connectable == false) Text(stringResource(R.string.sonda_the_current_advertisement_does_not_allow_ble))
                        TextButton(onClick = { pendingRead = device.id }, enabled = !gattBusy && device.connectable != false) { Text(stringResource(R.string.sonda_experimental_read_without_a_pin)) }
                        HorizontalDivider()
                    }
                }
            }
            Text(stringResource(R.string.sonda_ble_stage, inspection.stage.name))
            Text(stringResource(R.string.sonda_ble_network, negotiation.stage.name, network.stage.name), style = MaterialTheme.typography.titleMedium)
            Text(negotiation.message)
            Text(network.message)
            if (negotiation.busy || network.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (operationBusy) Text(stringResource(R.string.sonda_wait_for_the_result_before_saving_diagnostics))
            OutlinedButton(onClick = model::stop) { Text(stringResource(R.string.sonda_stop_search_or_connection)) }
            OutlinedButton(onClick = { requestedIccoaOnly = false; if (model.discovery.hasPermissions()) model.scan(false) else permission.launch(model.discovery.requiredPermissions()) }, enabled = !scanning && !gattBusy) { Text(stringResource(R.string.sonda_general_bluetooth_classic_and_ble_scan)) }
            TextButton(onClick = { showOthers = !showOthers }) {
                Text(stringResource(if (showOthers) R.string.sonda_hide_others else R.string.sonda_show_others, devices.size - candidates.size))
            }
            if (showOthers) devices.filter { it.recognizedServices.isEmpty() }.forEach { device ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text("${device.transport} | ID ${device.id} | RSSI ${device.rssi ?: "?"}")
                    Text(stringResource(R.string.sonda_no_iccoa_uuid))
                    if (device.transport == "BLE") OutlinedButton(onClick = { pendingPeer = device.id }, enabled = !gattBusy && device.connectable != false) { Text(stringResource(R.string.sonda_ble_check)) }
                } }
            }
            OutlinedButton(enabled = !operationBusy, onClick = { if (model.captureExport()) export.launch(diagnosticFileName(context)) }) { Text(stringResource(R.string.sonda_save_diagnostics)) }
            Text(stringResource(R.string.sonda_wired_connection), style = MaterialTheme.typography.titleLarge)
            Text("USB: ${cable.stage} • Accesorios AOA: ${cable.accessories.size}")
            Text("Alimentación reportada USB: ${cable.usbPower} • Dispositivos modo host: ${cable.hostDevices}")
            OutlinedButton(onClick = model.usb::refresh) { Text(stringResource(R.string.sonda_refresh_usb)) }
            if (cable.accessories.isEmpty()) Text(stringResource(R.string.sonda_usb_wait))
            cable.accessories.forEach { accessory ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(accessory.label)
                    Text("ID temporal ${accessory.id} • Permiso: ${accessory.permission}")
                    OutlinedButton(onClick = { pendingUsb = accessory.id to false }, enabled = !cable.busy) { Text(stringResource(R.string.sonda_open_usb_and_observe)) }
                    if (accessory.observedIccoa) OutlinedButton(onClick = { pendingUsb = accessory.id to true }, enabled = !cable.busy) { Text(stringResource(R.string.sonda_start_usb_channels_experimental)) }
                } }
            }
            if (cable.busy) OutlinedButton(onClick = { model.usb.stop("Cancelado por el usuario") }) { Text(stringResource(R.string.sonda_close_usb)) }
            Text("USB: ${cable.bytesRead} bytes recibidos; ${cable.frames} frames; ${cable.requestsSent} solicitudes enviadas")
            cable.message?.let { Text(it) }
            Text(stringResource(R.string.sonda_iccoa_connection), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.sonda_gatt_stage, inspection.stage.name))
            if (inspection.stage == GattStage.INSPECTED) {
                Text("Enlace BLE comprobado y cerrado. Servicios: ${inspection.serviceCount}. UnionShare presente: ${inspection.unionSharePresent}.")
                inspection.knownCharacteristics.forEach { Text("${it.uuid} • propiedades ${it.properties}", style = MaterialTheme.typography.bodySmall) }
                Text("Negociación ICCOA pendiente. Esta inspección no habilita proyección.")
            }
            inspection.error?.let { Text(it) }
            Text("Objetivo: interfaz propia sobre ICCOA. Puente Android Auto y Huawei Car sin implementar; CarbitLink no identificado en este vehículo.")
            Text("Perfil de investigación: ${VehicleProfiles.aionI60.brand} ${VehicleProfiles.aionI60.model} — NOT YET VERIFIED")
            Text(stringResource(R.string.sonda_diagnostics), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.sonda_journal_help))
            Text("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nPermisos concedidos: ${model.discovery.hasPermissions()}\nTransporte: descubrimiento Classic/BLE; sin canal de sesión")
            OutlinedButton(enabled = !operationBusy, onClick = { if (model.captureExport()) export.launch(diagnosticFileName(context)) }) {
                Text(stringResource(R.string.sonda_export))
            }
            events.takeLast(20).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** e.g. aionsonda-diagnostico-1.0.0-alpha3-20261130-0405.txt: the installed version and local time, set automatically. */
internal fun diagnosticFileName(context: android.content.Context): String {
    val app = context.applicationInfo.loadLabel(context.packageManager).toString()
        .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "aionlink" }
    val version = try { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() } catch (_: Exception) { "" }
        .replace(Regex("[^A-Za-z0-9._-]+"), "-").ifEmpty { "sin-version" }
    val time = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
    return "$app-diagnostico-$version-$time.txt"
}

/** The car only accepts the phone it last connected to (seen in its advertisement); nothing in ClientInfo can change that. */
internal const val DIRECTED_ADVICE = "El coche está esperando reconectar con OTRO teléfono que ya usó CarLink, y rechaza " +
    "cualquier otro. En la pantalla del coche: pulsa «Cancelar» (no «Reconectar»), entra en los ajustes de CarLink y " +
    "borra los teléfonos guardados o elige conectar un teléfono nuevo. Después vuelve a pulsar «Buscar mi coche»"
