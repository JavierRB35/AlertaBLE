# Respuesta técnica a la auditoría independiente — Alerta BLE v0.5.6-test-fix1

Base revisada: v0.5.5-test. La auditoría externa de 17/09/2026 ejecutó 120 JUnit: 113 correctos y 7 fallidos, agrupados en F01–F06. Esta v0.5.6 modifica la implementación para satisfacer esos criterios sin introducir dialer predeterminado, respuesta automática ni protocolos SMS de confirmación humana.

**Estado de este documento:** correcciones implementadas y verificadas estructuralmente / con políticas puras. La batería Robolectric externa debe volver a ejecutarse sobre este ZIP; no se declara superada hasta disponer de ese resultado.

| ID | Riesgo auditado | Corrección v0.5.6 | Criterio que debe repetir el auditor |
|---|---|---|---|
| F01 | `NO_SERVICE` del módem podía consumir 5 solicitudes en segundos si `ServiceState` seguía diciendo `IN_SERVICE` | `WAITING_SERVICE` conserva un cooldown aunque TelephonyManager vaya retrasado. Solo una transición OUT→IN observada permite saltarlo. El backoff para callbacks de servicio es 1, 2, 5 y 10 min; máximo 5 solicitudes reales. Se persiste `serviceLossObserved`. | `F01_noServiceCallbackMustNotBurnAllAttemptsWhileServiceStateLags` |
| F02 | Las rondas de llamadas podían consumirse sin red | `CallCascade` comprueba servicio de la SIM de forma best-effort. Si una solicitud no llega a convertirse en llamada y hay ausencia conocida de servicio, **no incrementa `callIndex`**. Queda en `WAITING_SERVICE`. Se permiten sondeos acotados cada 60 s para no bloquear posibles llamadas Wi‑Fi/IMS. | `F02_callRoundsMustRemainRecoverableAfterFiveMinutesWithoutService` |
| F03 | La acción de notificación cancelaba una emergencia sin confirmación | La acción **Cancelar alerta** es ahora un `PendingIntent` a `MainActivity`, abre el mismo diálogo de confirmación y lleva el `alertId`. `PanicService.control()` rechaza un ID antiguo. `ControlReceiver` ignora cancelaciones directas de una alerta real, cubriendo PendingIntent antiguos de versiones previas. | `F03_notificationCancellationMustRequireThePromisedConfirmation` |
| F04 | Gracia tras reinicio presentada como señal reciente; salud nunca comprobada podía verse positiva | Se separan `ageMs` (caducidad/gracia) y `signalAgeMs` (recepción real). Un beacon del boot anterior se etiqueta como anterior al reinicio y no da estado positivo. La supervisión solo se muestra verificada si hubo check fresco en el boot actual; una incidencia conocida nunca se oculta por estar antigua. | `F04_rebootGraceMustNotBeShownAsARecentButtonSignal` y `F04_neverCheckedHealthMustNotBeGreen` |
| F05 | Ubicación apagada al inicio quedaba abandonada | Se persiste `locationWaitingForAvailability`. Si ubicación/permisos no están disponibles, el intento actual se marca terminado pero recuperable. Mientras la alerta siga abierta se reevalúa; al activarse ubicación se actualiza el tipo del FGS y se reabre el seguimiento automáticamente sin duplicar el SMS inicial ni reiniciar llamadas. | `F05_locationEnabledDuringEmergencyMustResumeTracking` |
| F06 | Un SMS podía quedar `SUBMITTING` indefinidamente tras vencer la ventana | `SmsSender.reconcile()` procesa timeouts incluso fuera de la ventana, **sin emitir SMS nuevos**. Un envío sin callback pasa a `UNKNOWN` y una confirmación tardía aún puede actualizarlo. `PanicService` ejecuta esa reconciliación antes de cerrar la automatización. | `F06_expiredSmsMustNotRemainSubmittingForeverWithoutCallbacks` |

## Cambios de robustez que se mantienen de v0.5.5

- SMS inicial a todos sin esperar GPS.
- Un único reintento de seguridad para resultado `UNKNOWN` durante la ventana.
- Misma emergencia/ID al reiterar; callbacks antiguos siguen asociados.
- Reiteración no vuelve al primer contacto; añade rondas al final.
- Actualización de ubicación por movimiento **o** mejora fuerte de precisión.
- `PARTIAL_WAKE_LOCK` limitado a la automatización, no a toda la vigilancia.
- Heartbeat/Batería Shelly, batería inválida = desconocida, 45 min provisional sin señal.
- Recuperación tras boot y actualización, Device Protected Storage, BLE mediante `PendingIntent`.
- App Teléfono normal; no `ROLE_DIALER`, no auto-answer, no `OK/LLAMAME`.

## Decisiones deliberadas

- Una llamada larga o un buzón puede retrasar contactos posteriores; no se intenta distinguir persona/buzón.
- La automatización termina en estado no resuelto al vencer su horizonte; no se mantiene indefinidamente.
- BTHome cifrado se rechaza hasta validar la unidad Shelly física y su clave AES‑CCM.
- Sin backend externo, un móvil apagado/Force Stop puede quedar sin capacidad para avisar de su propia caída.

## Validación local disponible

```sh
python3 validation/validate-project.py
sh validation/test-safety-policies.sh
```

El validador contiene contratos explícitos para F01–F06. Las pruebas puras cubren el backoff de servicio, reconciliación `UNKNOWN`, tiempo monotónico y diferencia entre gracia de reboot y beacon real.

## Validación todavía obligatoria

1. Reejecutar `Pruebas_auditoria_AlertaBLE_v0.5.5.zip` contra esta v0.5.6 y exigir **0 fallos**, sin borrar ni relajar F01–F06.
2. `sh build-on-phone.sh` en AndroidIDE-Rv2.
3. Piloto físico Samsung + SIM/operador + Shelly: reposo nocturno, reboot, pérdida/recuperación de red, ubicación off→on, buzón, varias rondas, altavoz, Bluetooth off→on, Detener y Force Stop.
