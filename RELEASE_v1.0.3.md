# AlertaBLE v1.0.3

## Objetivo

Endurecer exclusivamente la recepción BLE del Shelly durante reposo prolongado del teléfono, a raíz de una prueba física en la que la primera pulsación no llegó a AlertaBLE y la segunda sí.

## Cambios

1. **Recepción BLE redundante**: se mantienen en paralelo un escaneo con `PendingIntent` (capaz de despertar el proceso) y un `ScanCallback` directo mientras el Foreground Service está vivo.
2. **Filtro por MAC autorizada**: durante vigilancia real se utiliza el filtro BLE más simple por dirección del botón; BTHome se valida después en software.
3. **Procesamiento sincronizado**: las dos rutas pasan por el mismo parser y deduplicador antes de permitir una alerta.
4. **Watchdog de heartbeat**: 60 s sin baliza esperada fuerzan una renovación escalonada de ambas rutas. Una ruta permanece activa mientras se renueva la otra.
5. **Refresco preventivo**: cada 10 min se renuevan ambas rutas aun cuando el estado interno continúe marcado como registrado.
6. **CompanionDeviceManager activo ante desaparición**: una pérdida de presencia provoca reparación inmediata del escaneo y recuperación del servicio; nunca se interpreta como pulsación.
7. **Diagnóstico**: la vigilancia se considera redundante solo cuando están activos PendingIntent y ScanCallback directo. Se conserva contador/motivo de reparaciones BLE.

## Límites

Ninguna aplicación Android puede garantizar recepción BLE absoluta ante teléfono apagado, Force Stop, Bluetooth desactivado, fallo de radio, pérdida real de alcance o decisiones del sistema/fabricante. Esta versión elimina dependencias evitables de AlertaBLE y añade rutas independientes para maximizar la probabilidad de recibir la primera pulsación.

## Compatibilidad

Se mantiene JDK 17 + SDK/target 34 + Build Tools 34.0.4 + Gradle 8.9 + AGP 8.7.3. No se modifica la lógica de emergencia v1.0.2.
