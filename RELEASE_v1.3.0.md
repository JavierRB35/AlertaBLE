# AlertaBLE v1.3.0 — mejoras funcionales para una persona mayor

Objetivo: que la persona que pulsa el botón pueda **hablar** con quien le devuelve la llamada, que la familia **se coordine** y que los **fallos silenciosos** lleguen a alguien que pueda actuar. Todo ello actualizando encima de la v1.2.0, sin tocar la configuración instalada.

## Compatibilidad con la instalación actual

- `applicationId`, nombres de ficheros de preferencias y todas las claves de v1.1.x **sin cambios**. Contactos, botones autorizados, SIM, rondas, pulsaciones, texto personal, identidad de origen y estado de vigilancia se conservan.
- Claves nuevas con valor por defecto: `auto_answer_v1` (sí), `sms_ack_v1` (sí), `cancel_notice_v1` (sí), `guardian_phone_v1` (vacío = desactivado) y el estado `guardian_*_v1`.
- El diario de alertas de v1.1.x se lee igual. Los campos nuevos (`ackHint`, `acknowledgedBy`…) tienen valor neutro si faltan.
- Los interruptores nuevos se pueden cambiar con la vigilancia activa y **no** anulan el consentimiento de avisos reales.
- `MY_PACKAGE_REPLACED` restaura la vigilancia tras actualizar, como antes.
- **Firma**: la actualización solo se instala encima si se compila en el mismo AndroidIDE que firmó la versión instalada. `build-on-phone.sh` lo comprueba cuando se rellena `EXPECTED_CERT_SHA256`. El APK que genera el CI **no** sirve para instalar en el teléfono.

## Permisos nuevos

| Permiso | Para qué | Si no se concede |
|---|---|---|
| `ANSWER_PHONE_CALLS` | Contestar una llamada entrante durante una alerta activa | No se contesta; todo lo demás funciona como en v1.1.8 |
| `RECEIVE_SMS` | Leer la respuesta «OK» de un contacto de la alerta | El SMS no pide OK y las llamadas siguen como en v1.1.8 |

Se piden una sola vez al abrir la app. Si Teléfono y SMS ya están permitidos, Android los concede sin mostrar diálogo. Su ausencia aparece como aviso no crítico y nunca bloquea la alerta básica.

## Cambios

1. **Respuesta automática en altavoz** (`telecom/AutoAnswer.kt`). Solo con una alerta o prueba `OPEN`: tras ~3 s de tono se acepta la llamada y se pide el altavoz. Una llamada en espera detrás de una llamada saliente de la cascada también se acepta, y Android retiene la saliente. Sin rol de marcador, sin `InCallService` y **nunca cuelga**.
2. **«OK» por SMS** (`sms/SmsReplyReceiver.kt`, `alert/AcknowledgementPolicy.kt`). Se acepta «OK/Okey/Okay/Vale» al inicio de un SMS corto **de un contacto de la alerta activa**. A partir de ahí:
   - no se inician más llamadas; una llamada abierta no se toca;
   - se envía al resto «X ha respondido OK y se encarga»;
   - SMS y ubicación continúan;
   - una nueva pulsación del botón anula el OK y reanuda las llamadas.

   El receptor está protegido por `BROADCAST_SMS`. No hay otros comandos por SMS: `LLAMAME` y los códigos siguen eliminados.
3. **Texto del primer SMS**: «Llama a este telefono; si comunica, insiste.» Además, «Si te encargas, responde OK a este SMS.» solo si el teléfono puede leer respuestas.
4. **Contacto responsable** (`guardian/`). Se elige entre los contactos existentes; por defecto no hay ninguno.
   - Un problema **crítico** de vigilancia que dure ≥ 15 min genera un SMS, con un recordatorio cada 12 h y otro SMS al resolverse.
   - También se avisa cuando la vigilancia se desactiva o se reactiva.
   - Si falla el envío, se reintenta a los 15 min.
   - Sin servicio móvil no se intenta.
5. **Desactivar vigilancia pide confirmación**. Si hay una alerta activa, el diálogo dice que se cancelará.
6. **Aviso de cancelación**: los contactos que ya tenían un SMS enviado reciben «la alerta se ha CANCELADO en el telefono a las HH:MM».
7. **Firma**: `build-on-phone.sh` compara la huella SHA-256 del certificado con `EXPECTED_CERT_SHA256` usando `apksigner`.

## Pruebas físicas obligatorias antes de dar por buena la v1.3.0

En el teléfono real (Samsung + SIM + Shelly), **en modo PRUEBA**:

1. Instalar encima de la versión instalada (v1.1.8 o v1.2.0) y comprobar que contactos, botones, SIM y vigilancia siguen igual.
2. Abrir la app y verificar en Configuración que los dos permisos nuevos aparecen concedidos.
3. Lanzar una prueba y llamar al móvil desde otro teléfono. Comprobar que **se contesta solo** y **en altavoz**. El altavoz en llamadas celulares depende del fabricante; si no se activa, anotarlo.
4. Llamar mientras la cascada está marcando a otro contacto: comprobar qué hace Samsung con la llamada en espera.
5. Responder «OK» desde un contacto: no hay más llamadas nuevas, el resto recibe el SMS y la pantalla muestra «Atendida».
6. Responder «OK» desde un número que no es contacto: no debe cambiar nada.
7. Pulsar el botón otra vez tras el OK: se reanudan las llamadas.
8. Cancelar la prueba: los contactos reciben el SMS de cancelación.
9. Con un contacto responsable elegido: apagar el Bluetooth 16 min y comprobar el SMS; encenderlo y comprobar el SMS de «vuelve a funcionar».
10. Desactivar la vigilancia (diálogo de confirmación + SMS al responsable) y reactivarla.

## Validación realizada fuera del teléfono

- `validation/validate-project.py`, `check-hardening-v1.1.7.py`, `check-welcome-sms-v1.1.8.py`, `check-beacon-mode.sh`, `check-ble-idle-resilience.sh`, `check-boot-recovery.sh` y el nuevo `check-improvements-v1.3.0.py`: OK.
- Pruebas unitarias de la lógica pura, compiladas con kotlinc: `AcknowledgementPolicyTest`, `GuardianPolicyTest`, `AlertMessageTest` y `LocationPolicyTest` → 43/43.
- Comprobación de firma de `build-on-phone.sh` con un `apksigner` simulado: huella vacía (aviso), coincidente (OK), coincidente con prefijo `SHA256:` (OK) y distinta (error, no copia).
- Compilación completa y `testDebugUnitTest`: en el CI de GitHub de la rama.

## Integración con v1.1.9 y v1.2.0 (añadido al publicar como v1.3.0)

Esta rama se desarrolló como «v1.2.0» en paralelo con la v1.2.0 publicada (duración máxima de cada llamada). Se integra encima de ella como **v1.3.0 (versionCode 130)**, conservando ambas:

- El límite de duración solo cuelga **la propia llamada de alerta**. Si durante ella suena o se contesta automáticamente una llamada entrante, el límite queda anulado para esa llamada (`AutoAnswer.answeredWithin`), para no cortar al contacto que devuelve la llamada.
- Un mismo permiso (`ANSWER_PHONE_CALLS`) sirve para contestar y para colgar; en Configuración aparecen las dos filas.
- Prueba física añadida: con límite de 3 min y contestación activada, lanzar una PRUEBA, llamar al móvil desde otro contacto mientras suena la llamada de alerta y comprobar que la llamada contestada **no** se corta a los 3 min.
