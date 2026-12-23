package com.julian.panicbutton

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.location.LocationManager
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.provider.ContactsContract
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.julian.panicbutton.ble.BleScanner
import com.julian.panicbutton.ble.ButtonHealthPolicy
import com.julian.panicbutton.ble.PanicDeviceRegistry
import com.julian.panicbutton.ble.ShellyBeaconConfigurator
import com.julian.panicbutton.ble.ShellyFindMyDevice
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.companion.CompanionSupport
import com.julian.panicbutton.databinding.ActivityMainBinding
import com.julian.panicbutton.model.PanicContact
import com.julian.panicbutton.service.PanicService
import com.julian.panicbutton.sms.AlertMessage
import com.julian.panicbutton.sms.ContactWelcomeSms
import com.julian.panicbutton.sms.SmsSender
import com.julian.panicbutton.alert.AlertRecord
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.setup.SettingsActivity
import com.julian.panicbutton.setup.SetupChecks
import com.julian.panicbutton.telecom.CallCascade

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var store: SettingsStore
    private val handler = Handler(Looper.getMainLooper())
    private var hold: Runnable? = null
    private var holdFired = false
    private var pendingAction: String? = null
    private var addButtonDialog: AlertDialog? = null
    private var addButtonWatch: Runnable? = null
    private var lastDeviceRefreshWall = 0L
    private var pendingCompanionAddress: String? = null
    private var companionPromptShown = false
    private var shellyMaintenanceActive = false
    private var beaconConfigurator: ShellyBeaconConfigurator? = null
    private var shellyLocator: ShellyFindMyDevice? = null
    private val companionAssociation = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val address = pendingCompanionAddress
        pendingCompanionAddress = null
        if (address == null) return@registerForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            finishCompanionAssociation(address, 0)
        } else {
            store.status = "Asociación Android cancelada. El botón sigue autorizado, pero sin el refuerzo de presencia del sistema."
            renderDevices()
        }
    }
    private val enhancementPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.isNotEmpty()) store.log("Permisos de mejoras v1.2.0: " + granted.entries.joinToString(" · ") {
            "${it.key.removePrefix("android.permission.")} ${if (it.value) "concedido" else "pendiente"}"
        })
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val action = pendingAction
        pendingAction = null
        if (action != null) execute(action)
    }
    private val contactPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                ),
                null, null, null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) error("No se pudo leer el contacto seleccionado")
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val normalizedIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
                val pickedName = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else ""
                val normalized = if (normalizedIndex >= 0) cursor.getString(normalizedIndex).orEmpty() else ""
                val pickedPhone = normalized.ifBlank { cursor.getString(numberIndex).orEmpty() }
                contactDialog(null, pickedName, pickedPhone)
            } ?: error("El proveedor de contactos no devolvió datos")
        }.onFailure {
            Toast.makeText(this, "No se pudo importar el contacto. Puedes introducirlo manualmente.", Toast.LENGTH_LONG).show()
            contactDialog(null)
        }
    }
    private val refresh = object : Runnable {
        override fun run() {
            binding.statusText.text = store.status
            binding.locationText.text = store.locationStatus + if (!PanicService.tracking) "\nÚltimo resultado, no seguimiento en vivo." else ""
            binding.smsPreview.text = store.preview
            binding.logText.text = store.logs().take(16).joinToString("\n").ifEmpty { "Sin eventos" }
            binding.panicButton.text = if (PanicService.armed) "MANTENER PARA PEDIR AYUDA" else "MANTENER PARA PRUEBA COMPLETA"
            binding.modeText.text = titled(if (store.monitoringEnabled) {
                "Vigilancia real\nUna pulsación del botón envía la ALERTA: SMS, ubicación y llamadas."
            } else {
                "Modo prueba\nSMS, ubicación y llamadas son reales, pero los SMS dicen que NO es una emergencia."
            })
            binding.armButton.text = if (store.monitoringEnabled) "DESACTIVAR VIGILANCIA REAL" else "ACTIVAR VIGILANCIA REAL"
            val alert = runCatching { AlertStore(this@MainActivity).load() }.getOrNull()
            val cancellableAlert = alert?.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED")
            when {
                cancellableAlert -> {
                    binding.cancelButton.visibility = View.VISIBLE
                    binding.cancelButton.text = if (alert?.test == true) "CANCELAR PRUEBA ACTIVA" else "CANCELAR ALERTA ACTIVA"
                    styleCancelButton(true)
                }
                else -> binding.cancelButton.visibility = View.GONE
            }
            binding.deliveryText.text = alert?.let { a ->
                val phase=when {
                    a.status=="OPEN" && a.automating(this@MainActivity) -> "fase completa"
                    a.status=="OPEN" && a.tracking(this@MainActivity) -> "seguimiento de ubicación"
                    a.status=="AUTO_FINISHED" -> "finalizada automáticamente"
                    a.status=="CANCELLED" -> "cancelada"
                    else -> a.status.lowercase()
                }
                val activationTimes=a.triggerHistory.mapNotNull { item ->
                    item.substringBefore('|').toLongOrNull()?.let { relativeAge ->
                        java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(a.createdWall+relativeAge))
                    }
                }.joinToString(", ")
                val activationSummary="Activaciones: ${1+a.retriggerCount}" + (if(activationTimes.isNotEmpty()) " · $activationTimes" else "") +
                    (if(a.acknowledged) "\nAtendida: ${a.acknowledgedBy} ha dicho que va · sin más llamadas automáticas" else "")
                "Alerta · ${a.latestSource} · $phase\n$activationSummary\n" + a.contacts.joinToString("\n") { c ->
                    val jobs = a.sms.filter { it.phone == c.phone }
                    "${c.name} · primer aviso: ${jobs.firstOrNull()?.detail ?: "Aviso pendiente"}" +
                        if (jobs.size > 1) "\nÚltimo aviso: ${jobs.last().detail}" else ""
                }
            } ?: "Aún no hay avisos reales"
            renderCriticalSetupStatus()
            binding.addDeviceButton.isEnabled = !store.monitoringEnabled && !PanicService.simulatingNow
            if (!store.monitoringEnabled && !PanicService.simulatingNow && !shellyMaintenanceActive && store.activeDeviceIds().isNotEmpty() && SetupChecks.bluetoothPermissions(this@MainActivity) && !BleScanner.registeredInProcess) {
                BleScanner(this@MainActivity).start(true).onFailure { store.scanIssue = it.message ?: "Error de escucha Bluetooth en modo prueba" }
            }
            val nowWall=System.currentTimeMillis()
            if(nowWall-lastDeviceRefreshWall>=30_000L) { lastDeviceRefreshWall=nowWall; renderDevices() }
            binding.addContactButton.isEnabled = !store.monitoringEnabled && !PanicService.simulatingNow
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val system = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(system.left, system.top, system.right, system.bottom)
            insets
        }
        store = SettingsStore(this)
        runCatching { com.julian.panicbutton.setup.SimSelection.pinDefaults(this) }
        binding.versionText.text = "Versión ${BuildConfig.VERSION_NAME}"
        if (!store.monitoringEnabled && !PanicService.simulatingNow) store.status = "Modo PRUEBA. Una pulsación iniciará SMS, ubicación y llamadas reales etiquetadas como PRUEBA."
        styleCancelButton(true)
        bindActions()
        renderContacts()
        renderDevices()
    }

    override fun onStart() {
        super.onStart()
        if (store.monitoringEnabled && !PanicService.running) startAction(PanicService.RESTORE)
        runCatching { CompanionSupport.ensureObservingAuthorized(this) }
        trySendPendingWelcomeSms(showFeedback = false)
        handler.post(refresh)
        handler.postDelayed({ maybeOfferCompanionReinforcement() }, 900L)
        handler.postDelayed({ if (!isFinishing) requestEnhancementPermissionsOnce() }, 1_500L)
        // v1.4.0: offer an official update (never during an active alert).
        val fromUpdateNotification = intent.getBooleanExtra(com.julian.panicbutton.update.UpdateChecker.EXTRA_SHOW_UPDATE, false)
        intent.removeExtra(com.julian.panicbutton.update.UpdateChecker.EXTRA_SHOW_UPDATE)
        handler.postDelayed({ if (!isFinishing) com.julian.panicbutton.update.UpdateUi.maybeOffer(this, force = fromUpdateNotification) }, 2_500L)
        handleIntentAction(intent)
        val section = intent.getStringExtra("section")
        if (section != null) {
            val target = if (section == "contacts") binding.contactContainer else if (section == "devices") binding.deviceContainer else null
            target?.post { target.requestRectangleOnScreen(android.graphics.Rect(0, 0, target.width, target.height), true) }
            intent.removeExtra("section")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentAction(intent)
    }

    private fun handleIntentAction(incoming: Intent) {
        if(incoming.action!=PanicService.CONFIRM_CANCEL) return
        val expectedId=incoming.getStringExtra(PanicService.EXTRA_ALERT_ID)
        // Consume the action before showing the dialog so rotation/resume cannot show it twice.
        incoming.action=null
        incoming.removeExtra(PanicService.EXTRA_ALERT_ID)
        val alert=runCatching { AlertStore(this).load() }.getOrNull()
        if(expectedId.isNullOrBlank() || alert==null || alert.id!=expectedId || alert.status !in setOf("COUNTDOWN","OPEN","UNRESOLVED")) {
            Toast.makeText(this,"Esa alerta ya no está activa. No se ha cancelado ninguna emergencia.",Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(if (alert.test) "¿Cancelar la prueba activa?" else "¿Cancelar la alerta activa?")
            .setMessage("Se detendrán los avisos pendientes y el seguimiento. Los SMS ya enviados y una llamada que ya esté abierta no pueden retirarse.")
            .setNegativeButton("No",null)
            .setPositiveButton("Sí, cancelar") { _,_-> PanicService.control(this,PanicService.CANCEL,expectedId) }
            .show()
    }

    override fun onStop() {
        cancelHold()
        cancelAddButtonSession(stopScan = true)
        if (!store.monitoringEnabled && !shellyMaintenanceActive) runCatching { BleScanner(this).stop() }
        handler.removeCallbacks(refresh)
        super.onStop()
    }

    override fun onDestroy() {
        beaconConfigurator?.cancel()
        beaconConfigurator = null
        shellyLocator?.cancel()
        shellyLocator = null
        super.onDestroy()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun bindActions() {
        binding.panicButton.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!PanicService.simulatingNow) {
                        holdFired = false
                        cancelHold()
                        view.parent.requestDisallowInterceptTouchEvent(true)
                        store.status = "Mantén pulsado 2 segundos…"
                        hold = Runnable {
                            holdFired = true
                            requestAction(if (PanicService.armed) PanicService.TRIGGER else PanicService.SIMULATE)
                        }.also { handler.postDelayed(it, 2_000) }
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.x < 0 || event.y < 0 || event.x > view.width || event.y > view.height) cancelHold()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelHold()
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    if (!holdFired && !PanicService.simulatingNow) store.status = "Sin activación. Mantén el botón 2 segundos."
                    true
                }
                else -> true
            }
        }
        // Accessible click / keyboard path requires confirmation, never accidental sending.
        binding.panicButton.setOnClickListener {
            if (PanicService.armed) {
                AlertDialog.Builder(this).setTitle("¿Iniciar alerta real?")
                    .setMessage("Se enviarán SMS y se realizarán llamadas reales según la configuración.")
                    .setNegativeButton("Cancelar", null).setPositiveButton("Iniciar ALERTA") { _, _ -> requestAction(PanicService.TRIGGER) }.show()
            } else {
                requestAction(PanicService.SIMULATE)
            }
        }
        binding.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.findDeviceButton.setOnClickListener { locateDeviceFromHome() }
        binding.cancelButton.setOnClickListener {
            val alert = runCatching { AlertStore(this).load() }.getOrNull()
            if (alert != null && alert.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED")) {
                AlertDialog.Builder(this)
                    .setTitle(if (alert.test) "¿Cancelar la prueba activa?" else "¿Cancelar la alerta activa?")
                    .setMessage("Se detendrán los avisos pendientes y el seguimiento. Los SMS ya enviados y una llamada que ya esté abierta no pueden retirarse.")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Sí, cancelar") { _, _ -> sendControl(PanicService.CANCEL,alert.id) }
                    .show()
            } else {
                sendControl(PanicService.CANCEL)
            }
        }
        binding.armButton.setOnClickListener {
            if (store.monitoringEnabled) confirmDisarm()
            else if (!PanicService.simulatingNow) requestAction(PanicService.ARM)
        }
        binding.addContactButton.setOnClickListener { chooseContactSource() }
        binding.addDeviceButton.setOnClickListener { requestAction("addDevice") }
    }

    private fun styleCancelButton(alertMode: Boolean) {
        val color = ContextCompat.getColor(this, if (alertMode) R.color.panic_green else R.color.panic_neutral)
        binding.cancelButton.backgroundTintList = ColorStateList.valueOf(color)
        binding.cancelButton.setTextColor(Color.WHITE)
        binding.cancelButton.strokeWidth = 0
        binding.cancelButton.contentDescription = if (alertMode) "Cancelar la alerta activa" else "Cancelar la prueba en curso"
    }

    /** v1.5.0: contacts and buttons render as quiet list rows inside one card, not loose buttons. */
    private fun listRow(button: MaterialButton, divider: Boolean): MaterialButton = button.apply {
        val px = resources.displayMetrics.density
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
        rippleColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.hairline))
        gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        isAllCaps = false; textSize = 15f; letterSpacing = 0f
        typeface = android.graphics.Typeface.DEFAULT
        setLineSpacing(0f, 1.15f)
        cornerRadius = 0; strokeWidth = 0; insetTop = 0; insetBottom = 0; elevation = 0f
        minHeight = (56 * px).toInt()
        setPadding((18 * px).toInt(), (12 * px).toInt(), (18 * px).toInt(), (12 * px).toInt())
        if (divider) {
            val line = android.graphics.drawable.ShapeDrawable().apply { paint.color = ContextCompat.getColor(this@MainActivity, R.color.hairline) }
            foreground = android.graphics.drawable.LayerDrawable(arrayOf(line)).apply {
                setLayerInset(0, (18 * px).toInt(), 0, (18 * px).toInt(), 0)
                setLayerHeight(0, px.toInt().coerceAtLeast(1))
                setLayerGravity(0, android.view.Gravity.TOP or android.view.Gravity.FILL_HORIZONTAL)
            }
        }
    }

    /** First line in medium weight: "Modo prueba" / "Vigilancia real" reads as a title. */
    private fun titled(value: String): CharSequence {
        val end = value.indexOf("\n").takeIf { it > 0 } ?: return value
        return android.text.SpannableString(value).apply {
            setSpan(android.text.style.TypefaceSpan("sans-serif-medium"), 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.RelativeSizeSpan(1.2f), 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun emptyRow(message: String) = TextView(this).apply {
        val px = resources.displayMetrics.density
        text = message; textSize = 15f
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink_soft))
        setPadding((18 * px).toInt(), (14 * px).toInt(), (18 * px).toInt(), (14 * px).toInt())
    }

    private fun cancelHold() { hold?.let { handler.removeCallbacks(it) }; hold = null }
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun requestAction(action: String) {
        if (action in setOf(PanicService.ARM, PanicService.TRIGGER, PanicService.RESTORE)) { execute(action); return }
        val required = mutableListOf<String>()
        if (action == "addDevice" && Build.VERSION.SDK_INT >= 31) {
            required += Manifest.permission.BLUETOOTH_SCAN
            required += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            required += Manifest.permission.ACCESS_COARSE_LOCATION
            required += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (required.any { !granted(it) }) {
            pendingAction = action
            required.forEach { store.markAsked(it) }
            permissions.launch(required.toTypedArray())
        } else execute(action)
    }

    private fun execute(action: String) {
        if (action == PanicService.TRIGGER && store.monitoringEnabled) { startAction(action); return }
        if (action == "addDevice") {
            startAddButtonSession()
            return
        }
        if (action == PanicService.ARM) {
            val contacts = store.contacts().filter { it.enabled }.mapNotNull { c ->
                AlertMessage.normalizePhone(c.phone)?.let { c.copy(phone = it) }
            }.distinctBy { it.phone }
            if (contacts.isEmpty()) { store.status = "Añade al menos un destinatario real."; return }
            val issues = mutableListOf<String>()
            SmsSender.problem(this)?.let { issues.add(it) }
            if (!SetupChecks.bluetoothPermissions(this)) issues.add("Concede Dispositivos cercanos para vigilar el botón")
            if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) issues.add("Activa las notificaciones de Alerta BLE")
            if (store.callsEnabled) CallCascade.problem(this)?.let { issues.add(it) }
            if (issues.isNotEmpty()) { settingsDialog(issues.joinToString("\n")); return }
            val degraded = mutableListOf<String>()
            if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) degraded.add("Sin permiso de ubicación precisa")
            if (Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) degraded.add("Ubicación tras reinicio del servicio sin configurar")
            if (SetupChecks.bluetoothOn(this) != true) degraded.add("Bluetooth apagado o no comprobado")
            if (store.activeDeviceIds().isEmpty()) degraded.add("Sin botón autorizado y activo. Podrás probar desde la pantalla")
            if (getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) != true) degraded.add("Batería todavía optimizada. La recuperación puede quedar bloqueada")
            val calls = if (store.callsEnabled) "También se solicitarán llamadas REALES en orden durante ${store.callRounds} ronda${if(store.callRounds==1) "" else "s"}. La aplicación Teléfono habitual gestionará cada llamada; Alerta BLE esperará a que termine y seguirá con el siguiente contacto, incluso si respondió una persona o un buzón." else "Las llamadas están desactivadas."
            AlertDialog.Builder(this).setTitle("Activar vigilancia y avisos reales")
                .setMessage("Se enviará el aviso inicial a todos estos teléfonos, y después la ubicación disponible.\n\n" +
                    contacts.joinToString("\n") { "${it.name} · ${it.phone}" } +
                    "\n\n$calls Los SMS y reintentos pueden tener coste. Se usarán las SIM seleccionadas. " +
                    (if (store.autoAnswerEnabled) "Durante los 30 minutos siguientes a cada pulsación, las llamadas entrantes se contestan solas en altavoz. "
                        else "Las llamadas entrantes se contestan manualmente desde tu aplicación Teléfono habitual. ") +
                    "La alerta empieza sin cuenta atrás. ${if(store.voiceEnabled) "El móvil intentará confirmar por voz. " else ""}" +
                    "Los mensajes llevarán ALERTA porque estás activando la vigilancia real." +
                    if (degraded.isEmpty()) "" else "\n\nAdvertencias pendientes (la activación sigue siendo REAL)\n" + degraded.joinToString("\n"))
                .setNegativeButton("Revisar configuración") { _, _ -> startActivity(Intent(this, SettingsActivity::class.java)) }
                .setPositiveButton("ACTIVAR VIGILANCIA Y AVISOS") { _, _ ->
                    store.smsConsent = true
                    startAction(PanicService.ARM)
                }.show()
        } else if (action == PanicService.SIMULATE) {
            startFullTest()
        } else {
            if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION)) { settingsDialog("Concede Ubicación para esta prueba."); return }
            startAction(action)
        }
    }

    private fun startFullTest() {
        val contacts = store.contacts().filter { it.enabled }.mapNotNull { c ->
            AlertMessage.normalizePhone(c.phone)?.let { c.copy(phone = it) }
        }.distinctBy { it.phone }
        if (contacts.isEmpty()) { store.status = "Añade al menos un destinatario real para realizar la prueba completa."; return }
        val issues = mutableListOf<String>()
        SmsSender.problem(this)?.let { issues.add(it) }
        if (store.callsEnabled) CallCascade.problem(this)?.let { issues.add(it) }
        if (issues.isNotEmpty()) { settingsDialog(issues.joinToString("\n")); return }
        val calls = if (store.callsEnabled) {
            "También se realizarán llamadas REALES a todos los contactos durante ${store.callRounds} ronda${if (store.callRounds == 1) "" else "s"}."
        } else "Las llamadas están desactivadas."
        AlertDialog.Builder(this)
            .setTitle("Iniciar PRUEBA completa")
            .setMessage(
                "Esta prueba utiliza la misma cadena técnica que una emergencia. Se enviarán SMS REALES, se obtendrá y enviará ubicación REAL y $calls\n\n" +
                    "Los SMS indicarán claramente: PRUEBA · NO ES UNA EMERGENCIA.\n\n" +
                    contacts.joinToString("\n") { "${it.name} · ${it.phone}" }
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("INICIAR PRUEBA") { _, _ -> startAction(PanicService.SIMULATE) }
            .show()
    }

    private fun startAction(action: String) {
        if (PanicService.simulatingNow && action !in setOf(PanicService.CANCEL, PanicService.DISARM, PanicService.RESTORE)) return
        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, PanicService::class.java)
                .setAction(action).putExtra(PanicService.EXTRA_SOURCE, "Botón de pantalla").putExtra(PanicService.VISIBLE, true))
        }.onFailure { store.status = "No se pudo iniciar. Abre la app y revisa permisos (${it.javaClass.simpleName})." }
    }
    /**
     * v1.2.0: switching surveillance off is never a single accidental tap. With an active alert
     * the dialog says plainly that it will be cancelled and the contacts told so.
     */
    private fun confirmDisarm() {
        val alert = runCatching { AlertStore(this).load() }.getOrNull()
            ?.takeIf { it.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED") }
        val guardian = com.julian.panicbutton.guardian.GuardianNotifier.configuredPhones(store).isNotEmpty()
        val message = buildString {
            append("Los botones dejarán de enviar avisos hasta que vuelvas a activar la vigilancia.")
            if (alert != null) append("\n\nHay una ${if (alert.test) "prueba" else "ALERTA"} activa: se cancelará" +
                if (store.cancelNoticeEnabled) " y se avisará a los contactos de la cancelación." else ".")
            if (guardian) append("\n\nSe avisará por SMS a los contactos que reciben los mensajes de estado.")
        }
        AlertDialog.Builder(this)
            .setTitle(if (alert != null && !alert.test) "¿Desactivar y cancelar la alerta?" else "¿Desactivar la vigilancia?")
            .setMessage(message)
            .setNegativeButton("No, mantener", null)
            .setPositiveButton("Sí, desactivar") { _, _ ->
                store.smsConsent = false
                sendControl(PanicService.DISARM)
            }
            .show()
    }

    /** v1.2.0: ask once for the enhancement permissions; Android grants them silently when the Phone/SMS groups are already allowed. */
    private fun requestEnhancementPermissionsOnce() {
        val wanted = buildList {
            if (store.autoAnswerEnabled) add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (store.smsAckEnabled) add(Manifest.permission.RECEIVE_SMS)
        }.filter { !SetupChecks.has(this, it) && !store.asked(it) }
        if (wanted.isEmpty()) return
        wanted.forEach { store.markAsked(it) }
        runCatching { enhancementPermissions.launch(wanted.toTypedArray()) }
    }

    private fun sendControl(action: String, expectedAlertId: String? = null) {
        PanicService.control(this, action, expectedAlertId)
    }
    private fun settingsDialog(message: String) {
        AlertDialog.Builder(this).setTitle("Revisar configuración").setMessage(message)
            .setNegativeButton("Cerrar", null).setPositiveButton("Abrir configuración") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }.show()
    }

    private fun editable(): Boolean {
        if (store.monitoringEnabled || PanicService.simulatingNow) {
            Toast.makeText(this, "Desactiva la vigilancia y termina la prueba antes de editar.", Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    private fun chooseContactSource() {
        if (!editable()) return
        if (store.contacts().size >= 5) {
            Toast.makeText(this, "Máximo 5 contactos", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Añadir contacto")
            .setItems(arrayOf("Elegir de Contactos", "Introducir manualmente")) { _, which ->
                if (which == 0) {
                    val intent = Intent(Intent.ACTION_PICK).apply {
                        type = ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
                    }
                    runCatching { contactPicker.launch(intent) }
                        .onFailure {
                            Toast.makeText(this, "No se encontró una aplicación de Contactos. Introduce el número manualmente.", Toast.LENGTH_LONG).show()
                            contactDialog(null)
                        }
                } else {
                    contactDialog(null)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun contactDialog(index: Int?, presetName: String = "", presetPhone: String = "") {
        if (!editable()) return
        val contacts = store.contacts()
        if (index == null && contacts.size >= 5) { Toast.makeText(this, "Máximo 5 contactos", Toast.LENGTH_SHORT).show(); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 8, 32, 0) }
        val name = EditText(this).apply { hint = "Nombre"; setSingleLine(); setText(index?.let { contacts[it].name } ?: presetName) }
        val phone = EditText(this).apply { hint = "Teléfono, preferiblemente con +34"; inputType = InputType.TYPE_CLASS_PHONE; setText(index?.let { contacts[it].phone } ?: presetPhone) }
        box.addView(name); box.addView(phone)
        val dialog = AlertDialog.Builder(this).setTitle(if (index == null) "Añadir destinatario" else "Editar destinatario")
            .setView(box).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val number = AlertMessage.normalizePhone(phone.text.toString())
                if (name.text.isBlank()) { name.error = "Indica un nombre"; return@setOnClickListener }
                if (number == null) { phone.error = "Teléfono no válido o de ejemplo"; return@setOnClickListener }
                if (contacts.withIndex().any { it.index != index && AlertMessage.normalizePhone(it.value.phone) == number }) {
                    phone.error = "Este teléfono ya está en la lista"; return@setOnClickListener
                }
                val previous = index?.let { contacts[it] }
                val contact = PanicContact(name.text.toString().trim().take(50), number, previous?.enabled ?: true)
                if (index == null) contacts.add(contact) else contacts[index] = contact
                store.saveContacts(contacts)
                if (index == null) store.queueWelcomeSms(contact)
                else if (previous != null && store.hasPendingWelcomeSms(previous.phone)) store.replacePendingWelcomeSms(previous.phone, contact)
                store.smsConsent = false
                renderContacts()
                dialog.dismiss()
                if (index == null) trySendPendingWelcomeSms(showFeedback = true)
            }
        }
        dialog.show()
    }

    private fun renderContacts() {
        binding.contactContainer.removeAllViews()
        val contacts = store.contacts()
        if (contacts.isEmpty()) binding.contactContainer.addView(emptyRow("Sin destinatarios. Añade al menos uno para realizar una prueba completa."))
        contacts.forEachIndexed { index, c ->
            binding.contactContainer.addView(listRow(MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle), index > 0).apply {
                text = "${index + 1}. ${c.name} · ${if (c.enabled) "Activo" else "Desactivado"}\n${c.phone}"
                isAllCaps = false
                contentDescription = "Opciones de ${c.name}"
                setOnClickListener {
                    if (!editable()) return@setOnClickListener
                    val choices = arrayOf("Editar", "Subir", "Bajar", if (c.enabled) "Desactivar" else "Activar", "Llamada individual real", "Eliminar")
                    AlertDialog.Builder(this@MainActivity).setTitle(c.name).setItems(choices) { _, choice ->
                        when (choice) {
                            0 -> { contactDialog(index); return@setItems }
                            1 -> if (index > 0) java.util.Collections.swap(contacts, index, index - 1)
                            2 -> if (index < contacts.lastIndex) java.util.Collections.swap(contacts, index, index + 1)
                            3 -> contacts[index] = c.copy(enabled = !c.enabled)
                            4 -> { testCall(c); return@setItems }
                            5 -> {
                                AlertDialog.Builder(this@MainActivity).setTitle("¿Eliminar ${c.name}?")
                                    .setNegativeButton("Cancelar", null).setPositiveButton("Eliminar") { _, _ ->
                                        store.removePendingWelcomeSms(c.phone); contacts.removeAt(index); store.saveContacts(contacts); store.smsConsent = false; renderContacts()
                                    }.show()
                                return@setItems
                            }
                        }
                        store.saveContacts(contacts); store.smsConsent = false; renderContacts()
                    }.show()
                }
            })
        }
    }

    private fun renderCriticalSetupStatus() {
        val critical = SetupChecks.criticalStatus(this)
        val color = ContextCompat.getColor(this, if (critical.ready) R.color.status_ready else R.color.status_problem)
        val background = ContextCompat.getColor(this, if (critical.ready) R.color.brand_soft_green else R.color.brand_soft_red)
        binding.settingsButton.backgroundTintList = ColorStateList.valueOf(background)
        binding.settingsButton.setTextColor(color)
        binding.settingsButton.iconTint = ColorStateList.valueOf(color)
        binding.settingsButton.strokeColor = ColorStateList.valueOf(color)
        binding.settingsButton.text = if (critical.ready) {
            "Permisos críticos correctamente configurados\nToca para revisar la configuración"
        } else {
            val count = critical.missing.size
            "Configuración crítica pendiente · $count ${if (count == 1) "ajuste" else "ajustes"}\nToca para completar permisos y ajustes"
        }
        binding.settingsButton.contentDescription = binding.settingsButton.text
    }

    private fun trySendPendingWelcomeSms(showFeedback: Boolean) {
        val pending = store.pendingWelcomeContacts()
        if (pending.isEmpty()) return
        var requested=0
        var waiting=0
        var firstError:Throwable?=null
        for(contact in pending) {
            ContactWelcomeSms.send(this,contact)
                .onSuccess { submission ->
                    when {
                        submission.newlyRequested -> requested++
                        submission.state=="REQUESTED" -> waiting++
                    }
                }
                .onFailure { if(firstError==null) firstError=it }
        }
        if(!showFeedback) return
        when {
            requested>0 -> Toast.makeText(
                this,
                "Contacto añadido · SMS informativo solicitado. Pendiente de confirmación real de envío",
                Toast.LENGTH_LONG
            ).show()
            waiting>0 -> Toast.makeText(
                this,
                "SMS informativo ya solicitado · esperando confirmación del módem",
                Toast.LENGTH_LONG
            ).show()
            firstError!=null -> AlertDialog.Builder(this)
                .setTitle("SMS informativo pendiente")
                .setMessage("El contacto se ha guardado. El SMS seguirá pendiente hasta que pueda solicitarse y Android confirme su envío.\n\nMotivo: ${firstError?.message ?: "configuración pendiente"}")
                .setNegativeButton("Cerrar", null)
                .setPositiveButton("Abrir configuración") { _, _ -> startActivity(Intent(this, SettingsActivity::class.java)) }
                .show()
        }
    }

    private fun locateDeviceFromHome() {
        if (store.monitoringEnabled || PanicService.simulatingNow) {
            AlertDialog.Builder(this)
                .setTitle("Buscar botón")
                .setMessage("Para hacer sonar físicamente el botón hay que pausar temporalmente la escucha BLE de mantenimiento. Desactiva la vigilancia real o termina la prueba y vuelve a intentarlo.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        if (!SetupChecks.bluetoothPermissions(this)) {
            settingsDialog("Concede los permisos Bluetooth en Configuración antes de buscar el botón.")
            return
        }
        val locatable = store.deviceIds().filter { PanicDeviceRegistry.supportsShellyMaintenance(store.deviceProtocol(it)) }
        when (locatable.size) {
            0 -> AlertDialog.Builder(this)
                .setTitle("Buscar botón")
                .setMessage("No hay ningún botón autorizado con localizador sonoro compatible. Actualmente esta función está disponible para los Shelly compatibles.")
                .setNegativeButton("Cerrar", null)
                .setPositiveButton("Gestionar botones") { _, _ -> binding.deviceContainer.requestFocus(); binding.deviceContainer.requestRectangleOnScreen(android.graphics.Rect(0, 0, binding.deviceContainer.width, binding.deviceContainer.height), true) }
                .show()
            1 -> offerLocateDevice(locatable.first())
            else -> {
                val names = locatable.map { "${store.deviceName(it)} · ${it.takeLast(5)}" }.toTypedArray()
                AlertDialog.Builder(this).setTitle("¿Qué botón quieres buscar?")
                    .setItems(names) { _, which -> offerLocateDevice(locatable[which]) }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
    }

    private fun testCall(contact: PanicContact) {
        // Use the system dialer: its call button is the final confirmation.
        runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", contact.phone, null))) }
            .onFailure { store.status = "No se pudo abrir la aplicación Teléfono." }
    }

    private fun startAddButtonSession() {
        if (!editable()) return
        cancelAddButtonSession(stopScan = true)
        if (!SetupChecks.bluetoothPermissions(this)) {
            settingsDialog("Concede los permisos Bluetooth en Configuración.")
            return
        }
        val startedAt = System.currentTimeMillis()
        store.lastSeenDevice = ""

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
        }
        val progress = ProgressBar(this).apply { isIndeterminate = true }
        val status = TextView(this).apply {
            text = "Pulsa una vez el botón BLE compatible que quieres añadir. No se enviarán SMS ni se harán llamadas."
            setPadding(0, 24, 0, 0)
        }
        box.addView(progress)
        box.addView(status)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Añadir botón")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .create()
        addButtonDialog = dialog

        val scan = BleScanner(this).start()
        if (scan.isFailure) {
            addButtonDialog = null
            settingsDialog(scan.exceptionOrNull()?.message ?: "Revisa Bluetooth")
            return
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                cancelAddButtonSession(stopScan = true)
            }
        }
        dialog.setOnCancelListener { cancelAddButtonSession(stopScan = true) }
        dialog.show()

        var lastProcessedSeen = startedAt - 1
        val watcher = object : Runnable {
            override fun run() {
                if (addButtonDialog !== dialog) return
                val now = System.currentTimeMillis()
                if (now - startedAt >= 30_000) {
                    status.text = "No se detectó ningún botón compatible en 30 segundos. Acércalo al teléfono y vuelve a intentarlo."
                    progress.visibility = View.GONE
                    handler.postDelayed({ cancelAddButtonSession(stopScan = true) }, 2_500)
                    return
                }
                val address = store.lastSeenDevice
                val seenAt = if (address.isEmpty()) 0L else store.lastSeen(address)
                if (address.isNotEmpty() && seenAt >= startedAt && seenAt > lastProcessedSeen) {
                    lastProcessedSeen = seenAt
                    if (address in store.deviceIds()) {
                        status.text = "${store.deviceName(address)} ya está añadido. Pulsa otro botón o cancela."
                    } else {
                        val detected = store.lastButtonTest
                        addButtonWatch = null
                        handler.removeCallbacks(this)
                        addButtonDialog = null
                        dialog.dismiss()
                        BleScanner(this@MainActivity).stop()
                        showAddButtonNameDialog(address, detected)
                        return
                    }
                }
                handler.postDelayed(this, 250)
            }
        }
        addButtonWatch = watcher
        handler.post(watcher)
    }

    private fun cancelAddButtonSession(stopScan: Boolean) {
        addButtonWatch?.let { handler.removeCallbacks(it) }
        addButtonWatch = null
        val dialog = addButtonDialog
        addButtonDialog = null
        if (dialog?.isShowing == true) dialog.dismiss()
        if (stopScan && !store.monitoringEnabled) runCatching { BleScanner(this).stop() }
    }

    private fun showAddButtonNameDialog(address: String, detected: String) {
        if (address in store.deviceIds()) {
            store.status = "Este botón ya está añadido como ${store.deviceName(address)}."
            return
        }
        val input = EditText(this).apply {
            hint = "Nombre, por ejemplo Papá"
            setSingleLine()
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Botón detectado")
            .setMessage("$detected\n\nPonle un nombre para autorizarlo. Solo los botones autorizados pueden generar una alerta.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim().take(50)
                if (name.isEmpty()) {
                    input.error = "Indica un nombre"
                    return@setOnClickListener
                }
                store.addDevice(address, name, store.lastSeenProtocol(address))
                store.smsConsent = false
                store.status = "Botón $name añadido y activo."
                store.log("Botón autorizado: $name · ${address.takeLast(5)}")
                renderDevices()
                dialog.dismiss()
                offerCompanionAssociation(address, automatic = true)
            }
        }
        dialog.show()
    }

    private fun renderDevices() {
        binding.deviceContainer.removeAllViews()
        val ids = store.deviceIds()
        if (ids.isEmpty()) binding.deviceContainer.addView(emptyRow("Ningún botón autorizado. Usa «Añadir botón» y pulsa el botón físico cerca del móvil."))
        for ((rowIndex, id) in ids.withIndex()) binding.deviceContainer.addView(listRow(MaterialButton(this), rowIndex > 0).apply {
            val enabled = store.deviceEnabled(id)
            val nowWall=System.currentTimeMillis(); val nowElapsed=SystemClock.elapsedRealtime(); val boot=AlertRecord.bootCount(this@MainActivity)
            val signalAge=ButtonHealthPolicy.signalAgeMs(
                store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),nowWall,nowElapsed,boot
            )
            val seenThisBoot=ButtonHealthPolicy.seenThisBoot(store.lastSeenElapsed(id),store.lastSeenBoot(id),boot)
            val signalState=ButtonHealthPolicy.signalState(signalAge)
            val signalAgeText=ButtonHealthPolicy.ageShort(signalAge)
            val battery=store.deviceBattery(id); val encrypted=store.deviceEncrypted(id)
            val batteryAge=ButtonHealthPolicy.readingAgeMs(
                store.deviceBatteryWall(id),store.deviceBatteryElapsed(id),store.deviceBatteryBoot(id),
                nowWall,nowElapsed,boot
            )
            val protocolId=store.deviceProtocol(id)
            val protocolLabel=PanicDeviceRegistry.protocolLabel(protocolId)
            val heartbeatExpected=PanicDeviceRegistry.heartbeatExpected(protocolId)
            val modelId=store.deviceModelId(id)
            val model=store.deviceModelName(id) ?: PanicDeviceRegistry.modelName(protocolId,modelId)
            val firmware=store.deviceFirmware(id)
            val modelMismatch=!PanicDeviceRegistry.modelMatches(protocolId,modelId)
            val telemetry=buildString {
                append(when {
                    signalAge==null -> "Sin señal BLE comprobada"
                    !seenThisBoot -> "Última señal antes del reinicio: hace ${signalAgeText ?: "?"} · esperando señal actual"
                    !heartbeatExpected -> "Última actividad BLE hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.FRESH -> "Botón OK · última señal hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.DELAYED -> "Señal no reciente · hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.DEGRADED -> "Vigilancia degradada · señal hace ${signalAgeText ?: "?"}"
                    else -> "Botón no detectado · señal hace ${signalAgeText ?: "?"}"
                })
                if (battery!=null && ButtonHealthPolicy.batteryFresh(batteryAge)) {
                    append(" · batería $battery%")
                    if (ButtonHealthPolicy.criticalBattery(battery)) append(" CRÍTICA")
                    else if (ButtonHealthPolicy.lowBattery(battery)) append(" baja")
                } else append(" · batería desconocida — sin datos recientes")
                if(encrypted==true) append(" · cifrado no compatible")
                append("\n$protocolLabel")
                if(model!=null) append(" · $model")
                if(firmware!=null) append(" · firmware $firmware")
                if(modelMismatch) append(" · modelo NO esperado")
                if (CompanionSupport.supported(this@MainActivity)) {
                    append(if (CompanionSupport.isAssociated(this@MainActivity, id)) " · refuerzo Android OK" else " · refuerzo Android pendiente")
                }
            }
            text = "${store.deviceName(id)} · ${if (enabled) "Activo" else "Desactivado"} · ${id.takeLast(5)}\n$telemetry"
            isAllCaps = false
            setOnClickListener {
                if (!editable()) return@setOnClickListener
                val companionSupported = CompanionSupport.supported(this@MainActivity)
                val companionAssociated = companionSupported && CompanionSupport.isAssociated(this@MainActivity, id)
                val choices = buildList {
                    add("Cambiar nombre")
                    add(if (enabled) "Desactivar" else "Activar")
                    if (companionSupported) add(if (companionAssociated) "Reactivar refuerzo Android" else "Vincular con Android")
                    if (PanicDeviceRegistry.supportsShellyMaintenance(protocolId)) {
                        add("Comprobar baliza + buzzer Shelly")
                        add("Localizar botón (hacer sonar)")
                    }
                    add("Retirar autorización")
                }.toTypedArray()
                AlertDialog.Builder(this@MainActivity).setTitle(store.deviceName(id)).setItems(choices) { _, choice ->
                    when (val selected = choices[choice]) {
                        "Cambiar nombre" -> renameDevice(id)
                        "Desactivar", "Activar" -> {
                            store.setDeviceEnabled(id, !enabled)
                            if (enabled) CompanionSupport.stopObserving(this@MainActivity, id)
                            else CompanionSupport.startObserving(this@MainActivity, id)
                            store.smsConsent = false
                            renderDevices()
                        }
                        "Reactivar refuerzo Android" -> {
                            CompanionSupport.startObserving(this@MainActivity, id)
                                .onSuccess { Toast.makeText(this@MainActivity, "Refuerzo Android reactivado", Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(this@MainActivity, it.message ?: "No se pudo reactivar", Toast.LENGTH_LONG).show() }
                            renderDevices()
                        }
                        "Vincular con Android" -> offerCompanionAssociation(id, automatic = false)
                        "Comprobar baliza + buzzer Shelly" -> offerBeaconConfiguration(id)
                        "Localizar botón (hacer sonar)" -> offerLocateDevice(id)
                        "Retirar autorización" -> AlertDialog.Builder(this@MainActivity).setTitle("¿Retirar autorización de ${store.deviceName(id)}?")
                            .setNegativeButton("Cancelar", null).setPositiveButton("Retirar") { _, _ ->
                                CompanionSupport.stopObserving(this@MainActivity, id)
                                CompanionSupport.disassociate(this@MainActivity, id)
                                store.removeDevice(id); store.smsConsent = false; renderDevices()
                            }.show()
                    }
                }.show()
            }
        })
    }

    private fun offerBeaconConfiguration(address: String) {
        if (!SetupChecks.bluetoothPermissions(this)) {
            settingsDialog("Concede los permisos Bluetooth en Configuración antes de configurar el Shelly.")
            return
        }
        shellyMaintenanceActive = true
        runCatching { BleScanner(this).stop() }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Configurar ${store.deviceName(address)}")
            .setMessage("Esta operación NO envía SMS ni realiza llamadas.\n\n1. Acerca el Shelly al móvil.\n2. Abre durante 1 minuto su emparejamiento BLE: 4 pulsaciones rápidas o mantener pulsado 10 s hasta la confirmación.\n3. Pulsa CONFIGURAR.\n\nAlertaBLE activará y verificará Beacon Mode y dejará el buzzer en volumen ALTO. En el SBBT-102C, Beacon Mode anuncia aproximadamente cada 12 segundos frente a 15 minutos en modo normal.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("CONFIGURAR", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
                store.status = "Configurando Beacon Mode y buzzer del Shelly…"
                beaconConfigurator?.cancel()
                beaconConfigurator = ShellyBeaconConfigurator(
                    applicationContext,
                    address,
                    onStatus = { message ->
                        store.status = message
                        dialog.setMessage(message + "\n\nNo cierres esta pantalla hasta que termine.")
                    },
                    onFinished = { result ->
                        beaconConfigurator = null
                        shellyMaintenanceActive = false
                        result.onSuccess { outcome ->
                            val beaconText = if (outcome.beaconAlreadyActive) "Beacon Mode verificado" else "Beacon Mode activado y verificado"
                            val buzzerText = if (outcome.buzzerAlreadyHigh) "buzzer ya estaba en ALTO" else "buzzer configurado en ALTO"
                            val message = "$beaconText · $buzzerText."
                            store.status = "$message Esperando balizas periódicas del Shelly."
                            store.log("$message ${store.deviceName(address)} · ${address.takeLast(5)}")
                            runCatching { CompanionSupport.startObserving(this, address) }
                            Toast.makeText(this, "$message La señal debería renovarse aproximadamente cada 12 s.", Toast.LENGTH_LONG).show()
                        }.onFailure { error ->
                            val message = error.message ?: "No se pudo configurar el Shelly."
                            store.status = message
                            store.log("Configuración Shelly: $message")
                            AlertDialog.Builder(this)
                                .setTitle("No se pudo configurar el Shelly")
                                .setMessage("$message\n\nReabre durante 1 minuto el emparejamiento BLE con 4 pulsaciones rápidas o manteniendo 10 s, acerca el botón al móvil y reintenta.")
                                .setPositiveButton("Cerrar", null)
                                .show()
                        }
                        restartShellyMaintenanceScan()
                        if (dialog.isShowing) dialog.dismiss()
                        renderDevices()
                    }
                ).also { it.start() }
            }
        }
        dialog.setOnCancelListener { finishShellyMaintenanceWithoutChange() }
        dialog.setOnDismissListener {
            if (beaconConfigurator == null && shellyMaintenanceActive) finishShellyMaintenanceWithoutChange()
        }
        dialog.show()
    }

    private fun offerLocateDevice(address: String) {
        if (!SetupChecks.bluetoothPermissions(this)) {
            settingsDialog("Concede los permisos Bluetooth en Configuración antes de localizar el Shelly.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Localizar ${store.deviceName(address)}")
            .setMessage("El Shelly hará sonar su buzzer y se detendrá automáticamente. Beacon Mode debe estar activo. Esta operación NO genera una alerta, no envía SMS y no realiza llamadas.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("HACER SONAR") { _, _ ->
                shellyMaintenanceActive = true
                runCatching { BleScanner(this).stop() }
                store.status = "Conectando al Shelly para activar el localizador…"
                shellyLocator?.cancel()
                shellyLocator = ShellyFindMyDevice(
                    applicationContext,
                    address,
                    onStatus = { store.status = it },
                    onFinished = { result ->
                        shellyLocator = null
                        shellyMaintenanceActive = false
                        result.onSuccess {
                            store.status = "Localizador activado en ${store.deviceName(address)}."
                            store.log("Localizador sonoro activado: ${store.deviceName(address)} · ${address.takeLast(5)}")
                            Toast.makeText(this, "El Shelly debería estar sonando ahora.", Toast.LENGTH_LONG).show()
                        }.onFailure { error ->
                            val message = error.message ?: "No se pudo activar el localizador."
                            store.status = message
                            store.log("Localizador Shelly: $message")
                            AlertDialog.Builder(this).setTitle("No se pudo localizar el botón").setMessage(message).setPositiveButton("Cerrar", null).show()
                        }
                        restartShellyMaintenanceScan()
                        renderDevices()
                    }
                ).also { it.start() }
            }
            .show()
    }

    private fun finishShellyMaintenanceWithoutChange() {
        beaconConfigurator?.cancel()
        beaconConfigurator = null
        shellyLocator?.cancel()
        shellyLocator = null
        if (!shellyMaintenanceActive) return
        shellyMaintenanceActive = false
        restartShellyMaintenanceScan()
    }

    private fun restartShellyMaintenanceScan() {
        if (!store.monitoringEnabled && store.activeDeviceIds().isNotEmpty() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            runCatching { BleScanner(this).start(true) }
        }
    }

    private fun maybeOfferCompanionReinforcement() {
        if (companionPromptShown || !CompanionSupport.supported(this)) return
        val address = store.activeDeviceIds().firstOrNull { !CompanionSupport.isAssociated(this, it) } ?: return
        companionPromptShown = true
        offerCompanionAssociation(address, automatic = true)
    }

    private fun offerCompanionAssociation(address: String, automatic: Boolean) {
        if (!CompanionSupport.supported(this)) return
        if (CompanionSupport.isAssociated(this, address)) {
            CompanionSupport.startObserving(this, address)
            renderDevices()
            return
        }
        val name = store.deviceName(address)
        AlertDialog.Builder(this)
            .setTitle("Reforzar vigilancia de $name")
            .setMessage("Android puede asociar este botón BLE como dispositivo complementario para vigilar su presencia y ayudar a despertar AlertaBLE durante reposos prolongados. No cambia qué pulsaciones generan alerta.\n\nCuando aparezca la pantalla de Android, pulsa el botón si es necesario y confirma la asociación.")
            .setNegativeButton(if (automatic) "Más tarde" else "Cancelar", null)
            .setPositiveButton("Vincular con Android") { _, _ -> requestCompanionAssociation(address) }
            .show()
    }

    private fun requestCompanionAssociation(address: String) {
        pendingCompanionAddress = address
        store.status = "Preparando asociación Android. Si te lo pide, pulsa el botón y confirma."
        CompanionSupport.requestAssociation(
            this, address,
            launchSystemConfirmation = { sender ->
                companionAssociation.launch(IntentSenderRequest.Builder(sender).build())
            },
            onFailure = { message ->
                pendingCompanionAddress = null
                store.status = message
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                renderDevices()
            }
        )
    }

    private fun finishCompanionAssociation(address: String, attempt: Int) {
        if (CompanionSupport.isAssociated(this, address)) {
            CompanionSupport.startObserving(this, address)
            store.status = "${store.deviceName(address)} vinculado con Android. Refuerzo de vigilancia BLE activo."
            store.log("Asociación Android confirmada: ${store.deviceName(address)} · ${address.takeLast(5)}")
            Toast.makeText(this, "Refuerzo Android activado", Toast.LENGTH_LONG).show()
            renderDevices()
            return
        }
        if (attempt < 4) {
            handler.postDelayed({ finishCompanionAssociation(address, attempt + 1) }, 500L)
        } else {
            store.status = "Android cerró la asociación, pero todavía no aparece como confirmada. Puedes reintentarla desde el botón vinculado."
            Toast.makeText(this, store.status, Toast.LENGTH_LONG).show()
            renderDevices()
        }
    }

    private fun renameDevice(id: String) {
        val input = EditText(this).apply { setSingleLine(); setText(store.deviceName(id)); hint = "Nombre del botón" }
        val dialog = AlertDialog.Builder(this).setTitle("Nombre del botón").setView(input)
            .setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim().take(50)
                if (name.isEmpty()) { input.error = "Indica un nombre"; return@setOnClickListener }
                store.renameDevice(id, name); renderDevices(); dialog.dismiss()
            }
        }
        dialog.show()
    }

}
