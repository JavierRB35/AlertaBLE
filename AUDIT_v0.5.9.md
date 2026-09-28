# AlertaBLE v0.5.9-test · cambio controlado de modo PRUEBA/REAL

Base: v0.5.8 UI FIX1, derivada de v0.5.7 FIX1 (133/133 en la batería externa entregada por el auditor).

## Cambio funcional acordado

- Vigilancia real desactivada: **PRUEBA completa**. La misma cadena de SMS, ubicación y llamadas se ejecuta realmente, pero `AlertRecord.test=true` hace que los SMS indiquen PRUEBA / NO ES UNA EMERGENCIA.
- Vigilancia real activada: **ALERTA real**. La misma cadena usa `AlertRecord.test=false` y los mensajes indican ALERTA.
- Se elimina el interruptor manual «Marcar SMS como PRUEBA».
- Se elimina «Probar botón (sin alertas)».
- Un Shelly autorizado activa la prueba completa cuando la pantalla principal está abierta y la vigilancia real está desactivada.
- Al salir de la pantalla principal con vigilancia real desactivada se detiene el escaneo BLE de prueba, para evitar pruebas accidentales en segundo plano.

## Superficie de cambio

Archivos de producción con lógica modificada:

- `MainActivity.kt`: selección automática PRUEBA/REAL, confirmación explícita de prueba completa, escucha BLE de prueba solo con la pantalla principal abierta.
- `PanicService.kt`: `SIMULATE` pasa de simulación local a prueba completa; el modo `test` se fija explícitamente al crear la alerta. Se mantiene un overload compatible de `createAlert(Context,String)` para la batería de regresión congelada.

Archivos de seguridad que permanecen **idénticos byte a byte** frente a v0.5.8 UI FIX1: `SmsSender`, `SmsProgress`, `SmsStatusReceiver`, `AlertMessage`, `CallCascade`, `AlertPolicy`, `AlertStore`, `SmsJob`, `LocationPolicy`, `PreciseLocationCollector`, `BthomeParser`, `BleScanner`, `BleScanReceiver`, `ButtonHealthPolicy`, `SettingsStore`, `RuntimeStorage`, `RecoveryReceiver`, `ControlReceiver` y `AlertFeedback`.

## Validación local disponible en este entorno

- `validation/validate-project.py`: OK.
- `validation/test-safety-policies.sh`: OK.
- XML y referencias ViewBinding: incluidas en el validador estructural.

No se ha podido ejecutar aquí la batería Robolectric externa 133/133 ni el build Android completo porque este entorno no dispone de las dependencias/SDK descargables. La entrega debe volver a pasar la batería congelada y compilarse en AndroidIDE antes de sustituir la baseline anterior.
