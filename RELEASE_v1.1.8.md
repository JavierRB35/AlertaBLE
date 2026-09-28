# AlertaBLE v1.1.8 — SMS de alta con reintentos acotados

Esta versión cierra el último riesgo detectado tras la v1.1.7: un SMS informativo de alta fallido podía quedar pendiente y volver a solicitarse en futuras entradas a la app sin un máximo global persistente.

## Política nueva

- Máximo de **3 solicitudes automáticas** por contacto y ciclo autorizado.
- Tras el primer fallo, no puede volver a solicitarse antes de 1 minuto.
- Tras el segundo fallo, no puede volver a solicitarse antes de 5 minutos.
- El tercer intento puede terminar y recibir callbacks normalmente.
- Si el tercer intento falla o queda sin confirmación, pasa a **FAILED_FINAL**.
- **FAILED_FINAL nunca se reintenta automáticamente.**
- Un nuevo ciclo solo se habilita mediante la acción explícita **Reintentar SMS de alta bloqueado** en Configuración.

## Persistencia y reinicios

Se guardan de forma persistente el número de intentos, token, estado, instante de solicitud y próximo instante permitido de reintento. Cerrar/reabrir AlertaBLE o reiniciar su proceso no reinicia el presupuesto.

Editar únicamente el nombre de un contacto conserva el presupuesto. Cambiar el número de teléfono crea, lógicamente, un destinatario distinto.

## Resto de SMS

La política de SMS de emergencia sigue separada: cada trabajo de SMS mantiene su propio máximo de 5 solicitudes y sus ventanas temporales. Las pulsaciones adicionales del botón pueden generar nuevos avisos porque son nuevas activaciones externas, no un bucle automático.

## Validación

- Validaciones estructurales: OK.
- Regresión específica `check-welcome-sms-v1.1.8.py`: OK.
- Pruebas unitarias de `WelcomeSmsPolicy`: OK.
- `assembleDebug` en CI: OK.
- Baseline del móvil sin cambios: JDK 17, SDK/target 34, Build Tools 34.0.4, Gradle 8.9 y AGP 8.7.3.
