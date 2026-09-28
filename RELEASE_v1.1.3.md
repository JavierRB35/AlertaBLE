# AlertaBLE v1.1.3 — notificaciones esenciales y separadas

Fecha: 20 de septiembre de 2026

## Objetivo

Reducir el ruido de notificaciones y evitar que el estado normal de vigilancia use el mismo lenguaje visual que una emergencia.

## Canales

1. **Vigilancia** (`monitoring_v3`)
   - Foreground Service obligatorio.
   - Silencioso.
   - Icono de escudo.
   - Texto breve con el número de botones supervisados.

2. **Emergencias** (`emergency_v1`)
   - Solo para alertas reales activas.
   - Prioridad alta, sonido/vibración según la configuración Android del canal.
   - Icono de alerta y acción “Cancelar alerta” ligada al `alertId` y con confirmación en la app.

3. **Problemas críticos** (`critical_problems_v1`)
   - Solo para incidencias que pueden impedir o comprometer la función principal.
   - Prioridad alta.
   - Se retira silenciosamente cuando el problema queda resuelto.

El antiguo canal `problems_v3` se elimina al crear la nueva configuración de canales.

## Qué deja de generar aviso sonoro

- Una única ruta BLE pendiente si la otra sigue activa.
- Señal BLE degradada antes del umbral de pérdida crítica.
- Batería baja del botón por encima del umbral crítico.
- Batería del teléfono entre 16 % y 25 %.
- Refrescos preventivos y reparaciones internas de BLE.
- Recordatorio de que una alerta sigue activa a los dos minutos.
- Fallos de una prueba manual que no afectan a una vigilancia real activa.

## Qué sí se considera crítico

- Bluetooth apagado o permisos BLE ausentes.
- Ambas rutas de escucha BLE detenidas.
- Ningún botón autorizado/activo durante vigilancia.
- Botón con heartbeat esperado ausente durante el umbral crítico.
- Batería crítica del botón o del móvil.
- Paquete BLE cifrado/incompatible o modelo no esperado.
- Falta de permisos esenciales para SMS/teléfono/llamadas configuradas.
- SIM de SMS no seleccionada/no preparada o sin servicio móvil normal.
- Notificaciones globales o canal de problemas críticos bloqueados.
- Fallo real de recuperación/arranque del servicio de vigilancia.

## Alcance

No se modifica la lógica de activación de alarmas, SMS, cascada de llamadas, ubicación, reiteraciones, multiprotocolo ni recuperación BLE; solo se cambia la política y presentación de notificaciones y su clasificación crítica/no crítica.

## Compilación AndroidIDE-Rv2

```sh
sh build-on-phone.sh
```

APK esperado:

```text
/storage/emulated/0/Download/AlertaBLE_v1.1.3.apk
```
