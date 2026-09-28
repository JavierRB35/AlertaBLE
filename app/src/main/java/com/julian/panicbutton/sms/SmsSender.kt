package com.julian.panicbutton.sms

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.ServiceState
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.julian.panicbutton.alert.*
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.setup.SimSelection

class SmsSender(private val context: Context) {
    companion object {
        fun problem(context: Context, sub: Int = SimSelection.sms(context)): String? {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
                return "Falta el permiso para enviar SMS"
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
                return "Falta permiso para comprobar la SIM y recuperar SMS tras una pérdida de cobertura"
            if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return "Este teléfono no ofrece SMS"
            if (!SubscriptionManager.isValidSubscriptionId(sub) || sub == SubscriptionManager.DEFAULT_SUBSCRIPTION_ID)
                return "Selecciona una SIM predeterminada para SMS"
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
                runCatching { context.getSystemService(SubscriptionManager::class.java)?.getActiveSubscriptionInfo(sub) }.getOrNull() == null)
                return "La SIM elegida ya no está activa. Selecciónala de nuevo"
            return null
        }
    }

    /**
     * Reconciles already submitted requests even after the automatic emergency window ended.
     * It never emits a new SMS. This prevents a request from remaining SUBMITTING forever when
     * the callback never arrives just before expiry.
     */
    fun reconcile(a: AlertRecord) {
        val age=a.age(context)
        var changed=false
        for(job in a.sms) if(SmsProgress.timeout(job,age,a.smsMayRetry(context,job))) changed=true
        if(changed) AlertStore(context).save(a)
    }

    @SuppressLint("MissingPermission")
    fun dispatch(a: AlertRecord) {
        val journal = AlertStore(context)
        var age = a.age(context)

        // Always reconcile in-flight callbacks first. Emitting new messages remains gated below.
        var reconciled=false
        for(job in a.sms) if(SmsProgress.timeout(job,age,a.smsMayRetry(context,job))) reconciled=true
        if(reconciled) journal.save(a)
        if (!a.tracking(context)) return

        if (a.smsSubscription < 0) {
            // After boot the chosen SIM may become available later. Once pinned it never changes.
            val chosen = SettingsStore(context).smsSim
            if (SubscriptionManager.isValidSubscriptionId(chosen) && chosen != SubscriptionManager.DEFAULT_SUBSCRIPTION_ID) {
                a.smsSubscription = chosen; journal.save(a)
            }
        }

        for (job in a.sms) {
            age = a.age(context)
            val mayRetry = a.smsMayRetry(context,job)
            if (!mayRetry && job.state in setOf("QUEUED","WAITING_SERVICE")) {
                job.state="STOPPED"; job.waitingForService=false; job.serviceLossObserved=false
                job.detail=if(job.trackingOnly) "Seguimiento de ubicación finalizado" else "Fase completa de 30 min terminada"
                journal.save(a); continue
            }
            val tmForSms = if (SubscriptionManager.isValidSubscriptionId(a.smsSubscription))
                runCatching { context.getSystemService(android.telephony.TelephonyManager::class.java)?.createForSubscriptionId(a.smsSubscription) }.getOrNull() else null
            val serviceState = if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
                runCatching { tmForSms?.serviceState?.state }.getOrNull() else null

            if (job.state == "WAITING_SERVICE") {
                if (!mayRetry) {
                    job.state = "FAILED"; job.waitingForService=false; job.serviceLossObserved=false
                    job.detail = "La alerta terminó antes de recuperar servicio móvil"
                    journal.save(a); continue
                }

                when {
                    serviceState != null && serviceState != ServiceState.STATE_IN_SERVICE -> {
                        // Persist a real outage observation immediately. Otherwise a short OUT state
                        // seen before the cooldown expires can be lost on the next journal reload.
                        var changed=false
                        if(!job.serviceLossObserved) {
                            job.serviceLossObserved = true
                            job.detail = "Pérdida real de servicio observada. Aviso conservado hasta recuperar cobertura"
                            changed=true
                        }
                        if(age >= job.dueAge) {
                            job.dueAge = age + AlertPolicy.SERVICE_RECHECK_MS
                            job.detail = "Sin servicio móvil. Aviso conservado y pendiente de recuperación"
                            changed=true
                        }
                        if(changed) journal.save(a)
                        continue
                    }
                    serviceState == ServiceState.STATE_IN_SERVICE -> {
                        // If TelephonyManager never observed the outage, respect the modem-error
                        // cooldown. This prevents five NO_SERVICE callbacks from burning the whole
                        // SMS budget in a few seconds while ServiceState is stale.
                        if(!AlertPolicy.serviceRetryReady(age,job.dueAge,job.serviceLossObserved,true)) continue
                        job.state = "QUEUED"; job.dueAge = age; job.waitingForService = false; job.serviceLossObserved=false
                        job.detail = "Servicio móvil recuperado. Reintentando aviso"
                        journal.save(a); SettingsStore(context).log("${job.name} · servicio recuperado; SMS reactivado")
                    }
                    serviceState == null -> {
                        // READ_PHONE_STATE is required for real activation, but Android can still
                        // report a temporarily unknown ServiceState. Probe only after the cooldown.
                        if(age < job.dueAge) continue
                        job.state = "QUEUED"; job.dueAge = age; job.waitingForService = false; job.serviceLossObserved=false
                        job.detail = "Estado de red temporalmente no comprobable. Reintento controlado"
                        journal.save(a)
                    }
                }
            }

            if (job.state != "QUEUED" || age < job.dueAge) continue
            if (job.attempts >= AlertPolicy.MAX_SMS_ATTEMPTS) {
                job.state="FAILED"; job.detail="Presupuesto máximo de ${AlertPolicy.MAX_SMS_ATTEMPTS} solicitudes SMS agotado"
                job.waitingForService=false; job.serviceLossObserved=false
                journal.save(a); continue
            }
            if (job.waitForCallEnd) {
                val busy=runCatching { context.getSystemService(android.telecom.TelecomManager::class.java)?.isInCall }.getOrNull()
                if (busy!=false) continue
            }
            val simState=runCatching { tmForSms?.simState }.getOrNull()
            if (simState in setOf(android.telephony.TelephonyManager.SIM_STATE_PIN_REQUIRED,android.telephony.TelephonyManager.SIM_STATE_PUK_REQUIRED,android.telephony.TelephonyManager.SIM_STATE_NOT_READY)) {
                job.dueAge=age+15_000; job.detail="La SIM necesita desbloqueo o sigue arrancando. Aviso pendiente"
                journal.save(a); continue
            }
            if (serviceState != null && serviceState != ServiceState.STATE_IN_SERVICE) {
                job.state="WAITING_SERVICE"; job.waitingForService=true; job.retryable=true; job.serviceLossObserved=true
                job.dueAge=age+AlertPolicy.SERVICE_RECHECK_MS
                job.detail="Sin servicio móvil. Aviso conservado hasta recuperar cobertura"
                journal.save(a); continue
            }
            val problem = problem(context, a.smsSubscription)
            if (problem != null) {
                if (problem == "La SIM elegida ya no está activa. Selecciónala de nuevo" || a.smsSubscription < 0) {
                    job.dueAge = age + 15_000
                    job.detail = "Esperando la SIM elegida; todavía no se ha enviado"
                    journal.save(a)
                    continue
                }
                job.state = "FAILED"; job.detail = problem; job.serviceLossObserved=false; journal.save(a)
                SettingsStore(context).log("${job.name} · $problem")
                continue
            }
            if (AlertMessage.normalizePhone(job.phone) == null) {
                job.state = "FAILED"; job.detail = "Número inválido"; job.serviceLossObserved=false; journal.save(a); continue
            }
            try {
                @Suppress("DEPRECATION")
                val manager = if (Build.VERSION.SDK_INT >= 31)
                    (context.getSystemService(SmsManager::class.java) ?: error("SMS no disponible")).createForSubscriptionId(a.smsSubscription)
                else SmsManager.getSmsManagerForSubscriptionId(a.smsSubscription)
                val parts = manager.divideMessage(job.body)
                check(parts.size in 1..10)
                job.parts = parts.size; job.attempts++; job.submittedAge = age
                job.state = "SUBMITTING"; job.sent.clear(); job.delivered.clear(); job.retryable = false
                job.waitForCallEnd = false; job.waitingForService = false; job.serviceLossObserved=false
                job.detail = "Solicitud ${job.attempts}, esperando confirmación de envío"
                // Commit before crossing the process/network boundary.
                journal.save(a)
                val sent = ArrayList(parts.indices.map { statusIntent(a, job, "sent", it) })
                val delivered = ArrayList(parts.indices.map { statusIntent(a, job, "delivered", it) })
                if (parts.size == 1) manager.sendTextMessage(job.phone, null, parts[0], sent[0], delivered[0])
                else manager.sendMultipartTextMessage(job.phone, null, parts, sent, delivered)
                SettingsStore(context).log("${job.name} · SMS solicitado (${parts.size} segmento/s)")
            } catch (e: Exception) {
                SmsProgress.submissionUnknown(job, age, mayRetry)
                job.detail += " (${e.javaClass.simpleName})"
                journal.save(a)
                SettingsStore(context).log("${job.name} · ${job.detail}")
            }
        }
    }

    private fun statusIntent(a: AlertRecord, j: SmsJob, phase: String, part: Int): PendingIntent {
        val intent = Intent(context, SmsStatusReceiver::class.java)
            .setData(Uri.parse("alertable://sms/${a.id}/${j.id}/${j.attempts}/$phase/$part"))
            .putExtra("alert", a.id).putExtra("job", j.id).putExtra("attempt", j.attempts)
            .putExtra("phase", phase).putExtra("part", part)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    }
}
