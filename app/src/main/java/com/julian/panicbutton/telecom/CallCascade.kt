package com.julian.panicbutton.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.julian.panicbutton.alert.AlertPolicy
import com.julian.panicbutton.alert.AlertRecord
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.setup.SimSelection
import java.util.UUID

/**
 * Outgoing call rounds without becoming the system/default dialer.
 *
 * Android's normal Phone app remains responsible for the call UI, answering and hanging up.
 * Alerta BLE requests each call, waits until the line is free again, then continues with the next
 * contact. A voicemail and a person answering are intentionally treated the same because Android
 * does not expose that distinction reliably without the dialer role.
 */
class CallCascade(private val context: Context) {
    companion object {
        private const val START_CONFIRM_MS = 20_000L
        private const val SERVICE_PROBE_MS = 60_000L

        fun problem(c: Context): String? = when {
            ContextCompat.checkSelfPermission(c, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ->
                "Falta permiso para realizar llamadas"
            ContextCompat.checkSelfPermission(c, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED ->
                "Falta permiso para comprobar el estado del teléfono"
            else -> runCatching {
                if (SimSelection.call(c) == null) "Selecciona una SIM para llamadas" else null
            }.getOrElse { "No se pudo comprobar la SIM de llamadas" }
        }
    }

    enum class MobileService { AVAILABLE, UNAVAILABLE, UNKNOWN }

    /**
     * Best-effort check of mobile service for the selected call account.
     *
     * First bind TelephonyManager to the exact PhoneAccountHandle. This prevents coverage on a
     * second SIM from being mistaken for availability of the selected offline SIM. Only use an
     * explicit numeric subscription id or a single-SIM fallback when the handle cannot be mapped.
     * Multiple ambiguous SIMs are UNKNOWN, never an aggregate "some SIM has service" result.
     */
    @SuppressLint("MissingPermission")
    fun mobileService(account: PhoneAccountHandle?): MobileService {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
            return MobileService.UNKNOWN
        return runCatching {
            val sm=context.getSystemService(SubscriptionManager::class.java) ?: return@runCatching MobileService.UNKNOWN
            val base=context.getSystemService(TelephonyManager::class.java) ?: return@runCatching MobileService.UNKNOWN
            val active=sm.activeSubscriptionInfoList.orEmpty()
            if(active.isEmpty()) return@runCatching MobileService.UNAVAILABLE

            if(account!=null && android.os.Build.VERSION.SDK_INT>=26) {
                val exact=runCatching { base.createForPhoneAccountHandle(account) }.getOrNull()
                if(exact!=null) {
                    val state=runCatching { exact.serviceState?.state }.getOrNull()
                    return@runCatching when(state) {
                        ServiceState.STATE_IN_SERVICE -> MobileService.AVAILABLE
                        null -> MobileService.UNKNOWN
                        else -> MobileService.UNAVAILABLE
                    }
                }
            }

            val parsed=account?.id?.toIntOrNull()?.takeIf { id -> active.any { it.subscriptionId==id } }
            if(parsed!=null) {
                val state=runCatching { base.createForSubscriptionId(parsed).serviceState?.state }.getOrNull()
                return@runCatching when(state) {
                    ServiceState.STATE_IN_SERVICE -> MobileService.AVAILABLE
                    null -> MobileService.UNKNOWN
                    else -> MobileService.UNAVAILABLE
                }
            }
            if(active.size==1) {
                val state=runCatching { base.createForSubscriptionId(active.first().subscriptionId).serviceState?.state }.getOrNull()
                return@runCatching when(state) {
                    ServiceState.STATE_IN_SERVICE -> MobileService.AVAILABLE
                    null -> MobileService.UNKNOWN
                    else -> MobileService.UNAVAILABLE
                }
            }
            MobileService.UNKNOWN
        }.getOrDefault(MobileService.UNKNOWN)
    }

    private fun accountFor(a: AlertRecord): PhoneAccountHandle? {
        if (a.callAccount.isEmpty()) a.callAccount = SettingsStore(context).callSim
        if (a.callAccount.isEmpty()) return null
        return SimSelection.call(context, a.callAccount)
    }

    @SuppressLint("MissingPermission")
    fun tick(a: AlertRecord) {
        if (!a.callsEnabled) {
            a.callDetail = "Llamadas desactivadas en configuración"
            return
        }
        if (!a.automating(context)) {
            a.callDetail = "Rondas automáticas finalizadas. La aplicación Teléfono conserva cualquier llamada abierta"
            return
        }

        val age = a.age(context)
        val journal = AlertStore(context)
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (telecom == null) {
            a.callDetail = "Servicio de telefonía no disponible"
            return
        }

        val selectedAccount=accountFor(a)
        val network=mobileService(selectedAccount)
        val inCall = runCatching { telecom.isInCall }.getOrNull()

        if (a.callToken.isNotEmpty()) {
            when (a.callPhase) {
                "REQUESTED" -> when (inCall) {
                    true -> {
                        a.callPhase = "IN_CALL"
                        a.callDetail = "Llamada gestionada por la aplicación Teléfono. Esperando a que termine"
                        return
                    }
                    false -> {
                        if (age - a.callSinceAge < START_CONFIRM_MS) {
                            a.callDetail = "Solicitando llamada mediante la aplicación Teléfono"
                            return
                        }
                        if(network==MobileService.UNAVAILABLE) {
                            // Do not consume a contact/round because a known network outage prevented
                            // the call from starting. Clear only the transient request token.
                            a.callToken=""; a.callPhase="WAITING_SERVICE"; a.callSinceAge=age
                            a.callDetail="Sin servicio móvil para llamadas. Se conserva ${a.contacts.getOrNull(a.currentContactIndex())?.name ?: "el contacto"} pendiente"
                            journal.save(a)
                            return
                        }
                        a.finishCall(age)
                        a.callDetail = "No se confirmó el inicio de la llamada. Se continúa con el siguiente contacto"
                    }
                    null -> {
                        a.callDetail = "Estado de llamada no comprobable. Se espera para no solapar llamadas"
                        return
                    }
                }
                "IN_CALL" -> when (inCall) {
                    true -> {
                        a.callDetail = "Llamada en curso. La secuencia espera a que termine"
                        return
                    }
                    false -> {
                        a.finishCall(age)
                        a.callDetail = "Llamada terminada. Se continúa con el siguiente contacto"
                    }
                    null -> {
                        a.callDetail = "No se puede confirmar que la línea esté libre. Esperando"
                        return
                    }
                }
                else -> {
                    if (inCall == true) {
                        a.callPhase = "IN_CALL"
                        a.callDetail = "Llamada en curso. Esperando a que termine"
                        return
                    }
                    if (inCall == null || age - a.callSinceAge < START_CONFIRM_MS) return
                    if(network==MobileService.UNAVAILABLE) {
                        a.callToken=""; a.callPhase="WAITING_SERVICE"; a.callSinceAge=age
                        a.callDetail="Sin servicio móvil para llamadas. La ronda queda pendiente"
                        journal.save(a)
                        return
                    }
                    a.finishCall(age)
                }
            }
        }

        val busy = runCatching { telecom.isInCall }.getOrNull()
        if (busy != false) {
            a.callDetail = if (busy == true)
                "Telefonía ocupada. La secuencia espera y no interfiere con la llamada"
            else "No se puede confirmar que la línea esté libre. Esperando"
            return
        }

        // v1.2.0: a contact replied OK by SMS. Never place another call; any open call is left to
        // the Phone app. A new press of the button clears the acknowledgement and resumes calls.
        if (a.acknowledged) {
            a.callPhase = "ACKNOWLEDGED"
            a.callDetail = "${a.acknowledgedBy} ha respondido OK. No se harán más llamadas automáticas"
            return
        }

        val maxCalls = a.contacts.size * a.plannedCallRounds.coerceAtLeast(a.callRounds)
        if (a.contacts.isEmpty() || a.callIndex >= maxCalls) {
            a.callPhase = "EXHAUSTED"
            a.callDetail = "${a.plannedCallRounds} ronda${if (a.plannedCallRounds == 1) "" else "s"} terminada${if (a.plannedCallRounds == 1) "" else "s"}"
            return
        }

        val problem = problem(context)
        if (problem != null) {
            a.callDetail = problem
            return
        }

        if (age < a.callSinceAge) {
            a.callDetail = "Línea libre unos segundos antes de la siguiente llamada"
            return
        }

        val account = selectedAccount ?: run {
            a.callDetail = "La SIM elegida para llamadas no está disponible"
            return
        }

        val selectedNetwork=mobileService(account)
        if(a.callPhase=="WAITING_SERVICE") {
            when(selectedNetwork) {
                MobileService.AVAILABLE -> {
                    a.callPhase="READY"
                    a.callDetail="Servicio móvil recuperado. Reanudando la secuencia de llamadas"
                }
                MobileService.UNKNOWN -> {
                    // The OEM cannot prove the selected subscription state. Let Telecom try rather
                    // than permanently blocking a possible Wi-Fi/IMS call.
                    a.callPhase="READY"
                }
                MobileService.UNAVAILABLE -> {
                    if(age-a.callSinceAge < SERVICE_PROBE_MS) {
                        a.callDetail="Sin servicio móvil para llamadas. Se conserva el contacto pendiente; nueva comprobación en breve"
                        return
                    }
                    // Periodic probe: Telecom may still support Wi-Fi/IMS even while cellular
                    // ServiceState is unavailable. A failed probe still does NOT consume callIndex.
                    a.callPhase="READY"
                    a.callDetail="Sin servicio celular normal. Probando de nuevo sin consumir la ronda"
                }
            }
        }

        val contact = a.contacts[a.currentContactIndex()]
        val round = a.callIndex / a.contacts.size + 1
        a.callToken = UUID.randomUUID().toString()
        a.callPhase = "REQUESTED"
        a.callSinceAge = age
        a.callDetail = "Llamando a ${contact.name} · ronda $round/${a.plannedCallRounds}"
        journal.save(a)

        runCatching {
            telecom.placeCall(Uri.fromParts("tel", contact.phone, null), Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            })
        }.onFailure {
            a.callDetail = "No se pudo solicitar la llamada (${it.javaClass.simpleName})"
            if(mobileService(account)==MobileService.UNAVAILABLE) {
                a.callToken=""; a.callPhase="WAITING_SERVICE"; a.callSinceAge=age
                a.callDetail += ". Sin servicio: se conserva el contacto pendiente"
            } else {
                a.finishCall(age)
            }
        }
    }

    /** Deliberately does not hang up; Android's Phone app owns the live call. */
    fun stopDialing(record: AlertRecord? = null) {
        val a = record ?: AlertStore(context).load() ?: return
        if (a.callToken.isNotEmpty()) {
            a.callDetail = "Alerta detenida. Si hay una llamada abierta, finalízala desde la aplicación Teléfono"
        }
    }
}
