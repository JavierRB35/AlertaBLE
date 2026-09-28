# AlertaBLE v1.0.2

## Cambio principal

La emergencia pasa a ser una única sesión con dos fases independientes:

1. **Fase completa — 30 min desde la última activación válida**: SMS generales/reintentos, ubicación y rondas de llamadas.
2. **Seguimiento — hasta 2 h desde la última activación válida**: solo ubicación y SMS derivados de cambios significativos de posición/precisión.

Una nueva pulsación válida dentro de la sesión conserva el mismo `alertId`, registra una reiteración, vuelve a abrir la fase completa 30 min y desplaza el final del seguimiento a 2 h desde esa pulsación.

A las 2 h sin nuevas activaciones la sesión finaliza automáticamente (`AUTO_FINISHED`) sin diálogo. La cancelación manual mantiene confirmación explícita y afecta a toda la sesión.

## Control de tráfico de ubicación

- desplazamiento significativo: >=150 m y superior a la incertidumbre combinada;
- mejora fuerte de precisión: se conserva la política existente;
- cualquier actualización posterior respeta un intervalo mínimo de **5 min**;
- sin movimiento ni mejora relevante no se generan SMS repetitivos.

## Compatibilidad

Se mantiene JDK 17 + SDK/target 34 + Build Tools 34.0.4 + Gradle 8.9 + AGP 8.7.3. No se modifica BLE/BTHome, selección SIM, contactos ni hardware Shelly.
