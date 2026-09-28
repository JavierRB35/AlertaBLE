# AlertaBLE v1.1.0 — arquitectura BLE multiprotocolo

## Objetivo

Desacoplar la recepción BLE de Shelly/BTHome sin modificar el motor de emergencia. El objetivo es que una futura pulsera BLE pueda integrarse mediante un driver específico, manteniendo intactas SMS, ubicación, llamadas, cancelación y política de reactivación.

## Cambios

1. **Modelo común de pulsaciones**: `PanicGesture` conserva exactamente los códigos históricos usados por la configuración actual.
2. **Evento BLE normalizado**: `PanicAdvertisement` representa pulsación, batería, cifrado, modelo, firmware y huella de paquete sin exponer el formato del fabricante al motor de emergencia.
3. **Registro de protocolos**: `PanicDeviceRegistry` centraliza los drivers BLE activos.
4. **Driver Shelly aislado**: `ShellyBthomeDriver` encapsula UUID FCD2, parser BTHome, modelo esperado y capacidades específicas de Shelly.
5. **Scanner genérico**: durante vigilancia se sigue filtrando por MAC autorizada; durante alta usa los filtros aportados por los drivers registrados.
6. **Persistencia de protocolo**: cada botón puede guardar su `protocolId` y modelo. Los botones autorizados por v1.0.x se consideran Shelly/BTHome hasta que una nueva baliza confirme el protocolo, preservando la actualización.
7. **Mantenimiento condicionado**: Beacon Mode, buzzer y Find My Device solo aparecen para drivers que declaran soporte Shelly.
8. **Watchdog consciente del protocolo**: la ausencia de heartbeat solo provoca reparación por silencio en drivers que declaran heartbeat periódico. El refresco preventivo de 10 min se mantiene para todos.
9. **Alta genérica**: la interfaz deja de pedir específicamente “un Shelly” y habla de botón BLE compatible.

## Compatibilidad actual

- **Validado/activo**: Shelly BLU Button Tough 1 ZB mediante BTHome v2.
- **Arquitectura preparada**: Minew MWB02, Minew B10, MOKOSmart W6/W6R u otros pueden añadirse creando un nuevo `PanicDeviceDriver` y registrándolo en `PanicDeviceRegistry`.
- **No se declara compatibilidad física con Minew/MOKO todavía**: hace falta implementar y validar su protocolo/SDK real y probar una unidad física antes de habilitarlos.

## Motor de emergencia

No se modifica la lógica de SMS, llamadas, GPS, diario de alerta, reactivaciones ni cancelación respecto de v1.0.3.

## Entorno

Se mantiene JDK 17 + SDK/target 34 + Build Tools 34.0.4 + Gradle 8.9 + AGP 8.7.3 y el flujo `sh build-on-phone.sh`.
