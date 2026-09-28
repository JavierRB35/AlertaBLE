package com.julian.panicbutton.sms

import com.julian.panicbutton.alert.AlertPolicy
import com.julian.panicbutton.alert.SmsJob

/** Reduces asynchronous, potentially duplicate per-segment reports without implying human attention. */
object SmsProgress {
    fun sent(
        job:SmsJob, part:Int, result:Int, okCode:Int, transientErrors:Set<Int>, age:Long, mayRetry:Boolean,
        callBlockedErrors:Set<Int> = emptySet(), serviceErrors:Set<Int> = emptySet()
    ):Boolean {
        if(part !in 0 until job.parts || job.sent.containsKey(part)) return false
        job.sent[part]=result
        if(job.delivered.size==job.parts || job.sent.size!=job.parts) return true
        val failures=job.sent.values.filter { it!=okCode }
        if(failures.isEmpty()) {
            job.state="SENT"; job.detail="Envío confirmado. Entrega y lectura pendientes"
            job.waitingForService=false; job.serviceLossObserved=false
        } else if(failures.all { it in serviceErrors } && mayRetry && job.attempts < AlertPolicy.MAX_SMS_ATTEMPTS) {
            // The modem callback itself says there is no service. TelephonyManager can lag behind,
            // so the next dispatch must honour SERVICE_RECHECK_MS unless an actual OUT->IN transition
            // is subsequently observed.
            val wait=AlertPolicy.serviceRetryDelay(job.attempts) ?: AlertPolicy.SERVICE_RECHECK_MS
            job.state="WAITING_SERVICE"; job.dueAge=age+wait; job.retryable=true
            job.waitForCallEnd=false; job.waitingForService=true; job.serviceLossObserved=false
            job.detail="Sin servicio móvil/radio. Aviso conservado hasta recuperar cobertura"
        } else {
            val wait=AlertPolicy.retryDelay(job.attempts)
            if(failures.all { it in transientErrors } && wait!=null && mayRetry && job.attempts < AlertPolicy.MAX_SMS_ATTEMPTS) {
                job.state="QUEUED"; job.dueAge=age+wait; job.retryable=true
                job.waitForCallEnd=failures.any { it in callBlockedErrors }; job.waitingForService=false; job.serviceLossObserved=false
                job.detail=if(job.waitForCallEnd) "La red bloqueó el SMS durante una llamada. Se reintentará al quedar libre" else "Fallo transitorio. Reintento en ${wait/1000} s"
            } else {
                job.state="FAILED"; job.detail="Envío incompleto o fallido. Código ${failures.first()}"
                job.waitingForService=false; job.serviceLossObserved=false
            }
        }
        return true
    }

    fun delivered(job:SmsJob,part:Int) {
        if(part !in 0 until job.parts) return
        job.delivered.add(part)
        if(job.delivered.size==job.parts) {
            job.state="DELIVERED"; job.detail="Entrega confirmada por la red. Lectura no comprobada"
            job.waitingForService=false; job.serviceLossObserved=false
        }
    }

    fun timeout(job:SmsJob,age:Long,mayRetry:Boolean):Boolean {
        if(job.state!="SUBMITTING" || age-job.submittedAge<AlertPolicy.SMS_CALLBACK_TIMEOUT_MS) return false
        if(mayRetry && job.unknownRetries==0 && job.attempts<AlertPolicy.MAX_SMS_ATTEMPTS) {
            job.unknownRetries=1
            job.state="QUEUED"; job.dueAge=age+AlertPolicy.UNKNOWN_RETRY_DELAY_MS; job.retryable=true
            job.waitForCallEnd=false; job.waitingForService=false; job.serviceLossObserved=false
            job.detail="Resultado de envío desconocido. Reintento de seguridad en ${AlertPolicy.UNKNOWN_RETRY_DELAY_MS/1000} s"
        } else {
            job.state="UNKNOWN"
            job.waitingForService=false; job.serviceLossObserved=false
            job.detail=if(job.unknownRetries>0)
                "Resultado desconocido tras el reintento de seguridad"
            else "Resultado de envío desconocido; terminó la ventana antes de poder confirmarlo"
        }
        return true
    }

    fun submissionUnknown(job:SmsJob,age:Long,mayRetry:Boolean) {
        if(mayRetry && job.unknownRetries==0 && job.attempts<AlertPolicy.MAX_SMS_ATTEMPTS) {
            job.unknownRetries=1
            job.state="QUEUED"; job.dueAge=age+AlertPolicy.UNKNOWN_RETRY_DELAY_MS; job.retryable=true
            job.waitForCallEnd=false; job.waitingForService=false; job.serviceLossObserved=false
            job.detail="No se pudo confirmar la solicitud. Reintento de seguridad en ${AlertPolicy.UNKNOWN_RETRY_DELAY_MS/1000} s"
        } else {
            job.state="UNKNOWN"; job.waitingForService=false; job.serviceLossObserved=false
            job.detail="No se pudo confirmar el envío tras el reintento de seguridad"
        }
    }
}
