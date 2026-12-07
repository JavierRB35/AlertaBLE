# Verificación de Alerta BLE 0.5.7-test-fix1

Fecha de trabajo: 17 de septiembre de 2026.

## Origen de esta versión

La v0.5.6 parte de la v0.5.5 auditada externamente. Esa auditoría ejecutó 120 pruebas JUnit: 113 correctas y 7 fallidas, agrupadas en seis hallazgos F01–F06. Dos eran de prioridad alta porque podían consumir oportunidades de SMS o llamadas durante una pérdida de servicio móvil.

La v0.5.6 está dedicada a corregir esos seis criterios sin cambiar las decisiones de arquitectura ya acordadas: Android/Samsung sigue siendo la aplicación Teléfono, no hay auto-respuesta, no se procesan comandos SMS de confirmación y la automatización sigue siendo acotada.

## Correcciones F01–F06

### F01 · NO_SERVICE con ServiceState retrasado

- un callback del módem `NO_SERVICE`/`RADIO_OFF` pasa el trabajo a `WAITING_SERVICE`;
- si TelephonyManager no llegó a observar la caída, se respeta un backoff mínimo aunque siga informando `IN_SERVICE`;
- backoff de pérdida de servicio: 1, 2, 5 y 10 minutos según el intento consumido;
- una transición OUT→IN realmente observada sí puede adelantar la recuperación;
- máximo duro de 5 solicitudes SMS reales;
- `serviceLossObserved` se persiste para sobrevivir a recreaciones del proceso.

Objetivo de regresión externo: `F01_noServiceCallbackMustNotBurnAllAttemptsWhileServiceStateLags`.

### F02 · Rondas de llamada durante ausencia de servicio

- una llamada que no llega a comenzar y coincide con una ausencia conocida de servicio pasa a `WAITING_SERVICE`;
- **no incrementa `callIndex`** y, por tanto, no consume el contacto ni la ronda;
- al recuperar servicio se reanuda desde el contacto pendiente;
- se permiten sondeos acotados cada 60 s sin consumir la ronda para no bloquear ciegamente posibles capacidades Wi‑Fi/IMS del sistema;
- no se introduce rol de dialer ni control de llamadas entrantes.

Objetivo: `F02_callRoundsMustRemainRecoverableAfterFiveMinutesWithoutService`.

### F03 · Cancelación desde la notificación

- `Cancelar alerta` en la notificación ya no ejecuta un broadcast que cancele directamente;
- abre `MainActivity` con la acción `CONFIRM_CANCEL`;
- muestra confirmación explícita antes de cancelar;
- el PendingIntent queda ligado al `alertId` de la emergencia concreta;
- una acción antigua no puede cancelar una alerta posterior;
- `ControlReceiver` ignora como red de seguridad una cancelación broadcast de una alerta real.

Objetivo: `F03_notificationCancellationMustRequireThePromisedConfirmation`.

### F04 · Indicadores de supervisión y señal tras reinicio

- el periodo de gracia tras reinicio sirve solo para decidir vencimiento, **no** como evidencia de recepción BLE;
- la UI usa `signalAgeMs()` para la edad real de un beacon/pulsación;
- una señal del arranque anterior se etiqueta como anterior al reinicio y no se muestra verde;
- una supervisión que nunca se ha ejecutado, que pertenece a otro arranque o que ya está antigua queda como pendiente/no verificada;
- solo una comprobación reciente del arranque actual y sin incidencias puede mostrarse positiva.

Objetivos: `F04_rebootGraceMustNotBeShownAsARecentButtonSignal` y `F04_neverCheckedHealthMustNotBeGreen`.

### F05 · Ubicación activada durante una emergencia

- “ubicación no disponible” se representa como estado recuperable mediante `locationWaitingForAvailability`;
- mientras la alerta siga dentro de su ventana se reevalúan permisos y estado del sistema;
- al volver a estar disponible se reabre la búsqueda pendiente sin duplicar el SMS inicial ni reiniciar llamadas;
- el foreground service intenta incorporar dinámicamente el tipo `location` cuando Android lo permite.

Objetivo: `F05_locationEnabledDuringEmergencyMustResumeTracking`.

### F06 · SMS SUBMITTING después de vencer la ventana

- la conciliación de callbacks/timeout queda separada de la autorización para emitir nuevos SMS;
- `SmsSender.reconcile()` puede convertir un `SUBMITTING` vencido en `UNKNOWN` aunque la automatización ya haya terminado;
- no se genera ningún nuevo SMS fuera de plazo;
- un callback tardío del mismo intento puede seguir reconciliándose con el expediente persistido.

Objetivo: `F06_expiredSmsMustNotRemainSubmittingForeverWithoutCallbacks`.

## Robustez adicional conservada

- aviso inicial a todos los contactos sin esperar GPS;
- una reiteración aceptada conserva el mismo expediente y callbacks anteriores, amplía la ventana, añade nuevos SMS y rondas y mantiene la posición de llamadas;
- cooldown de 60 s anti-ráfaga;
- actualización de ubicación por movimiento significativo o por mejora fuerte de precisión aunque no haya movimiento;
- `PARTIAL_WAKE_LOCK` acotado al horizonte de automatización, nunca permanente durante vigilancia normal;
- heartbeat y batería BTHome, lectura inválida = desconocida;
- autodiagnóstico de Bluetooth, permisos, SIM, servicio móvil, batería, notificaciones y canal de incidencias;
- recuperación por `LOCKED_BOOT_COMPLETED`, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, Device Protected Storage, `START_STICKY` y escucha BLE con `PendingIntent`;
- varios botones autorizados, nombres propios y gestos globales configurables;
- SMS a todos los contactos independientemente de las llamadas;
- 1–5 rondas de llamadas y solicitud de altavoz en cada llamada saliente.

## UI de seguridad comprobada por contrato

- el control de activación dice **ACTIVAR VIGILANCIA Y AVISOS**;
- el diálogo dice **Activar vigilancia y avisos reales** y no contiene “Activar para probar”;
- con alerta real activa aparece **CANCELAR ALERTA ACTIVA**, fondo verde `#2E7D32`, texto blanco y confirmación;
- después de cancelar desaparece el botón verde; `DESACTIVAR VIGILANCIA` permanece como control distinto;
- el seguimiento GPS real no bloquea una reiteración manual desde la pantalla.

## Stack AndroidIDE preservado

- JDK 17;
- SDK/target 34;
- Build Tools 34.0.4;
- AGP 8.7.3;
- Gradle wrapper 8.9 completo;
- `core-ktx 1.13.1`;
- sin `org.gradle.jvmargs`;
- `build-on-phone.sh` usa `JAVA_OPTS=-Xmx768m`, `--no-daemon`, `--max-workers=1`, AAPT2 de AndroidIDE y copia el APK a Download.

## Pruebas ejecutadas aquí sobre v0.5.7

```text
python3 validation/validate-project.py
OK: v0.5.7 structural contract passed ...

sh validation/test-safety-policies.sh
OK: safety policy smoke tests
```

Estas pruebas verifican estructura, contratos críticos y políticas puras, pero **no equivalen a la batería Robolectric externa**.

## Batería externa pendiente de repetir

El paquete independiente aportado para la v0.5.5 requiere JDK 17, Gradle y dependencias Robolectric/Android descargadas. En este entorno aislado no están disponibles esas dependencias y no hay acceso de red para resolverlas, por lo que **no se declara aquí que las 133 pruebas externas hayan pasado sobre v0.5.7**.

La aceptación de código exige repetir el paquete externo sin eliminar ni relajar los siete tests fallidos originales y obtener 133/133 y 0 fallos. Si alguno continúa fallando, se corrige antes del piloto físico.

## Después de superar la regresión externa

La compilación Android completa y el piloto físico siguen siendo obligatorios: Samsung/One UI real, SIM/operador, pantalla apagada, reinicios, pérdida/recuperación de cobertura, Bluetooth, ubicación off→on, llamadas/buzón, altavoz efectivo, “Detener”, Force Stop y Shelly físico/BTHome. Un resultado correcto en JVM no demuestra estos comportamientos de hardware y sistema.


## Auditoría v0.5.6 incorporada como criterio de regresión

La auditoría posterior de v0.5.6 acreditó 120/120 en la copia con el FIX de nulabilidad, pero añadió 13 pruebas y encontró R02-R05. La v0.5.7 se limita a corregir esos cuatro recorridos. El criterio de aceptación externo es mantener los 120 tests congelados y superar además las 13 pruebas nuevas (objetivo 133/133), sin modificar sus aserciones.

## v0.5.9-test

Cambio controlado: PRUEBA y ALERTA comparten ahora la misma cadena real de SMS/ubicación/llamadas; solo cambia la etiqueta del mensaje según `AlertRecord.test`. Se elimina el selector manual de PRUEBA y la prueba BLE aislada. Ver `AUDIT_v0.5.9.md`.

Validación local de esta entrega: `validate-project.py` OK y `test-safety-policies.sh` OK. La batería externa Robolectric 133/133 debe repetirse sobre este ZIP exacto antes de declararlo nueva baseline.


## v0.5.11 BLE robust

Se añadieron contratos estructurales para verificar que CompanionDeviceManager/CompanionDeviceService están declarados, que la recuperación de arranque rearma la observación y que una presencia Companion no puede invocar TRIGGER ni SIMULATE.


## v0.5.12 Beacon Mode directo

Se añade una operación GATT aislada para leer/activar/verificar Beacon Mode en el Shelly SBBT-102C. Durante la ventana de 4 pulsaciones de emparejamiento se detiene temporalmente el scanner BTHome, evitando que esas pulsaciones puedan iniciar una prueba completa. Los módulos críticos de SMS, llamadas, GPS, alerta, parser y scanner permanecen byte a byte iguales a v0.5.11.

Validaciones locales añadidas: `validation/check-beacon-mode.sh` y contratos equivalentes en `validate-project.py`. La compilación AndroidIDE y la prueba física de reposo prolongado siguen siendo obligatorias.

## v1.0.0 Release freeze — 19 de septiembre de 2026

La v1.0.0 congela la lógica de v0.5.12. Los únicos cambios de código/recurso son metadatos de versión y dos textos de presentación (`Prototipo` y `Registro de prueba`). No se modifica la lógica de BLE, Beacon, alerta, SMS, llamadas, GPS, recuperación, CompanionDeviceManager ni persistencia.

Evidencia física previa: recuperación BLE tras reinicio sin abrir la app y recepción de la primera pulsación después de toda una noche de reposo con Beacon Mode activo.

La auditoría externa 133/133 corresponde a la baseline v0.5.7_FIX1. No se atribuye ese resultado a v1.0.0 sin una nueva ejecución externa. Los contratos incluidos en `validation/` se mantienen como regresión local y no se han relajado salvo las expectativas de número/nombre de versión.


## v1.0.1 Diagnóstico y robustez Shelly — 19 de septiembre de 2026

Cambios limitados a la capa BLE/Shelly: heartbeat de 12 s documentado para SBBT-102C, estados 1/3/5 min, frescura de batería, device type 0x17, firmware, Beacon Mode + buzzer HIGH y Find My Device. No se modifica el motor de emergencia, SMS, llamadas, GPS ni la política de gestos.

Validación local ejecutada: `validation/validate-project.py`, `validation/test-safety-policies.sh`, `validation/check-beacon-mode.sh`, `validation/run-regression-audit.sh` y contrato de boot recovery. La compilación Android completa no pudo ejecutarse en el entorno de análisis porque el wrapper necesitaba descargar Gradle 8.9 y dicho entorno no tiene acceso de red. Debe ejecutarse `sh build-on-phone.sh` en AndroidIDE-Rv2, donde el baseline Gradle/SDK ya está validado.

Prueba física obligatoria antes de considerar cerrada la v1.0.1: buzzer HIGH, Find My Device, modelo/firmware visibles y prueba prolongada con pantalla apagada/Doze para confirmar que el aviso a los 3 min no genera falsos positivos.


## v1.0.2 Sesión de emergencia en dos fases — 19 de septiembre de 2026

Validación local ejecutada: `validation/run-regression-audit.sh` OK y `validation/check-boot-recovery.sh` OK. El smoke test verifica de forma explícita que a los 31 min los SMS generales ya no pueden reintentarse, los SMS de ubicación sí, y a las 2 h tampoco pueden emitirse/reintentarse los de ubicación. La compilación Gradle completa no puede ejecutarse en este entorno porque `services.gradle.org` no es accesible; debe confirmarse en AndroidIDE-Rv2 con `sh build-on-phone.sh`.

## Contrato añadido en v1.0.2

- 30 min de fase completa y 2 h de seguimiento desde la última activación válida.
- Reiteración conserva `alertId` y reinicia ambos horizontes relativos.
- Tras 30 min, solo SMS de ubicación (`trackingOnly`) pueden emitirse/reintentarse.
- Actualización de ubicación limitada a un mínimo de 5 min.
- Fin automático `AUTO_FINISHED` a las 2 h sin confirmación.
- Cancelación manual sigue ligada al `alertId` y exige confirmación.

## v1.0.3 Robustez BLE en reposo — 19 de septiembre de 2026

Motivo: prueba física con teléfono en reposo en la que la primera pulsación del Shelly no llegó al registro BLE y una segunda pulsación sí fue recibida.

### Contrato añadido

- dos rutas BLE simultáneas durante vigilancia: PendingIntent + ScanCallback directo del Foreground Service;
- vigilancia de botones autorizados filtrada por MAC; BTHome se valida en software;
- parser/deduplicador sincronizado compartido por ambas rutas;
- watchdog: 60 s sin baliza esperada => reparación escalonada de ambas rutas;
- refresco preventivo de ambas rutas cada 10 min;
- CompanionDeviceService repara la escucha también en `onDeviceDisappeared`;
- pérdida de presencia Android nunca se interpreta como emergencia;
- diagnóstico verde de vigilancia solo cuando ambas rutas están registradas;
- no se añade wakelock permanente de monitorización.

### Resultado en este entorno

`validation/run-regression-audit.sh`: OK.

Incluye:

- contrato estructural v1.0.3: OK;
- políticas críticas: OK;
- mantenimiento GATT Shelly: OK;
- contrato BLE idle resilience: OK.

La compilación Gradle completa no puede ejecutarse aquí porque el wrapper 8.9 necesita `services.gradle.org` y este entorno no tiene acceso de red a ese host. Debe verificarse en AndroidIDE-Rv2 con `sh build-on-phone.sh` y después repetirse una prueba física de reposo prolongado exigiendo recepción con una sola pulsación.


## v1.1.0 Arquitectura BLE multiprotocolo — 19 de septiembre de 2026

### Contrato añadido

- `PanicGesture` contiene la semántica común de pulsaciones y conserva los códigos persistidos de v1.0.x.
- `PanicAdvertisement` desacopla al motor de emergencia del formato nativo del fabricante.
- `PanicDeviceDriver` + `PanicDeviceRegistry` centralizan detección, filtros de alta, heartbeat esperado y capacidades específicas.
- `ShellyBthomeDriver` es el único driver activo/validado en esta entrega y encapsula UUID FCD2 + BTHome v2.
- `BleScanReceiver` ya no parsea BTHome directamente.
- dispositivos v1.0.x sin `protocolId` se interpretan como Shelly heredados para no romper instalaciones existentes.
- mantenimiento GATT Shelly solo se ofrece cuando el driver lo declara.
- el watchdog por silencio excluye futuros protocolos sin heartbeat periódico; el refresco preventivo general se conserva.

### Resultado en este entorno

`validation/run-regression-audit.sh`: OK.

La compilación Android completa no se ejecutó aquí porque no existe el SDK Android 34/AAPT2 del entorno AndroidIDE en este contenedor. Debe confirmarse en el teléfono con `sh build-on-phone.sh`. La compatibilidad Minew/MOKO queda pendiente de driver específico + prueba física; no se simula ni se adivina su protocolo.

## v1.1.1 Indicador de vigilancia — 20 de septiembre de 2026

- Sustituido `@android:drawable/checkbox_on_background` por `@drawable/ic_status_shield`.
- El nuevo vector usa `@color/brand_action_green` y no representa un control interactivo.
- No se modifica código del motor BLE, servicio de emergencia, SMS, llamadas ni ubicación.
- El contrato estructural verifica explícitamente que el checkbox antiguo ya no está presente en `activity_main.xml`.


## v1.1.2 Estado crítico, búsqueda y alta de contactos — 20 de septiembre de 2026

- El estado superior se ha reducido a un único botón `settingsButton` con escudo dinámico rojo/verde.
- `SetupChecks.criticalStatus()` excluye pruebas físicas y diagnósticos no esenciales, pero exige permisos/ajustes necesarios para SMS, llamadas activadas, BLE, ubicación, notificaciones y fiabilidad en segundo plano.
- `findDeviceButton` queda debajo del botón principal y reutiliza el localizador Shelly validado; con varios dispositivos compatibles ofrece selección.
- `ContactWelcomeSms` usa la SIM SMS seleccionada y solo retira la cola persistente tras solicitar correctamente el envío.
- El alta nueva encola el SMS; la edición no duplica el mensaje; la eliminación limpia pendientes.


## v1.1.3 Notificaciones esenciales — 20 de septiembre de 2026

- La notificación obligatoria del Foreground Service usa escudo y canal silencioso.
- Emergencias reales y problemas críticos tienen canales e IDs independientes.
- Una sola ruta BLE caída, batería baja no crítica y batería del móvil 16–25 % son avisos internos, no notificaciones sonoras.
- Ambas rutas BLE caídas, permisos esenciales, Bluetooth apagado, ausencia crítica de heartbeat, batería crítica y fallos de SIM/servicio se mantienen como incidencias críticas.
- La resolución de un problema crítico cancela su notificación sin generar un aviso de “todo correcto”.
- La notificación de emergencia desaparece al cancelar/finalizar y queda solo la vigilancia silenciosa.

Validación estructural: `validation/run-regression-audit.sh`. La compilación Android completa debe confirmarse en AndroidIDE-Rv2 con `sh build-on-phone.sh`.


## v1.1.4 Notificación de vigilancia descartable — 20 de septiembre de 2026

- Corregida la republicación de la notificación silenciosa de vigilancia en cada ciclo de 1 s.
- La tarjeta de vigilancia solo se actualiza cuando cambia su contenido visible (estado de vigilancia/prueba o número de botones).
- Si Android/Samsung permite descartarla, no reaparece inmediatamente por iniciativa de AlertaBLE.
- Un reinicio real del servicio puede volver a mostrarla porque `startForeground()` necesita publicar una notificación.
- Se mantienen intactos los canales independientes de emergencia y problemas críticos.
- `validate-project.py`, regresión estructural, políticas de seguridad, resiliencia BLE y recuperación tras arranque: OK.


## v1.1.5 Testigo persistente ligado a salud — 20 de septiembre de 2026

- La notificación de vigilancia se restaura tras un descarte manual únicamente si `PanicService.instance` sigue vivo y la vigilancia continúa activa.
- Se usa `deleteIntent` para detectar el borrado por el usuario; `NotificationManager.cancel()` de la propia app no dispara ese recorrido.
- Se solicita `FOREGROUND_SERVICE_IMMEDIATE` para evitar diferimiento de visibilidad al arrancar.
- El estado verde exige verificación reciente; degradado/comprometido tienen icono y texto distintos.
- La hora de verificación actúa como indicador visible de frescura sin volver al `notify()` cada segundo.
- Se preserva la separación de canales silencioso / emergencia / problema crítico.
- Debe probarse físicamente en el Samsung objetivo: deslizar la tarjeta, confirmar reposición; detener AlertaBLE desde “Apps activas”, confirmar que NO se repone; apagar Bluetooth, confirmar transición a estado comprometido.

## v1.1.6 contactos/origen

- `Añadir contacto` ofrece agenda o entrada manual.
- La agenda usa `ACTION_PICK` + `Phone.CONTENT_TYPE`; no se declara `READ_CONTACTS`.
- El contacto importado se revisa en el mismo diálogo antes de guardar.
- El SMS de alta diferencia número registrado y número(s) de origen.
- Los números de origen se validan con la misma normalización que los destinatarios.
- Si falta origen, el SMS de bienvenida permanece en cola.

## v1.2.0 — revisión explícita de la decisión de v0.5.5/v0.5.6

A petición del propietario, y para el uso previsto (una persona mayor), se revisa la decisión «sin auto-respuesta ni SMS de confirmación». Desde v1.2.0:

- Se contesta automáticamente una llamada entrante **solo durante una alerta activa**. No hay rol de marcador ni `InCallService`, y la app nunca cuelga.
- Se acepta un único SMS de respuesta, «OK», **solo de un contacto de la alerta activa**. Detiene las llamadas nuevas y nada más. `LLAMAME` y los códigos siguen eliminados.

Los nuevos contratos están en `validation/check-improvements-v1.2.0.py`. Las pruebas físicas pendientes están en `RELEASE_v1.2.0.md`.
