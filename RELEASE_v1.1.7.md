# AlertaBLE v1.1.7 — endurecimiento de seguridad y fiabilidad

Versión centrada exclusivamente en corregir los cuatro hallazgos de la auditoría del commit c96b8c8.

## R1 · Separación estricta entre PRUEBA y emergencia real

- Una sesión PRUEBA persistida no puede ser reutilizada por una activación real.
- Al activar vigilancia real se cierra cualquier PRUEBA pendiente del diario.
- Una emergencia real crea una sesión con los contactos, SIM y textos actuales.
- Una PRUEBA tampoco puede reemplazar una emergencia real activa.
- Se añade `AlertModePolicyTest`.

## R2 · Cancelación de prueba desde notificación

- “Cancelar prueba” abre `MainActivity` con confirmación explícita.
- La cancelación queda vinculada a `alertId`.
- Un `PendingIntent` antiguo no puede cancelar una alerta distinta.

## R3 · SMS informativo de alta con confirmación real

- El retorno de `SmsManager` significa “solicitud aceptada”, no “SMS enviado”.
- Se persisten los estados `REQUESTED`, `SENT`, `DELIVERED` y `FAILED`.
- Cada segmento registra callbacks de envío y entrega.
- El contacto solo sale de la cola pendiente cuando todos los segmentos confirman envío.
- Fallos de radio/cobertura permanecen recuperables en cola.
- El estado `DELIVERED` solo se usa cuando la red confirma entrega.

## R4 · Comprobación independiente de la SIM de llamadas

- `CallCascade.mobileService` se reutiliza desde la supervisión y Configuración.
- Una SIM de llamadas seleccionada pero sin servicio genera incidencia crítica.
- Un estado de red no comprobable genera degradación, nunca “vigilancia verificada”.
- Configuración muestra una fila específica “Red móvil para llamadas”.

## Validación

- Baseline sin cambios: JDK 17, SDK/target 34, Build Tools 34.0.4, Gradle 8.9 y AGP 8.7.3.
- `validation/check-hardening-v1.1.7.py` fija invariantes para R1–R4.
- GitHub Actions ejecuta validación estructural, pruebas unitarias y ensamblado debug.
- Sigue siendo necesaria la validación física indicada por la auditoría: interrupción durante prueba, cancelación desde notificación, SMS de alta sin cobertura, doble SIM y BLE tras reposo/reinicio.
