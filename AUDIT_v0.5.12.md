# AlertaBLE v0.5.12-test-beacon — cambio mínimo para Beacon Mode

## Objetivo

Corregir la debilidad física observada con el Shelly BLU Button Tough 1 ZB (SBBT-102C): después de reposo prolongado, una primera pulsación podía servir para despertar la vigilancia y la siguiente sí era recibida como evento de alarma.

La documentación técnica oficial de Shelly para SBBT-102C indica:

- Beacon Mode: anuncios periódicos cada ~12 s;
- modo normal: anuncio periódico cada ~15 min;
- eventos de botón: anuncio de ~1500 ms;
- servicio Shelly: `de8a5aac-a99b-c315-0c80-60d4cbb51225`;
- característica Beacon Mode: `cb9e957e-952d-4761-a7e1-4416494a5bfa`;
- valor `0`: desactivado; valor `1`: activado;
- emparejamiento BLE: 4 pulsaciones rápidas o mantener 10 s, ventana aproximada de 1 min.

## Alcance deliberadamente pequeño

Se añade un único componente de producción nuevo:

- `ble/ShellyBeaconConfigurator.kt`

Y se modifica únicamente `MainActivity.kt` para exponer la operación manual **Comprobar / activar baliza Shelly**.

No se modifican los componentes críticos de emergencia de v0.5.11:

- `PanicService.kt`
- `SmsSender.kt`, `SmsProgress.kt`, `SmsStatusReceiver.kt`
- `CallCascade.kt`
- `LocationPolicy.kt`, `PreciseLocationCollector.kt`
- `AlertStore.kt`, `AlertPolicy.kt`
- `BthomeParser.kt`, `BleScanReceiver.kt`, `BleScanner.kt`
- `SettingsStore.kt`, `RuntimeStorage.kt`
- `CompanionSupport.kt`, `AlertaCompanionService.kt`
- `RecoveryReceiver.kt`

La comparación SHA-256 contra el ZIP v0.5.11 confirma igualdad byte a byte de esos archivos.

## Flujo de configuración

1. La vigilancia debe estar desactivada para editar el botón.
2. Al elegir **Comprobar / activar baliza Shelly**, AlertaBLE detiene temporalmente su scanner BTHome.
3. Esto es intencionado: las 4 pulsaciones rápidas necesarias para entrar en emparejamiento no pueden disparar accidentalmente una PRUEBA completa.
4. El usuario hace 4 pulsaciones rápidas y pulsa **CONFIGURAR**.
5. Android crea/recupera el vínculo BLE (`createBond`).
6. AlertaBLE conecta por GATT al Shelly.
7. Lee Beacon Mode; si ya vale `1`, termina como verificado.
8. Si vale `0`, escribe `0x01` y vuelve a leer la característica.
9. Solo declara éxito si la lectura posterior devuelve `1`.
10. Se cierra GATT y se rearma el scanner BTHome normal.

La configuración de baliza no llama a `PanicService.TRIGGER`, `PanicService.SIMULATE`, `SmsSender` ni `CallCascade`.

## Validación local

- `python3 validation/validate-project.py` — OK
- `sh validation/test-safety-policies.sh` — OK
- `sh validation/check-beacon-mode.sh` — OK
- `sh validation/run-regression-audit.sh` — OK

No se declara recompilación APK en este entorno porque no dispone del SDK/Gradle descargados y no tiene acceso de red. La compilación final debe realizarse en el AndroidIDE-Rv2 validado del teléfono.

Tampoco se declara una nueva ejecución 133/133: esa batería externa necesita sus dependencias Robolectric/Gradle. El cambio se ha mantenido fuera de las clases cubiertas por la lógica crítica auditada y debe volver a ejecutarse antes de convertir esta versión en baseline final.

## Prueba física de aceptación

Tras compilar/instalar:

1. desactivar vigilancia real;
2. abrir el menú del Shelly autorizado;
3. elegir **Comprobar / activar baliza Shelly**;
4. hacer 4 pulsaciones rápidas;
5. pulsar **CONFIGURAR** y aceptar cualquier diálogo de vinculación Android;
6. exigir mensaje **Beacon Mode activado/verificado**;
7. activar vigilancia real;
8. apagar pantalla y dejar el teléfono en reposo prolongado;
9. comprobar que una sola pulsación configurada del Shelly genera la alerta, sin una pulsación previa de “despertar”.
