# AlertaBLE v1.3.1 — recordatorio mensual de PRUEBA y menor consumo en reposo

Actualización **encima** de la v1.3.0. No cambia ninguna clave de configuración existente.

## Cambios

1. **Recordatorio de PRUEBA completa**: si pasan **30 días** sin una PRUEBA completa, la salud de vigilancia muestra un aviso **no crítico** («hace N días de la última PRUEBA completa…»). Solo una prueba real descubre fallos fuera del móvil: un contacto que cambió de número, una SIM sin saldo o un operador que bloquea SMS. En una instalación o actualización, los 30 días empiezan a contar desde la primera comprobación de salud.
2. **Ciclo en reposo más ligero**: sin alerta activa, el bucle del servicio pasa de cada **1 s** a cada **5 s**. Con alerta, cuenta atrás o prueba sigue a 1 s. La detección BLE no depende de ese bucle: una pulsación arranca el servicio y ejecuta un paso de inmediato.

Claves nuevas: `last_full_test_wall_v1`, `test_reminder_baseline_wall_v1`.

## Pruebas físicas

1. Instalar encima de la v1.3.0 y comprobar que se conserva la configuración.
2. Hacer una PRUEBA completa y comprobar que no aparece el recordatorio.
3. Con la vigilancia activa y el móvil en reposo, pulsar el botón: la alerta debe arrancar igual que antes (cuenta atrás inmediata).
4. Opcional: medir el consumo con `adb shell dumpsys batterystats` antes y después.

## Validación fuera del teléfono

- `validation/check-test-reminder-v1.3.1.py` y el resto de validaciones: OK.
- `TestReminderPolicyTest` (5 tests) en la suite JVM.
