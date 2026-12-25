package com.julian.panicbutton.setup

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import com.julian.panicbutton.R
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.julian.panicbutton.BuildConfig
import com.julian.panicbutton.MainActivity
import com.julian.panicbutton.ble.PanicGesture
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.guardian.GuardianNotifier
import com.julian.panicbutton.guardian.PlainStatus
import com.julian.panicbutton.guardian.StatusFrequency
import com.julian.panicbutton.guardian.StatusPlan
import com.julian.panicbutton.service.AlertFeedback
import com.julian.panicbutton.service.PanicService
import com.julian.panicbutton.sms.ContactWelcomeSms
import com.julian.panicbutton.sms.AlertMessage
import com.julian.panicbutton.sms.WelcomeSmsPolicy

class SettingsActivity:AppCompatActivity() {
    private lateinit var store:SettingsStore
    private lateinit var list:LinearLayout
    private lateinit var summary:TextView
    private lateinit var triggerSummary:TextView
    private lateinit var roundsSummary:TextView
    private lateinit var originSummary:TextView
    private lateinit var guardianSummary:TextView
    private lateinit var updateSummary:TextView
    private val request=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { render(); trySendPendingWelcomeSms() }
    private val external=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { render(); trySendPendingWelcomeSms() }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState); store=SettingsStore(this)
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(12),dp(20),dp(32)) }
        val scroll=ScrollView(this).apply { setBackgroundColor(color(R.color.paper)); isVerticalScrollBarEnabled=false; addView(content) }; setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v,i-> val s=i.getInsets(WindowInsetsCompat.Type.systemBars()); v.setPadding(s.left,s.top,s.right,s.bottom); i }
        content.addView(text("Configuración y comprobaciones",24f,true))
        content.addView(text("Alerta BLE ${BuildConfig.VERSION_NAME}",13f))
        content.addView(text("Pulsa cada ajuste para corregirlo. El estado verde confirma el ajuste, no la recepción de una emergencia.",15f))
        summary=text("",16f,true).apply { setPadding(dp(16),dp(14),dp(16),dp(14))
            background=android.graphics.drawable.GradientDrawable().apply { cornerRadius=dp(16).toFloat(); setColor(color(R.color.surface)); setStroke(dp(1),color(R.color.hairline)) } }
        content.addView(summary,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(16); bottomMargin=dp(8) })
        content.addView(button("Volver al inicio") { finish() })
        content.addView(button("Comprobar de nuevo") { render() })

        content.addView(text("Pulsaciones que activan la alerta",18f,true))
        triggerSummary=text("",14f); content.addView(triggerSummary)
        content.addView(button("Configurar pulsaciones") { chooseTriggerEvents() })
        content.addView(text("La misma combinación se aplica a todos los botones autorizados. Por defecto: 1 pulsación larga.",13f))

        content.addView(SwitchMaterial(this).apply {
            text="Llamadas automáticas a los contactos"; isChecked=store.callsEnabled; isEnabled=!store.monitoringEnabled
            setOnCheckedChangeListener { _,v-> store.callsEnabled=v; store.smsConsent=false; render() }
        })
        roundsSummary=text("",14f); content.addView(roundsSummary)
        content.addView(button("Configurar número de rondas") { chooseCallRounds() })
        content.addView(button("Configurar duración máxima de cada llamada") { chooseCallLimit() })
        content.addView(text("Si salta un buzón o un contestador, la llamada se cuelga al llegar a ese tiempo y se pasa al siguiente contacto. Una persona que siga hablando también quedaría cortada; ya ha recibido el SMS con la ubicación.",13f))

        content.addView(text("Identidad de origen para los contactos",18f,true))
        originSummary=text("",14f); content.addView(originSummary)
        content.addView(button("Configurar nombre y números de origen") { editOriginIdentity() })
        content.addView(text("Estos datos se incluyen en el SMS automático de alta para que el contacto sepa desde qué número recibirá los avisos y las llamadas. No se intenta adivinar el número de la SIM porque Android y algunos operadores no lo facilitan de forma fiable.",13f))
        content.addView(text("SMS de alta: máximo ${WelcomeSmsPolicy.MAX_ATTEMPTS} solicitudes automáticas por contacto. Si se agotan, queda bloqueado hasta que tú autorices un nuevo ciclo.",13f))
        content.addView(button("Reintentar SMS de alta bloqueado") { retryBlockedWelcomeSms() })

        content.addView(text("Cada ronda llama a todos los contactos activos en el orden configurado. Un buzón y una persona atendiendo no se pueden distinguir con fiabilidad; por eso la ronda continúa cuando la llamada termina o alcanza la duración máxima configurada. Para volver a llamar, basta con pulsar otra vez el botón.",13f))
        content.addView(text("Las llamadas se abren con la aplicación Teléfono habitual de Android/Samsung. Alerta BLE no necesita ser el teléfono predeterminado. Solo cuelga su propia llamada de alerta al alcanzar la duración máxima, y nunca si ha entrado otra llamada mientras tanto.",14f))

        content.addView(text("Durante una alerta",18f,true))
        content.addView(SwitchMaterial(this).apply {
            text="Contestar en altavoz las llamadas entrantes"; isChecked=store.autoAnswerEnabled
            setOnCheckedChangeListener { _,v-> store.autoAnswerEnabled=v; if(v) permissions(Manifest.permission.ANSWER_PHONE_CALLS); render() }
        })
        content.addView(text("Solo durante los 30 minutos siguientes a la última pulsación de una alerta o prueba: quien devuelva la llamada podrá hablar aunque la persona no llegue al teléfono. Fuera de ese tiempo no se contesta nada.",13f))
        content.addView(SwitchMaterial(this).apply {
            text="Avisar a los contactos si se cancela la alerta"; isChecked=store.cancelNoticeEnabled
            setOnCheckedChangeListener { _,v-> store.cancelNoticeEnabled=v; render() }
        })

        content.addView(text("Mensajes para la familia",18f,true))
        guardianSummary=text("",14f); content.addView(guardianSummary)
        content.addView(button("Elegir quién los recibe") { chooseGuardian() })
        content.addView(button("Mensaje diario o semanal") { chooseStatusPlan() })
        content.addView(button("Ver el mensaje de ahora") { previewStatus() })
        content.addView(text("Dicen con palabras sencillas si el botón funciona, cuánta pila le queda y qué hay que hacer si algo falla. Los problemas se avisan aparte si duran más de ${com.julian.panicbutton.guardian.GuardianPolicy.PROBLEM_AFTER_MS/60_000} minutos, y enseguida si el móvil se queda sin batería. Si el móvil está apagado no puede enviar nada: por eso, si un día falta el mensaje, hay que llamar.",13f))

        content.addView(SwitchMaterial(this).apply {
            text="Confirmación hablada al recibir la alerta"; isChecked=store.voiceEnabled; isEnabled=!store.monitoringEnabled
            setOnCheckedChangeListener { _,v-> store.voiceEnabled=v; render() }
        })
        content.addView(button("Probar voz y vibración, sin enviar avisos") { AlertFeedback.play(this,true,preview=true) })
        content.addView(button("Texto personal del SMS") { editEmergencyText() })
        content.addView(button("Domicilio, por si no hay ubicación") { editHomeAddress() })
        content.addView(button("Botón de ayuda en la pantalla de inicio") { addHelpWidget() })
        content.addView(text("Los SMS se intentan enviar a todos los contactos activos, independientemente de las llamadas. AlertaBLE no lee los SMS que recibe este teléfono.",13f))

        list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }; content.addView(list)
        content.addView(button("Ver todos los permisos declarados") { declaredPermissions() })

        content.addView(text("Actualizaciones",18f,true))
        content.addView(text("Versión instalada: ${com.julian.panicbutton.update.UpdateChecker.installedName(this)}. AlertaBLE consulta el canal oficial unas pocas veces al día y comprueba la firma antes de instalar; nunca durante una alerta.",13f))
        updateSummary=text("",14f); content.addView(updateSummary)
        content.addView(button("Permitir que se instalen solas") {
            runCatching { startActivity(com.julian.panicbutton.update.UpdateInstaller.unknownSourcesIntent(this)) }
        })
        content.addView(button("Buscar actualizaciones") { com.julian.panicbutton.update.UpdateUi.checkNow(this) })
        ensureChannels()
    }

    override fun onResume() { super.onResume(); if(::list.isInitialized) { render(); trySendPendingWelcomeSms() } }
    override fun onStop() { AlertFeedback.stopPreview(); super.onStop() }

    private fun chooseTriggerEvents() {
        if(store.monitoringEnabled) { Toast.makeText(this,"Desactiva la vigilancia antes de cambiar las pulsaciones",Toast.LENGTH_LONG).show(); return }
        val codes=PanicGesture.SUPPORTED_EVENT_CODES.toList().sortedWith(compareBy { if(it==PanicGesture.EVENT_HOLD) 99 else it })
        val labels=codes.map { PanicGesture.eventName(it) }.toTypedArray()
        val selected=store.triggerEvents.toMutableSet()
        val checked=BooleanArray(codes.size) { codes[it] in selected }
        AlertDialog.Builder(this).setTitle("Pulsaciones que generan alarma")
            .setMultiChoiceItems(labels,checked) { _,which,on-> if(on) selected.add(codes[which]) else selected.remove(codes[which]) }
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Guardar",null)
            .create().also { dialog->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if(selected.isEmpty()) { Toast.makeText(this,"Selecciona al menos una pulsación",Toast.LENGTH_LONG).show(); return@setOnClickListener }
                        store.triggerEvents=selected; store.smsConsent=false; render(); dialog.dismiss()
                    }
                }
            }.show()
    }

    private fun chooseCallRounds() {
        if(store.monitoringEnabled) { Toast.makeText(this,"Desactiva la vigilancia antes de cambiar las rondas",Toast.LENGTH_LONG).show(); return }
        val options=(1..5).map { "$it ronda${if(it==1) "" else "s"}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Número de rondas de llamadas")
            .setSingleChoiceItems(options,store.callRounds-1) { dialog,which->
                store.callRounds=which+1; store.smsConsent=false; render(); dialog.dismiss()
            }.setNegativeButton("Cancelar",null).show()
    }

    private fun chooseCallLimit() {
        if(store.monitoringEnabled) { Toast.makeText(this,"Desactiva la vigilancia antes de cambiar la duración de las llamadas",Toast.LENGTH_LONG).show(); return }
        val values=com.julian.panicbutton.telecom.CallLimitPolicy.OPTIONS_MINUTES
        val labels=values.map { com.julian.panicbutton.telecom.CallLimitPolicy.label(it).replaceFirstChar { c-> c.uppercase() } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Duración máxima de cada llamada")
            .setSingleChoiceItems(labels,values.indexOf(store.callMaxMinutes)) { dialog,which->
                store.callMaxMinutes=values[which]; store.smsConsent=false; render(); dialog.dismiss()
                if(values[which]>0 && Build.VERSION.SDK_INT>=28 && !SetupChecks.has(this,Manifest.permission.ANSWER_PHONE_CALLS)) act("hangup")
            }
            .setNegativeButton("Cancelar",null)
            .show()
    }

    private fun editOriginIdentity() {
        if(store.monitoringEnabled) {
            Toast.makeText(this,"Desactiva la vigilancia antes de cambiar la identidad de origen",Toast.LENGTH_LONG).show()
            return
        }
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(4),dp(24),0) }
        val owner=EditText(this).apply { hint="Nombre del origen (opcional)"; setSingleLine(); setText(store.alertOriginName) }
        val sms=EditText(this).apply { hint="Número desde el que se enviarán SMS"; inputType=android.text.InputType.TYPE_CLASS_PHONE; setSingleLine(); setText(store.smsOriginPhone) }
        val call=EditText(this).apply { hint="Número desde el que se harán llamadas"; inputType=android.text.InputType.TYPE_CLASS_PHONE; setSingleLine(); setText(store.callOriginPhone) }
        box.addView(owner); box.addView(sms); box.addView(call)
        val dialog=AlertDialog.Builder(this).setTitle("Origen de avisos de AlertaBLE")
            .setMessage("Confirma los números asociados a las SIM que has seleccionado. Si SMS y llamadas salen del mismo número, repítelo en ambos campos.")
            .setView(box).setNegativeButton("Cancelar",null).setPositiveButton("Guardar",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val smsPhone=AlertMessage.normalizePhone(sms.text.toString())
                if(smsPhone==null) { sms.error="Número de SMS no válido"; return@setOnClickListener }
                val callPhone=if(store.callsEnabled) AlertMessage.normalizePhone(call.text.toString()) else call.text.toString().trim().takeIf { it.isNotEmpty() }?.let { AlertMessage.normalizePhone(it) }
                if(store.callsEnabled && callPhone==null) { call.error="Número de llamadas no válido"; return@setOnClickListener }
                if(!store.callsEnabled && call.text.isNotBlank() && callPhone==null) { call.error="Número de llamadas no válido"; return@setOnClickListener }
                store.alertOriginName=owner.text.toString()
                store.smsOriginPhone=smsPhone
                store.callOriginPhone=callPhone ?: ""
                render(); trySendPendingWelcomeSms(); dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun editEmergencyText() {
        if(store.monitoringEnabled) { Toast.makeText(this,"Desactiva la vigilancia antes de editar el texto",Toast.LENGTH_LONG).show(); return }
        val input=EditText(this).apply {
            hint="Información breve para tus contactos"; setText(store.emergencyText)
            filters=arrayOf(android.text.InputFilter.LengthFilter(160)); minLines=2
        }
        AlertDialog.Builder(this).setTitle("Texto que acompañará al primer SMS")
            .setMessage("Opcional, hasta 160 caracteres. Se envía tal como lo guardes, sin retrasar la alerta.")
            .setView(input).setNegativeButton("Cancelar",null)
            .setPositiveButton("Guardar") { _,_-> store.emergencyText=input.text.toString(); render() }.show()
    }

    /** v1.6.0: who gets the messages about the button. Only existing contacts; never adds a new number. */
    private fun chooseGuardian() {
        val contacts=store.contacts().mapNotNull { c-> AlertMessage.normalizePhone(c.phone)?.let { c.copy(phone=it) } }.distinctBy { it.phone }
        if(contacts.isEmpty()) { Toast.makeText(this,"Añade antes algún contacto en la pantalla principal",Toast.LENGTH_LONG).show(); return }
        val current=GuardianNotifier.configuredPhones(store)
        val checked=BooleanArray(contacts.size) { i-> current.any { com.julian.panicbutton.alert.PhoneMatch.samePhone(it,contacts[i].phone) } }
        AlertDialog.Builder(this).setTitle("¿Quién recibe los mensajes?")
            .setMultiChoiceItems(contacts.map { "${it.name} · ${it.phone}" }.toTypedArray(),checked) { _,which,on-> checked[which]=on }
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Guardar") { _,_->
                GuardianNotifier.configure(this,contacts.filterIndexed { i,_-> checked[i] }.map { it.phone },store.statusPlan); render()
            }.show()
    }

    private fun chooseStatusPlan() {
        if(GuardianNotifier.configuredPhones(store).isEmpty()) { Toast.makeText(this,"Elige antes quién recibe los mensajes",Toast.LENGTH_LONG).show(); return }
        val current=store.statusPlan
        AlertDialog.Builder(this).setTitle("Mensaje para decir que todo va bien")
            .setSingleChoiceItems(arrayOf("No enviar","Todos los días","Una vez a la semana"),current.frequency.ordinal) { dialog,which->
                dialog.dismiss()
                when(StatusFrequency.values()[which]) {
                    StatusFrequency.OFF -> { if(current.enabled) confirmStatusPlan(current.copy(frequency=StatusFrequency.OFF)) }
                    StatusFrequency.DAILY -> chooseStatusTime(current.copy(frequency=StatusFrequency.DAILY))
                    StatusFrequency.WEEKLY -> chooseStatusDay(current.copy(frequency=StatusFrequency.WEEKLY))
                }
            }.setNegativeButton("Cancelar",null).show()
    }

    private fun chooseStatusDay(plan:StatusPlan) {
        val days=StatusPlan.WEEKDAYS.keys.toList()
        AlertDialog.Builder(this).setTitle("¿Qué día?")
            .setSingleChoiceItems(days.map { weekdayName(it).replaceFirstChar { c-> c.uppercase() } }.toTypedArray(),days.indexOf(plan.weekday)) { dialog,which->
                dialog.dismiss(); chooseStatusTime(plan.copy(weekday=days[which]))
            }.setNegativeButton("Cancelar",null).show()
    }

    private fun chooseStatusTime(plan:StatusPlan) {
        android.app.TimePickerDialog(this,{ _,h,m-> confirmStatusPlan(plan.copy(hour=h,minute=m)) },plan.hour,plan.minute,true)
            .apply { setTitle("¿A qué hora?") }.show()
    }

    private fun confirmStatusPlan(plan:StatusPlan) {
        val count=GuardianNotifier.configuredPhones(store).size
        val people="$count contacto${if(count==1) "" else "s"}"
        val body=if(plan.enabled) PlainStatus.intro(store.alertOriginName,plan) else PlainStatus.goodbye(store.alertOriginName)
        AlertDialog.Builder(this).setTitle(if(plan.enabled) "Enviar ${planText(plan)}" else "Dejar de enviar")
            .setMessage("Ahora se enviará este SMS a $people para explicarlo:\n\n«$body»"+
                if(plan.enabled) "\n\nCada mensaje puede tener coste. Solo salen con la vigilancia activada." else "")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Guardar y enviar") { _,_-> GuardianNotifier.configure(this,GuardianNotifier.configuredPhones(store),plan); render() }.show()
    }

    /** Shows the exact text; it is only sent if the user says so. */
    private fun previewStatus() {
        val phones=GuardianNotifier.configuredPhones(store)
        if(!store.monitoringEnabled) { Toast.makeText(this,"Activa antes la vigilancia para poder saber cómo está el botón",Toast.LENGTH_LONG).show(); return }
        if(!com.julian.panicbutton.ble.ButtonHealthPolicy.healthVerifiedThisBoot(store.healthLastCheckedElapsed,store.healthLastCheckedBoot,
                SystemClock.elapsedRealtime(),com.julian.panicbutton.alert.AlertRecord.bootCount(this))) {
            Toast.makeText(this,"Aún se está comprobando el botón. Inténtalo en un minuto",Toast.LENGTH_LONG).show(); return
        }
        val body=PlainStatus.status(GuardianNotifier.facts(this,PlainStatus.kinds(store.healthIssueSignature.split("|"))))
        AlertDialog.Builder(this).setTitle("Así está ahora").setMessage("«$body»")
            .setNegativeButton("Cerrar",null)
            .apply { if(phones.isNotEmpty()) setPositiveButton("Enviarlo ahora") { _,_->
                val sent=phones.count { com.julian.panicbutton.sms.NoticeSms.send(this@SettingsActivity,it,body).isSuccess }
                Toast.makeText(this@SettingsActivity,if(sent==phones.size) "Mensaje enviado al operador para $sent contacto${if(sent==1) "" else "s"}" else "Solo ha podido salir para $sent de ${phones.size}. Mira la cobertura y los permisos",Toast.LENGTH_LONG).show()
            } }.show()
    }

    private fun weekdayName(day:Int)=when(day) { java.util.Calendar.WEDNESDAY->"miércoles"; java.util.Calendar.SATURDAY->"sábado"; else->StatusPlan.WEEKDAYS[day] ?: "" }
    private fun planText(plan:StatusPlan)=when(plan.frequency) {
        StatusFrequency.OFF->"sin mensaje periódico"
        StatusFrequency.DAILY->"todos los días a las ${plan.time()}"
        StatusFrequency.WEEKLY->"cada ${weekdayName(plan.weekday)} a las ${plan.time()}"
    }

    private fun addHelpWidget() {
        val how="Con la vigilancia activada, tres toques seguidos piden ayuda DE VERDAD, igual que el botón físico. Un solo toque no hace nada. Con la vigilancia apagada, solo abre la aplicación."
        if(com.julian.panicbutton.widget.HelpWidget.installed(this)) {
            AlertDialog.Builder(this).setTitle("Ya está puesto").setMessage(how).setPositiveButton("Cerrar",null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Botón de ayuda en la pantalla de inicio")
            .setMessage("Sirve si el botón físico está lejos, sin pila o perdido.\n\n$how")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Añadir") { _,_ ->
                if(!com.julian.panicbutton.widget.HelpWidget.requestPin(this)) AlertDialog.Builder(this).setTitle("Añádelo a mano")
                    .setMessage("Mantén pulsado un hueco de la pantalla de inicio, toca Widgets, busca AlertaBLE y arrastra «Pedir ayuda».")
                    .setPositiveButton("Entendido",null).show()
            }.show()
    }

    private fun editHomeAddress() {
        val input=EditText(this).apply {
            hint="Calle, número, piso y población"; setText(store.homeAddress)
            filters=arrayOf(android.text.InputFilter.LengthFilter(120)); minLines=2
        }
        AlertDialog.Builder(this).setTitle("Domicilio")
            .setMessage("Opcional. Solo se envía en una alerta si el móvil no consigue saber dónde está.")
            .setView(input).setNegativeButton("Cancelar",null)
            .setPositiveButton("Guardar") { _,_-> store.homeAddress=input.text.toString(); render() }.show()
    }

    private fun ensureChannels() {
        PanicService.ensureChannels(this)
        getSystemService(NotificationManager::class.java)?.deleteNotificationChannel("telephone_v3")
    }

    private fun render() {
        if(!::list.isInitialized) return
        triggerSummary.text="Activas: "+store.triggerEvents.sorted().joinToString(" · ") { PanicGesture.eventName(it) }
        roundsSummary.text="Rondas configuradas: ${store.callRounds} · duración máxima por llamada: ${com.julian.panicbutton.telecom.CallLimitPolicy.label(store.callMaxMinutes)}${if(!store.callsEnabled) " · llamadas desactivadas" else ""}"
        val smsOrigin=AlertMessage.normalizePhone(store.smsOriginPhone)
        val callOrigin=AlertMessage.normalizePhone(store.callOriginPhone)
        originSummary.text=buildString {
            append(store.alertOriginName.takeIf { it.isNotBlank() }?.let { "Origen: $it · " } ?: "")
            append("SMS: ${smsOrigin ?: "pendiente"}")
            if(store.callsEnabled) append(" · llamadas: ${callOrigin ?: "pendiente"}")
            else append(" · llamadas desactivadas")
        }
        val told=GuardianNotifier.configuredPhones(store)
        updateSummary.text=when {
            android.os.Build.VERSION.SDK_INT < 31 -> "Este Android pide confirmar cada actualización."
            com.julian.panicbutton.update.UpdateInstaller.canInstall(this) -> "Se instalan solas, con la vigilancia activada y el móvil en reposo."
            else -> "Ahora hay que confirmar cada una. Para que se instalen solas, activa «Permitir de esta fuente»."
        }
        guardianSummary.text=if(told.isEmpty()) "Nadie recibe mensajes: los problemas solo se ven en este teléfono" else
            store.contacts().filter { c-> told.any { com.julian.panicbutton.alert.PhoneMatch.samePhone(it,c.phone) } }.joinToString(", ") { it.name }+
                " · "+planText(store.statusPlan)+if(store.statusPlan.enabled && !store.monitoringEnabled) " · parado hasta que actives la vigilancia" else ""
        list.removeAllViews()
        val rows=SetupChecks.checks(this)
        summary.text="${rows.count { it.ok==true }} correctos · ${rows.count { it.ok==false }} pendientes · ${rows.count { it.ok==null }} informativos o por comprobar"
        for(row in rows) {
            // v1.5.0: one card per check; only a pending check is tinted, so problems stand out.
            val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(14),dp(16),dp(14))
                background=android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius=dp(16).toFloat()
                    setColor(color(if(row.ok==false) R.color.alert_soft else R.color.surface))
                    setStroke(dp(1),color(if(row.ok==false) R.color.status_problem else R.color.hairline))
                } }
            val state=when(row.ok) { true->"✓ Correcto"; false->"! Pendiente"; else->"i Por comprobar / informativo" }
            box.addView(TextView(this).apply { text=row.title; textSize=17f; setTextColor(color(R.color.ink)); typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL) })
            box.addView(TextView(this).apply { text=state; textSize=14f; setPadding(0,dp(2),0,dp(6))
                setTextColor(color(when(row.ok) { true->R.color.status_ready; false->R.color.status_problem; else->R.color.ink_soft })) })
            box.addView(text(row.detail,15f))
            if(row.action.isNotEmpty()) box.addView(button(row.button) { act(row.action) })
            list.addView(box,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
        }
    }

    private fun permissions(vararg permissions:String) {
        if(permissions.all { SetupChecks.has(this,it) } || permissions.any { store.asked(it) && !SetupChecks.has(this,it) && !shouldShowRequestPermissionRationale(it) }) {
            appSettings("En Permisos puedes conceder o revisar este acceso. Android puede requerir ese paso adicional en la ficha de Alerta BLE.")
        } else {
            permissions.forEach { store.markAsked(it) }
            request.launch(permissions.toList().toTypedArray())
        }
    }

    private fun act(action:String) {
        when(action) {
            "bluetooth","connect" -> if(Build.VERSION.SDK_INT>=31) permissions(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT)
            "bluetooth_on" -> if(Build.VERSION.SDK_INT>=31 && !SetupChecks.has(this,Manifest.permission.BLUETOOTH_CONNECT)) act("bluetooth") else
                launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            "fine" -> permissions(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION)
            "background" -> {
                if(!SetupChecks.has(this,Manifest.permission.ACCESS_FINE_LOCATION)) { act("fine"); return }
                AlertDialog.Builder(this).setTitle("Ubicación durante una alerta con la app cerrada")
                    .setMessage("Permite recuperar las coordenadas si Android reinicia el servicio. Solo se busca ubicación durante una alerta o una prueba. Selecciona Permitir siempre y conserva Ubicación precisa.")
                    .setNegativeButton("Ahora no",null).setPositiveButton("Configurar") { _,_->
                        if(Build.VERSION.SDK_INT>=29) permissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }.show()
            }
            "gps" -> launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            "sms" -> permissions(Manifest.permission.SEND_SMS)
            "phone_state" -> permissions(Manifest.permission.READ_PHONE_STATE)
            "call" -> permissions(Manifest.permission.CALL_PHONE)
            "hangup" -> if(Build.VERSION.SDK_INT>=28) permissions(Manifest.permission.ANSWER_PHONE_CALLS)
            "answer_calls" -> permissions(Manifest.permission.ANSWER_PHONE_CALLS)
            "guardian" -> chooseGuardian()
            "notifications" -> if(Build.VERSION.SDK_INT>=33 && !SetupChecks.has(this,Manifest.permission.POST_NOTIFICATIONS)) permissions(Manifest.permission.POST_NOTIFICATIONS)
                else launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
            "battery" -> {
                val pm=getSystemService(PowerManager::class.java)
                if(pm?.isIgnoringBatteryOptimizations(packageName)==true) launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                else launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:$packageName")),Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            "exact_alarm" -> if(Build.VERSION.SDK_INT>=31)
                launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")))
            "sms_sim" -> chooseSim(false)
            "call_sim" -> chooseSim(true)
            "sound" -> launch(Intent(Settings.ACTION_SOUND_SETTINGS))
            "voice" -> AlertFeedback.play(this,true,preview=true)
            "network" -> launch(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),Intent(Settings.ACTION_WIRELESS_SETTINGS))
            "app" -> appSettings("Revisa Batería y permite actividad en segundo plano. Algunos fabricantes también tienen una lista de aplicaciones en suspensión.")
            "contacts","devices","main" -> { startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("section",action)); finish() }
            else -> if(action.startsWith("channel_")) launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,packageName).putExtra(Settings.EXTRA_CHANNEL_ID,action.removePrefix("channel_")))
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun chooseSim(calls:Boolean) {
        if(store.monitoringEnabled) { Toast.makeText(this,"Desactiva la vigilancia antes de cambiar de SIM",Toast.LENGTH_LONG).show(); return }
        if(!SetupChecks.has(this,Manifest.permission.READ_PHONE_STATE)) { act("phone_state"); return }
        runCatching {
            val names:List<String>
            val select:(Int)->Unit
            if(calls) {
                val tm=getSystemService(TelecomManager::class.java) ?: error("Telefonía no disponible")
                val accounts=tm.callCapablePhoneAccounts
                names=accounts.map { tm.getPhoneAccount(it)?.label?.toString() ?: "SIM de llamadas" }
                select={ i-> val key=SimSelection.key(accounts[i]); if(store.callSim!=key) store.callOriginPhone=""; store.callSim=key }
            } else {
                val sims=getSystemService(android.telephony.SubscriptionManager::class.java)?.activeSubscriptionInfoList ?: emptyList()
                names=sims.map { "${it.displayName} · ranura ${it.simSlotIndex+1}" }
                select={ i-> val id=sims[i].subscriptionId; if(store.smsSim!=id) store.smsOriginPhone=""; store.smsSim=id }
            }
            if(names.isEmpty()) {
                Toast.makeText(this,"No hay SIM disponible. Se abre su configuración",Toast.LENGTH_LONG).show()
                if(Build.VERSION.SDK_INT>=31) launch(Intent(Settings.ACTION_MANAGE_ALL_SIM_PROFILES_SETTINGS),Intent(Settings.ACTION_WIRELESS_SETTINGS))
                else launch(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            } else AlertDialog.Builder(this).setTitle(if(calls) "SIM para llamadas de Alerta BLE" else "SIM para SMS de Alerta BLE")
                .setItems(names.toTypedArray()) { _,i-> select(i); store.smsConsent=false; render(); trySendPendingWelcomeSms() }.setNegativeButton("Cancelar",null).show()
        }.onFailure { appSettings("No se pudieron consultar las SIM. Revisa el permiso Teléfono") }
    }

    private fun retryBlockedWelcomeSms() {
        val blocked=store.pendingWelcomeContacts().filter {
            store.welcomeSmsTracking(it.phone)?.state=="FAILED_FINAL"
        }
        if(blocked.isEmpty()) {
            Toast.makeText(this,"No hay SMS de alta bloqueados por exceso de intentos",Toast.LENGTH_LONG).show()
            return
        }
        val labels=blocked.map { contact ->
            val tracking=store.welcomeSmsTracking(contact.phone)
            "${contact.name} · ${contact.phone} · ${tracking?.attempts ?: WelcomeSmsPolicy.MAX_ATTEMPTS} intentos"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Reintentar SMS de alta")
            .setMessage("Selecciona el contacto. Esto reinicia manualmente el presupuesto y permite hasta ${WelcomeSmsPolicy.MAX_ATTEMPTS} nuevas solicitudes automáticas.")
            .setItems(labels) { _,which ->
                val contact=blocked[which]
                AlertDialog.Builder(this)
                    .setTitle("¿Autorizar un nuevo ciclo?")
                    .setMessage("${contact.name} · ${contact.phone}\n\nSolo se reiniciará el SMS informativo de alta de este contacto.")
                    .setNegativeButton("Cancelar",null)
                    .setPositiveButton("Reintentar") { _,_ ->
                        if(store.resetWelcomeSmsForManualRetry(contact.phone)) {
                            ContactWelcomeSms.send(this,contact)
                                .onSuccess {
                                    Toast.makeText(this,"Nuevo ciclo autorizado · esperando confirmación de envío",Toast.LENGTH_LONG).show()
                                }
                                .onFailure { e ->
                                    Toast.makeText(this,"No se pudo solicitar ahora: ${e.message ?: "configuración pendiente"}",Toast.LENGTH_LONG).show()
                                }
                        }
                    }.show()
            }
            .setNegativeButton("Cerrar",null)
            .show()
    }
    private fun trySendPendingWelcomeSms() {
        val pending = store.pendingWelcomeContacts()
        if (pending.isEmpty()) return
        var requested=0
        var waiting=0
        for(contact in pending) {
            ContactWelcomeSms.send(this,contact)
                .onSuccess { submission ->
                    if(submission.newlyRequested) requested++
                    else if(submission.state=="REQUESTED") waiting++
                }
        }
        if(requested>0) Toast.makeText(
            this,
            "SMS informativo solicitado a $requested contacto${if(requested==1) "" else "s"} · esperando confirmación de envío",
            Toast.LENGTH_LONG
        ).show()
        else if(waiting>0) Toast.makeText(
            this,
            "$waiting SMS informativo${if(waiting==1) "" else "s"} pendiente${if(waiting==1) "" else "s"} de confirmación",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun appSettings(message:String) { Toast.makeText(this,message,Toast.LENGTH_LONG).show(); launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }
    private fun launch(primary:Intent,fallback:Intent?=null) {
        val choices=listOfNotNull(primary,fallback,Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
        for((index,intent) in choices.withIndex()) {
            try { external.launch(intent); if(index>0) Toast.makeText(this,"Este móvil no ofrece el acceso directo. Se abre el ajuste disponible más cercano",Toast.LENGTH_LONG).show(); return }
            catch(_:Exception) { }
        }
        Toast.makeText(this,"No se pudo abrir la configuración de Android",Toast.LENGTH_LONG).show()
    }

    private fun declaredPermissions() {
        @Suppress("DEPRECATION") val info=packageManager.getPackageInfo(packageName,PackageManager.GET_PERMISSIONS)
        val permissions=info.requestedPermissions ?: emptyArray()
        val flags=info.requestedPermissionsFlags ?: IntArray(permissions.size)
        val detail=permissions.indices.joinToString("\n\n") { i->
            val p=permissions[i]
            val granted=flags[i] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            "${if(granted) "✓" else "–"} ${p.removePrefix("android.permission.")}\n${if(granted) "Concedido por Android" else "No concedido en esta versión/configuración"}"
        }
        AlertDialog.Builder(this).setTitle("Permisos declarados en esta instalación")
            .setMessage("Los permisos especiales, como batería, se comprueban en sus tarjetas. Los permisos automáticos no requieren que hagas nada.\n\n$detail")
            .setPositiveButton("Cerrar",null).show()
    }

    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun color(id:Int)=androidx.core.content.ContextCompat.getColor(this,id)
    /**
     * v1.5.0 type scale: page title 28, section 20 (with air above), body 16/15, notes 14 in a softer ink.
     * Callers keep their historic sizes; this maps them onto the scale.
     */
    private fun text(value:String,size:Float,bold:Boolean=false)=TextView(this).apply {
        text=value
        val medium=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
        when {
            bold && size>=24f -> { textSize=28f; typeface=medium; letterSpacing=-0.02f; setTextColor(color(R.color.ink)); setPadding(0,dp(8),0,dp(2)) }
            bold && size>=18f -> { textSize=20f; typeface=medium; setTextColor(color(R.color.ink)); setPadding(0,dp(28),0,dp(4)) }
            bold -> { textSize=size; typeface=medium; setTextColor(color(R.color.ink)); setPadding(0,dp(4),0,dp(4)) }
            size<=13f -> { textSize=14f; setTextColor(color(R.color.ink_soft)); setLineSpacing(0f,1.15f); setPadding(0,dp(4),0,dp(4)) }
            else -> { textSize=if(size>=15f) 16f else 15f; setTextColor(color(R.color.ink)); setLineSpacing(0f,1.15f); setPadding(0,dp(4),0,dp(4)) }
        }
    }
    private fun button(label:String,action:()->Unit)=MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text=label; isAllCaps=false; letterSpacing=0f; textSize=16f; minHeight=dp(52); insetTop=dp(4); insetBottom=dp(4)
        gravity=android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
        textAlignment=android.view.View.TEXT_ALIGNMENT_VIEW_START
        setPadding(dp(18),paddingTop,dp(18),paddingBottom)
        setOnClickListener { action() }
    }
}
