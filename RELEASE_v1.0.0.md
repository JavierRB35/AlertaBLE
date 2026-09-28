# AlertaBLE v1.0.0 — Release freeze

Fecha: 2026-09-19.

## Regla de congelación

La v1.0.0 parte exactamente de v0.5.12-test-beacon. No se introduce ninguna modificación funcional en BLE, alertas, SMS, llamadas, GPS, recuperación, CompanionDeviceManager, persistencia ni Beacon Mode.

Cambios respecto a v0.5.12:

1. `versionCode`: 22 → 100.
2. `versionName`: `0.5.12-test-beacon` → `1.0.0`.
3. Nombre del APK copiado a Download: `AlertaBLE_v1.0.0.apk`.
4. La cabecera deja de mostrar `Prototipo`.
5. `Registro de prueba` pasa a `Registro de actividad`, porque el mismo registro contiene pruebas y alertas reales.
6. Documentación y contratos de versión actualizados sin relajar ninguna aserción funcional existente.

## Evidencia física previa al freeze

- Reinicio completo del teléfono: la vigilancia BLE vuelve sin abrir la app.
- El botón vuelve a ser recibido tras el reinicio.
- Con Beacon Mode activo, después de toda una noche de reposo la primera pulsación fue recibida correctamente.

## Cambios deliberadamente NO incluidos

No se automatiza Beacon Mode dentro del alta inicial del botón. El flujo explícito de configuración GATT ya probado se conserva para evitar introducir una nueva variable antes de la release.

## Criterio de aceptación en AndroidIDE

1. `sh build-on-phone.sh` termina en `BUILD SUCCESSFUL`.
2. Instalar/actualizar el APK sobre la versión existente.
3. Confirmar que contactos, botón autorizado y ajustes se conservan.
4. Confirmar `refuerzo Android OK` y Beacon Mode ya configurado en el Shelly actual.
5. Realizar una PRUEBA completa controlada y, posteriormente, una prueba de reposo con una única pulsación.
