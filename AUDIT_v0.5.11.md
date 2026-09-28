# AlertaBLE v0.5.11-test-ble-robust

Objetivo: reforzar exclusivamente la vigilancia BLE prolongada con pantalla apagada, tras comprobar físicamente que el escaneo de v0.5.10 se degradaba en reposo profundo aunque la recuperación tras reinicio funcionaba.

Cambios:

- Se mantiene el escaneo BTHome filtrado por `PendingIntent` como única fuente de pulsaciones.
- Se añade `CompanionDeviceManager` para asociar cada Shelly autorizado con Android.
- Se añade `CompanionDeviceService` para que Android pueda mantener/vincular el proceso cuando detecta presencia del dispositivo asociado.
- Un evento de presencia Companion **nunca genera una alerta**. Solo rearma `BleScanner.start(true)` y solicita `PanicService.RESTORE`.
- `RecoveryReceiver` vuelve a registrar la observación Companion tras arranque, desbloqueo, actualización o recuperación de Bluetooth.
- Los botones existentes se pueden migrar desde la propia pantalla: aparece una propuesta de asociación y el menú del botón muestra el estado del refuerzo.
- Al retirar un botón se intenta eliminar también su observación/asociación de Android.
- `SetupChecks` informa si algún botón activo sigue sin asociación Companion.

Permisos añadidos:

- `REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`
- `REQUEST_COMPANION_RUN_IN_BACKGROUND`

El segundo se utiliza porque el objetivo específico es mantener una app asistencial preparada para procesar el accesorio BLE en segundo plano prolongado. La asociación siempre requiere confirmación visible del usuario.

No se modificaron `SmsSender`, `SmsProgress`, `SmsStatusReceiver`, `CallCascade`, `LocationPolicy`, `PreciseLocationCollector`, `PanicService`, `AlertStore`, `AlertPolicy`, `BthomeParser`, `BleScanReceiver`, `BleScanner`, `SettingsStore` ni `RuntimeStorage` respecto de v0.5.10.

Prueba física de aceptación pendiente: asociar el Shelly con Android, activar vigilancia real, apagar pantalla durante varias horas y verificar una pulsación sin encender/desbloquear el teléfono.
