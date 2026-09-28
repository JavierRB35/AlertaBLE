# Matriz de corrección AlertaBLE v0.5.7

Base: v0.5.6_FIX1. Esta versión no añade funcionalidad nueva.

- R01 compilación nullable: CORREGIDO en la base FIX1 mediante comprobación explícita de `alert != null`.
- R02 ubicación while-in-use: CORREGIDO. Una sesión LOCATION FGS ya adquirida se mantiene sin exigir ACCESS_BACKGROUND_LOCATION. El permiso de segundo plano solo condiciona adquirir/recuperar la capacidad desde background. Apagar ubicación no borra `locationForeground`; al volver a activarla puede retomarse la sesión.
- R03 pérdida breve de servicio SMS: CORREGIDO. `serviceLossObserved` se persiste inmediatamente al observar un estado distinto de IN_SERVICE, aunque el cooldown no haya vencido.
- R04 doble SIM: CORREGIDO. Se consulta primero `TelephonyManager.createForPhoneAccountHandle(account)` para la cuenta elegida. Con varias SIM ambiguas no se agrega la cobertura de otras SIM y se devuelve UNKNOWN.
- R05 cancelación antigua: CORREGIDO. El Intent de confirmación incorpora URI `alertable://cancel/<alertId>`, dando identidad distinta a cada PendingIntent además de validar el ID antes de cancelar.

Criterio externo pendiente: repetir sin modificar los 120 tests congelados y las 13 comprobaciones adicionales del auditor. Objetivo: 133/133. Después: build APK real en AndroidIDE y piloto Samsung/SIM/Shelly.
