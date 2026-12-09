# AlertaBLE v1.2.0 — duración máxima de cada llamada

Esta versión evita que un buzón de voz bloquee la cascada de llamadas. Android no puede distinguir un buzón de una persona: ambos son una llamada conectada. Hasta la v1.1.9 la cascada esperaba sin límite a que la línea quedara libre, así que un buzón, contestador o desvío largo retrasaba la llamada al siguiente contacto, consumía la fase completa de 30 minutos y retrasaba los reintentos de SMS que esperan a que termine la llamada.

## Política nueva

- Ajuste **Duración máxima de cada llamada**: sin límite, 3, 5, 8 o 12 minutos. Por defecto, **5 minutos**.
- Al alcanzarla, AlertaBLE cuelga **solo su propia llamada de alerta** (fase `IN_CALL` del token actual) y pasa al siguiente contacto con la pausa habitual.
- Se intenta colgar **una única vez** por llamada; si Android lo rechaza, se registra y la secuencia espera como en la v1.1.9.
- **Nunca** se cuelga mientras el teléfono está sonando.
- Si durante la llamada de alerta **entra otra llamada**, esa llamada de alerta ya no se cuelga automáticamente: la llamada viva podría ser un contacto devolviendo la llamada.
- El límite se fija al crear la alerta. Las alertas persistidas por versiones anteriores conservan el comportamiento sin límite.
- Los SMS siguen siendo independientes: todos los contactos reciben el aviso y la ubicación aunque la llamada se corte.

## Permiso «Colgar llamadas»

- Se declara `ANSWER_PHONE_CALLS` y se usa exclusivamente para `TelecomManager.endCall()` sobre la llamada de alerta.
- Se pide al elegir un límite y aparece en Configuración como tarjeta propia. Sin él, la salud de vigilancia muestra un aviso no crítico.
- `endCall()` está marcado como obsoleto por Android. Debe confirmarse en el teléfono real que cuelga.

## Contrapartida conocida

Una persona que conteste y siga hablando cuando se alcanza el límite también queda cortada. Ya ha recibido el SMS con la ubicación. Si se prefiere no cortar nunca, elegir «Sin límite».

## Validación

- Nueva regresión específica `check-call-limit-v1.2.0.py`.
- Pruebas unitarias de `CallLimitPolicy`.
- Prueba física recomendada: configurar 3 min, lanzar una PRUEBA llamando a un número que salte al buzón y comprobar que la llamada se corta hacia los 3 min y se llama al siguiente contacto.
- Baseline del móvil sin cambios: JDK 17, SDK/target 34, Build Tools 34.0.4, Gradle 8.9 y AGP 8.7.3.
