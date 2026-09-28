# Auditoría de requisitos — Alerta BLE v0.5.5-test

Esta matriz se creó después de detectar que la v0.5.4/FIX1 no había aplicado por completo un cambio visible. El objetivo es que cada acuerdo importante tenga una evidencia concreta en el código y una clasificación honesta.

| Requisito / riesgo | Estado v0.5.5 | Evidencia principal |
| --- | --- | --- |
| Activación real, sin “Activar para probar” | IMPLEMENTADO | `MainActivity.kt`: diálogo y botón positivo `ACTIVAR VIGILANCIA Y AVISOS`; validador prohíbe el texto antiguo. |
| Cancelar alerta verde y visible | IMPLEMENTADO | `activity_main.xml` + `styleCancelButton(true)`: `#2E7D32`, texto blanco, 64dp, elevación. |
| Confirmar antes de cancelar | IMPLEMENTADO | `MainActivity.kt`: `¿Cancelar la alerta activa?`. |
| Distinguir cancelar alerta de desactivar vigilancia | IMPLEMENTADO | botón verde solo visible con estado `COUNTDOWN/OPEN/UNRESOLVED`; vigilancia es control separado. |
| SMS inicial a todos, sin esperar GPS | IMPLEMENTADO | `AlertRecord.enqueue()` + `createAlert()`/`triggerFromBle()` + `SmsSender.dispatch()`. |
| SMS independientes de llamadas | IMPLEMENTADO | cola SMS por contacto y `CallCascade` separados. |
| Recuperar SMS tras pérdida de cobertura | IMPLEMENTADO | `WAITING_SERVICE`, `ServiceState`, reactivación al volver servicio. |
| Evitar reintentos infinitos | IMPLEMENTADO | `MAX_SMS_ATTEMPTS=5`; `UNKNOWN` solo un reintento. |
| Mantener SIM fijada | IMPLEMENTADO | `smsSubscription`/`callAccount` persistidos en el expediente. |
| Reiteración después de 60 s | IMPLEMENTADO | `RETRIGGER_COOLDOWN_MS`. |
| Reiteración conserva expediente | IMPLEMENTADO | se modifica y guarda `current`, no se crea otro ID. |
| Reiteración conserva callbacks SMS | IMPLEMENTADO | jobs antiguos permanecen en el mismo `AlertRecord`. |
| Reiteración no vuelve a contacto 1 | IMPLEMENTADO | aumenta `plannedCallRounds`; no se reinicia `callIndex`. |
| Reiteración desde pantalla con tracking activo | CORREGIDO EN 0.5.5 | `simulatingNow` separado de `tracking`; el GPS real ya no bloquea `TRIGGER`. |
| Feedback local en reiteración | CORREGIDO EN 0.5.5 | la ventana de feedback se mide desde `lastTriggerAge`, no desde el inicio original de la emergencia. |
| Historial de reiteraciones/origen | IMPLEMENTADO | `latestSource`, `triggerHistory`, persistencia JSON. |
| 1–5 rondas configurables | IMPLEMENTADO | `SettingsStore.callRounds.coerceIn(1,5)`. |
| Teléfono habitual, no dialer | DECISIÓN DELIBERADA | no hay `InCallService`/`ACTION_DIAL`; `TelecomManager.placeCall`. |
| No solapar llamadas | IMPLEMENTADO CON LIMITACIÓN ANDROID | `TelecomManager.isInCall()`. |
| Persona vs buzón | NO RESOLUBLE DE FORMA FIABLE EN ESTE DISEÑO | ambos se tratan como llamada en curso. |
| Manos libres al llamar | SOLICITADO; PENDIENTE PRUEBA FÍSICA | `EXTRA_START_CALL_WITH_SPEAKERPHONE=true`. |
| Contestación automática entrante | DESCARTADA DELIBERADAMENTE | no se asume rol dialer ni APIs frágiles como base de seguridad. |
| Ubicación inicial y seguimiento | IMPLEMENTADO | `LocationPolicy`, `PreciseLocationCollector`, `collectTick`. |
| Actualizar por movimiento | IMPLEMENTADO | 150 m + incertidumbre, mínimo 4 min. |
| Actualizar por mucha mejor precisión | IMPLEMENTADO | ratio 0.60 + mejora >=10 m, mínimo 60 s. |
| Automatización 30 min | IMPLEMENTADO | `AlertPolicy.WINDOW_MS`. |
| CPU despierta durante emergencia | IMPLEMENTADO Y ACOTADO | `automationWakeLock`, liberación al terminar/cancelar. |
| Vigilancia sin wake lock permanente | IMPLEMENTADO | wake lock largo solo durante emergencia. |
| Autoarranque tras reinicio normal | IMPLEMENTADO EN CÓDIGO; PENDIENTE PRUEBA SAMSUNG | boot receivers, Device Protected Storage, RESTORE, START_STICKY. |
| Force Stop / “Detener” | LIMITACIÓN ANDROID | requiere piloto/documentación; no se promete autorecuperación absoluta. |
| Multi-botón nombrado | IMPLEMENTADO | lista autorizada + nombre + activo. |
| Misma configuración de gestos para todos | IMPLEMENTADO | `triggerEvents` global. |
| Dispositivo desconocido nunca alerta | IMPLEMENTADO | `BleScanReceiver` retorna antes de disparar. |
| Alta guiada de botón | IMPLEMENTADO | sesión temporal “Añadir botón”. |
| Modo prueba BLE sin alertas | IMPLEMENTADO | escucha/identificación separada. |
| Heartbeat Shelly | IMPLEMENTADO EN PARSER/ESTADO; PENDIENTE HARDWARE | beacon → `deviceTelemetry`. |
| Shelly sin señal 45 min | IMPLEMENTADO COMO UMBRAL PROVISIONAL | `ButtonHealthPolicy.STALE_AFTER_MS`. |
| Batería Shelly <=20% | IMPLEMENTADO | `LOW_BATTERY_PERCENT`. |
| Batería inválida 255 -> desconocida | IMPLEMENTADO Y ENDURECIDO | el parser distingue campo presente/inválido y `SettingsStore` elimina una lectura antigua para no presentarla como actual. |
| Reloj monotónico heartbeat | IMPLEMENTADO | elapsed + boot, wall solo fallback. |
| BTHome cifrado | DETECTADO; DESCIFRADO PENDIENTE | se evita inventar AES-CCM sin Shelly físico/clave. |
| Autenticación criptográfica del botón | PENDIENTE HARDWARE/CIFRADO | MAC por ahora; no se presenta como autenticación. |
| Batería móvil 25/15% | IMPLEMENTADO | aviso/crítico en `healthCheck`. |
| Canal incidencias bloqueado/silenciado | IMPLEMENTADO | global enable + importance + sound. |
| Frescura última supervisión | IMPLEMENTADO | wall + elapsed + boot y UI “hace N min”. |
| Persistencia inmediata de configuración crítica | ENDURECIDO EN 0.5.5 | contactos/SIM/rondas/gestos/botones/consentimiento usan `commit()` antes de confirmarse. |
| Notificación “Cancelar” solo cuando procede | CORREGIDO EN 0.5.5 | acción condicional por alerta/simulación. |
| `OK CODIGO` / `LLAMAME` | ELIMINADO DELIBERADAMENTE | sin `RECEIVE_SMS` ni receptor de comandos. |
| Contactos fijos sin configuración especial | IMPLEMENTADO | se intenta SMS + llamada igual; fallos no bloquean los demás. |
| Supervisión remota Firebase/Cuidador | POSPUESTA | fase futura, no dependencia del aviso local. |

## Resultado de la auditoría

La v0.5.5 contiene controles estáticos que fallarán si reaparecen regresiones clave, entre ellas:

- texto “Activar para probar”;
- pérdida del color verde de cancelación;
- bloqueo del trigger de pantalla por `busy`/tracking;
- reinicio de `callIndex` en una reiteración;
- desaparición de `WAITING_SERVICE`;
- eliminación accidental del wake lock acotado;
- relajación de las comprobaciones del canal de incidencias;
- regreso del modelo de SMS entrante `OK/LLAMAME`;
- cambio accidental del stack AndroidIDE validado.

Aun así, “pasa la auditoría de código” **no equivale** a “fiabilidad demostrada en emergencia”. El siguiente nivel de evidencia debe ser la compilación real y el piloto físico con Samsung + SIM + operador + Shelly.
