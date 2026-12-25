# AlertaBLE v1.7.1

Primera versión estable para uso personal de **Alerta BLE** sobre el entorno AndroidIDE-Rv2 validado del proyecto.

## Función principal

Alerta BLE recibe pulsaciones de **botones BLE compatibles** mediante una arquitectura de drivers y ejecuta una cadena de aviso con SMS, ubicación y llamadas. En v1.1.5 el driver físicamente validado sigue siendo **Shelly BLU Button Tough 1 ZB (SBBT-102C)** mediante BTHome v2.

- **Vigilancia activada**: una pulsación válida inicia una ALERTA real.
- **Vigilancia desactivada, app abierta**: una pulsación válida inicia una PRUEBA completa real; SMS y llamadas se realizan realmente y los SMS indican claramente que se trata de una prueba.
- Los botones desconocidos no pueden iniciar avisos.
- Los SMS se envían a todos los contactos activos independientemente de la cascada de llamadas.
- Las llamadas se realizan con la aplicación Teléfono habitual de Android/Samsung.

## Robustez BLE

La vigilancia combina:

- Foreground Service `connectedDevice`;
- escaneo BLE BTHome mediante `PendingIntent`;
- `LOCKED_BOOT_COMPLETED`, `BOOT_COMPLETED`, `USER_UNLOCKED`, `MY_PACKAGE_REPLACED` y recuperación al volver Bluetooth;
- almacenamiento Device Protected;
- `START_STICKY`;
- `CompanionDeviceManager` / `CompanionDeviceService` como refuerzo;
- Beacon Mode configurable directamente por GATT desde el móvil, sin gateway Shelly.

Para cada Shelly nuevo conviene ejecutar una vez **Comprobar baliza + buzzer Shelly**. En esta v1.0.1 ese paso se mantiene explícito para no modificar el flujo de alta que ya ha sido probado físicamente.






## Verificación de versión del APK

- `build-on-phone.sh` elimina `app/build` antes de compilar para impedir que se reutilicen artefactos antiguos.
- Tras compilar, usa el AAPT2 de AndroidIDE para leer el APK real y exige `versionCode 120` y `versionName 1.2.0`.
- Si el APK no contiene exactamente esos metadatos, el script termina con error y **no lo copia a Descargas**.

## Novedades v1.7.1 — actualizaciones automáticas y paso a la versión oficial sin desinstalar

- **Las actualizaciones se instalan sin preguntar** en Android 12 o posterior, con la vigilancia activada, la pantalla apagada y sin alerta ni llamada en curso. Hay que permitirlo una vez en **Configuración → Permitir que se instalen solas**. Si Android exige confirmar, se avisa como antes.
- El actualizador acepta las versiones oficiales en un móvil que antes usaba la clave de AndroidIDE. No cambia nada más.
- `.github/workflows/transition-apk.yml` genera una **APK de transición**: la oficial ya publicada, firmada además con la rotación de la clave antigua a la oficial. Se instala encima de una versión compilada con AndroidIDE y conserva la configuración. Detalle en `RELEASE_v1.7.1.md`.

## Novedades v1.7.0 — botón de ayuda en la pantalla de inicio

- **Widget «Pedir ayuda»**: tres toques seguidos (hasta 4 s entre cada uno) inician la misma ALERTA real que el botón físico. Uno o dos toques no hacen nada.
- Con la vigilancia desactivada se ve gris, «Ayuda apagada», y solo abre la app: nunca envía una PRUEBA.
- Se añade desde **Configuración → Botón de ayuda en la pantalla de inicio**.
- **Se retira la respuesta VOY** y el permiso de recibir SMS: Play Protect bloqueaba la instalación por ese permiso. Los contactos ya no pueden parar las llamadas por SMS; se cancelan en el móvil.
- También desaparecen las rondas extra. Al terminar las llamadas, el móvil lo dice por voz y recuerda que se puede pulsar otra vez.

## Novedades v1.6.0 — mensajes para la familia y respuesta VOY

- **Mensaje diario o semanal** a uno o varios contactos: si el botón funciona, cuánta pila le queda y la batería del móvil. Desactivado hasta que lo configures en **Configuración → Mensajes para la familia**.
- **Problemas explicados sin tecnicismos**, con lo que hay que hacer. Sustituye al «contacto responsable», que se conserva.
- **Responder VOY** para detener las llamadas. OK y VALE también valen, pero solos: «Vale, no puedo ir» ya no las detiene.
- Si nadie confirma, hasta 2 rondas más cada 5 min y un aviso por voz. Si no hay ubicación, se avisa con el domicilio escrito.
- Las llamadas entrantes solo se contestan en altavoz durante los 30 min siguientes a la última pulsación.
- Límite: un móvil apagado no puede enviar nada. Por eso, si falta el mensaje, hay que llamar. Detalle en `RELEASE_v1.6.0.md`.

## Novedades v1.5.2 — el SMS de alerta dice a qué número llamar

- Antes el SMS decía «Llama a este telefono» sin el número. Ahora escribe el número configurado en **Configuración → Identidad de origen**: «Llama al +34…; si comunica, insiste.» (primero el de llamadas; si falta, el de SMS).
- También en los SMS de ubicación. Sin un número válido configurado se mantiene el texto anterior.
- El número se fija al crear la alerta; las alertas guardadas por versiones anteriores siguen con el texto antiguo.

## Novedades v1.5.1 — primera actualización por el canal oficial

- Versión de prueba del actualizador: no cambia ningún comportamiento. Sirve para comprobar en el móvil el aviso, la descarga verificada y la instalación encima de la 1.5.0 conservando contactos, botones y ajustes.

## Novedades v1.5.0 — nuevo aspecto, más claro y sencillo

- Diseño de señalética de emergencia: un único rojo, reservado al botón de ayuda; el resto es tinta sobre papel.
- Pantalla principal ordenada por uso, contactos y botones como lista, y Configuración con cada comprobación en su propia tarjeta. Sin cambios de funcionamiento. Detalle en `RELEASE_v1.5.0.md`.

## Novedades v1.4.0 — actualizaciones desde la propia app

- Mismo modelo que Nexo Android. El código sigue **privado**; las APK firmadas y un `latest.json` se publican en el repositorio **público** `JavierRB35/alertable-updates`.
- Cada cambio que llega a `main` con la CI en verde se compila en modo *release* y se firma con la **clave de publicación de AlertaBLE** (solo existe como secreto de GitHub y en una copia privada del propietario), se comprueba su huella y se publica solo si `versionCode` es mayor que el publicado (`.github/workflows/publish-updates.yml`). Las notas para el usuario están en `.github/update-notes.json`.
- La app consulta el canal al abrirse (cada 30 min como máximo) y en segundo plano cada 6 h, aprovechando el despertador de vigilancia. Avisa con una notificación y un diálogo «Instalar actualización / Más tarde». También en Configuración → **Buscar actualizaciones**.
- Antes de abrir el instalador de Android comprueba: enlace oficial exacto, huella SHA-256, tamaño, paquete, versión superior y **mismo certificado** que la app instalada. Desde la v1.7.1 puede instalarse sin confirmar, con las mismas comprobaciones.
- **Nunca** comprueba ni instala durante una alerta. El permiso de Internet se usa solo para este canal.
- Requisitos en GitHub (una sola vez): secretos `ALERTABLE_SIGNING_KEYSTORE_BASE64`, `ALERTABLE_SIGNING_PASSWORD` y `ALERTABLE_UPDATE_PUBLISH_TOKEN`, y variable `ALERTABLE_CERT_SHA256`. Sin ellos, el flujo no publica nada.

## Novedades v1.3.1 — recordatorio mensual de PRUEBA y menor consumo en reposo

- Si pasan **30 días** sin una PRUEBA completa, aparece un aviso no crítico para hacer una. Es la única forma de detectar fallos fuera del móvil (números cambiados, SIM sin saldo, operador).
- Sin alerta activa, el bucle del servicio se ejecuta cada 5 s en lugar de cada segundo. La detección del botón no cambia. Detalle en `RELEASE_v1.3.1.md`.

## Novedades v1.3.0 — mejoras funcionales para una persona mayor

Actualización **encima** de la v1.2.0: no cambia ninguna clave de configuración. Contactos, botones, SIM, rondas, pulsaciones, textos y estado de vigilancia se conservan. Los ajustes nuevos usan claves nuevas con valor por defecto. Detalle y pruebas físicas pendientes en `RELEASE_v1.3.0.md`.

- **Contestar en altavoz durante una alerta**: si alguien devuelve la llamada durante los 30 minutos siguientes a la última pulsación, se contesta automáticamente tras ~3 s de tono. Fuera de ese tiempo no se contesta nada, tampoco durante el seguimiento de ubicación de 2 h. Las llamadas entrantes nunca se cuelgan; solo la propia llamada de alerta puede cortarse al llegar a la duración máxima (v1.2.0).
- **«OK» por SMS**: el primer SMS pide responder OK a quien se encargue. La respuesta de un contacto de esa alerta detiene las llamadas *nuevas*, avisa al resto y mantiene el envío de ubicación. Un buzón de voz no puede enviarla. Una nueva pulsación del botón reanuda las llamadas.
- **SMS más claro**: «Llama a este telefono; si comunica, insiste.»
- **Contacto responsable** (opcional): recibe un SMS si la vigilancia sigue con un problema crítico más de 15 min, un recordatorio cada 12 h, y otro al resolverse; también cuando la vigilancia se desactiva o se reactiva.
- **Desactivar vigilancia pide confirmación**. Si hay una alerta activa, se dice que se cancelará.
- **Aviso de cancelación**: los contactos que ya recibieron el aviso reciben un SMS si la alerta se cancela en el teléfono.
- **Comprobación de firma** en `build-on-phone.sh` para no generar un APK que no pueda instalarse encima.

Estas funciones revisan de forma explícita la decisión de v0.5.5/v0.5.6 («sin auto-respuesta ni SMS de confirmación»). Las salvaguardas están en `validation/check-improvements-v1.3.0.py`.

## Novedades v1.2.0 — duración máxima de cada llamada

- Un buzón de voz y una persona que contesta son, para Android, la misma llamada conectada. Un buzón, contestador o desvío largo podía mantener la línea ocupada y retrasar la llamada al siguiente contacto, consumir la fase completa de 30 min y retrasar los reintentos de SMS que esperan a que la línea quede libre.
- Nuevo ajuste en Configuración: **duración máxima de cada llamada** (sin límite, 3, 5, 8 o 12 min; por defecto **5 min**). Al alcanzarla, AlertaBLE cuelga **su propia llamada de alerta** y continúa con el siguiente contacto.
- Solo se intenta colgar **una vez** por llamada, nunca mientras el teléfono está sonando y **nunca** si durante la llamada ha entrado otra (podría ser un contacto devolviendo la llamada).
- El valor se fija al crear la alerta; las alertas guardadas por versiones anteriores conservan el comportamiento sin límite.
- Requiere el permiso **Colgar llamadas** (`ANSWER_PHONE_CALLS`). Sin él, o si Android rechaza colgar, la secuencia espera como antes y queda registrado; la salud de vigilancia lo muestra como aviso no crítico.
- Contrapartida: una persona que siga hablando al llegar al límite también quedaría cortada. Ya ha recibido el SMS con la ubicación.

## Novedades v1.1.9 — vigilancia que no se congela en reposo

- Un despertador del sistema comprueba el botón **cada 10 minutos** aunque el móvil esté en reposo profundo (Doze). Antes, si el botón dejaba de emitir, el aviso crítico podía retrasarse horas.
- En cada comprobación se reparan las rutas BLE, se esperan 15 s a la siguiente baliza y solo entonces se evalúa la salud, para no dar falsos avisos.
- Si el servicio había desaparecido, el despertador lo restaura. Nunca genera una alerta por sí mismo.
- Aviso crítico de botón no detectado con el móvil en reposo: en unos **15 minutos** como máximo.
- En Android 14+ hay que conceder **Alarmas y recordatorios** en Configuración; sin ese permiso el despertador puede retrasarse y se muestra como aviso no crítico.

## Novedades v1.1.8 — límite estricto para el SMS de alta

- El SMS informativo al añadir un contacto queda limitado a **3 solicitudes automáticas por contacto**.
- Los fallos tienen enfriamiento persistente: 1 minuto tras el primer intento y 5 minutos tras el segundo.
- El tercer intento puede terminar normalmente; si falla o queda sin confirmación, pasa a **FAILED_FINAL** y no vuelve a emitirse automáticamente.
- Abrir/cerrar la app, entrar en Configuración, reiniciar el proceso o recuperar permisos no reinicia el presupuesto.
- Editar solo el nombre de un contacto tampoco reinicia el contador.
- Para permitir otro ciclo de hasta 3 intentos es necesaria una acción explícita en Configuración: **Reintentar SMS de alta bloqueado**.
- El contador, el estado y el próximo instante de reintento quedan persistidos antes de cruzar el límite con el módem.
## Novedades v1.1.7 — endurecimiento tras auditoría

- Una **emergencia real nunca reutiliza una PRUEBA persistida**: al activar vigilancia real se cierra cualquier prueba pendiente y una activación real crea una sesión real con contactos, SIM y textos actuales.
- La acción **Cancelar prueba** de la notificación abre la misma confirmación vinculada al identificador de alerta que usa una emergencia real; una notificación antigua no puede cancelar una sesión posterior.
- El SMS informativo de alta ya no se considera enviado por el mero retorno de `SmsManager`: persiste estados **REQUESTED / SENT / DELIVERED / FAILED**, usa callbacks por segmento y conserva en cola los fallos recuperables.
- La salud de vigilancia comprueba por separado la **SIM seleccionada para llamadas**. Si está sin servicio, el escudo no puede mostrarse como verificado; un estado no comprobable queda degradado.
- Se añade CI con JDK 17 para ejecutar validaciones, pruebas unitarias y `assembleDebug` sin cambiar el baseline AndroidIDE del teléfono.

## Novedades v1.1.5 — testigo de vigilancia persistente y ligado a salud real

- La notificación de vigilancia vuelve a ser un **testigo persistente** mientras el servicio real está vivo y la vigilancia permanece activada.
- Android 13+ puede permitir deslizar una notificación de Foreground Service; si el usuario la descarta, AlertaBLE la repone **solo si la instancia viva del servicio sigue monitorizando**. No se reconstruye el estado a partir de una preferencia guardada.
- `setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE)` solicita que el testigo aparezca sin diferimiento al iniciar el servicio.
- El testigo deja de significar simplemente “servicio iniciado”: se calcula un estado `VERIFIED / DEGRADED / COMPROMISED / VERIFYING`.
- **Verificado** exige comprobación de salud reciente, Bluetooth disponible, al menos una ruta BLE operativa, heartbeat actual cuando el protocolo lo permite, permisos críticos, SIM y contactos válidos.
- El estado visible incluye hora de la última verificación y se refresca como máximo por cambios reales / minuto, no cada segundo.
- El icono de barra cambia de forma: escudo con check cuando la vigilancia está verificada; escudo con exclamación cuando está degradada/comprometida; escudo neutro mientras se verifica.
- Una degradación no genera por sí misma ruido sonoro: la política de canales de v1.1.3 se mantiene.

**Límite de plataforma:** Android conserva la capacidad del usuario de detener una app con Foreground Service desde “Apps activas/Detener”. Si el sistema detiene realmente AlertaBLE, el testigo desaparece; AlertaBLE no debe simular que sigue activa.

## Novedades v1.1.4 — vigilancia silenciosa sin reaparición

- La tarjeta silenciosa de vigilancia ya no se republica cada segundo.
- En Android/OEMs que permiten descartarla, si el usuario la cierra permanece cerrada mientras no cambie su contenido visible o se reinicie el servicio.
- La vigilancia BLE continúa activa; las emergencias y problemas críticos conservan sus canales independientes.

## Notificaciones con jerarquía clara

- La notificación permanente de vigilancia es **silenciosa** y usa el **escudo**, nunca el símbolo de alerta.
- La vigilancia normal muestra solo un texto breve: `Vigilancia activa · N botón/es supervisado/s`.
- Las **emergencias reales** tienen un canal independiente de prioridad alta, icono de alerta y acción de cancelación con confirmación.
- Los **problemas críticos** tienen otro canal independiente y solo se notifican cuando pueden impedir o comprometer la función principal.
- La pérdida de una sola de las dos rutas BLE, batería baja no crítica, aviso de señal degradada y batería del móvil entre 16–25 % quedan como diagnóstico interno, sin aviso sonoro.
- Si ambas rutas BLE fallan, el botón lleva demasiado tiempo sin aparecer, la batería del botón/móvil es crítica, falta un permiso esencial, Bluetooth está apagado o la SIM/servicio móvil no están operativos, se genera un aviso crítico.
- Al resolverse una incidencia crítica, se retira silenciosamente su notificación; no se crea un mensaje adicional de “todo correcto”.
- Al finalizar o cancelar una emergencia, la notificación de emergencia desaparece y queda únicamente el estado normal de vigilancia.

## Novedades v1.1.2 — estado crítico, Buscar botón y SMS de bienvenida

- La configuración y el estado crítico se unifican en el botón del escudo rojo/verde.
- **BUSCAR BOTÓN** aparece bajo el botón principal de alerta y permite localizar los Shelly compatibles.
- Al añadir un contacto nuevo se encola/envía un SMS informativo con instrucciones y precaución sobre el buzón de voz.

## Novedades v1.1.1 — indicador de vigilancia

- El antiguo icono de casilla marcada de la tarjeta de supervisión se sustituye por un **escudo verde no interactivo**.
- El cambio es exclusivamente visual: no modifica la vigilancia BLE, las alarmas, SMS, llamadas, ubicación ni la configuración de botones.

## Novedades v1.1.0 — arquitectura BLE multiprotocolo

- El motor de emergencia ya no conoce BTHome ni Shelly: recibe eventos BLE normalizados.
- `PanicDeviceRegistry` selecciona el driver adecuado y `ShellyBthomeDriver` encapsula el protocolo Shelly actual.
- Las pulsaciones configuradas conservan los mismos códigos internos, por lo que la actualización mantiene la configuración existente.
- Los botones autorizados en v1.0.x se migran de forma compatible como Shelly heredados hasta recibir una nueva baliza.
- El alta y la vigilancia son genéricas; el escaneo real sigue filtrado por MAC autorizada para máxima robustez en reposo.
- Beacon Mode, buzzer y Find My Device solo se muestran en dispositivos cuyo driver declare soporte Shelly.
- El watchdog por ausencia de heartbeat solo se aplica a protocolos que declaran baliza periódica.
- Minew/MOKO quedan preparados a nivel de arquitectura, pero **no se declaran compatibles todavía** hasta implementar y validar su driver real con hardware físico.

## Novedades v1.0.3 — recepción BLE redundante en reposo

- Doble ruta simultánea de recepción para botones autorizados: `PendingIntent` BLE + `ScanCallback` directo mantenido por el Foreground Service.
- Los filtros de vigilancia usan la MAC autorizada y validan BTHome en software, reduciendo dependencia del filtrado Service Data del controlador durante Doze/reposo.
- Ambas rutas convergen en un procesador sincronizado con deduplicación, por lo que una misma publicidad no puede disparar dos alertas.
- Watchdog de baliza: si faltan señales durante 60 s, renueva de forma escalonada ambas rutas sin dejar las dos inactivas a la vez.
- Refresco preventivo de las dos rutas cada 10 min mientras la vigilancia permanece activa.
- Si `CompanionDeviceManager` informa pérdida de presencia, se repara inmediatamente la escucha en vez de limitarse a registrar el evento.
- El registro de pérdidas de presencia queda limitado para evitar el ruido repetitivo observado en reposo.
- La pantalla de diagnóstico solo considera completa la escucha cuando están activas ambas rutas.
- No se modifica el motor de emergencia, SMS, llamadas, GPS ni la sesión 30 min + seguimiento hasta 2 h.

## Novedades v1.0.2 — sesión de emergencia en dos fases

- Una emergencia es una **única sesión** identificada por un solo `alertId`; nuevas pulsaciones válidas durante la sesión son reiteraciones, no alarmas apiladas.
- Cada activación válida abre/reabre **30 minutos de fase completa**: SMS generales/reintentos, ubicación y cascada de llamadas.
- Después continúa **solo el seguimiento de ubicación** hasta **2 horas desde la última activación válida**.
- Una reiteración durante el seguimiento devuelve la misma sesión a fase completa durante otros 30 minutos y desplaza el final del seguimiento a 2 horas desde esa reiteración.
- La ubicación se actualiza solo ante desplazamiento significativo o mejora fuerte de precisión y nunca más de una vez cada 5 minutos.
- A las 2 horas sin nuevas activaciones la sesión pasa a `AUTO_FINISHED` automáticamente, sin pedir confirmación al usuario.
- La cancelación manual sigue requiriendo confirmación y cancela la sesión completa.
- Los SMS de ubicación quedan marcados en el diario para que, pasada la fase completa, no puedan reactivarse reintentos de avisos generales.

## Novedades v1.0.1 — diagnóstico y robustez Shelly

- Supervisión rápida del SBBT-102C con Beacon Mode: señal reciente hasta 1 min, retrasada 1–3 min, vigilancia degradada desde 3 min y no detectado desde 5 min.
- Batería con frescura: el porcentaje solo se presenta como actual si la lectura es reciente; aviso de batería baja <=20 % y crítica <=10 %.
- Lectura BTHome del identificador de modelo (`0x17` esperado) y versión de firmware.
- La operación GATT de mantenimiento activa/verifica Beacon Mode y configura el buzzer en volumen ALTO.
- Nueva acción **Localizar botón (hacer sonar)** usando la característica oficial Find My Device.
- No se modifica el motor de emergencia, la lógica de SMS, llamadas, GPS ni la selección de gestos.

## Validaciones físicas alcanzadas antes de v1.0.0

- compilación e instalación reales en AndroidIDE-Rv2;
- recuperación de vigilancia tras reiniciar el teléfono, introducir PIN SIM y desbloquear, sin abrir AlertaBLE;
- recepción de pulsación del Shelly después del reinicio;
- Beacon Mode activado directamente desde el móvil;
- prueba de reposo prolongado durante toda la noche: primera pulsación posterior al reposo recibida correctamente sin pulsación previa de “despertar”.

## Trazabilidad

La base v0.5.7_FIX1 obtuvo una auditoría independiente de **133/133**. Las versiones posteriores añadieron el nuevo contrato PRUEBA/REAL, recuperación de arranque, CompanionDeviceManager y Beacon Mode. Los documentos `AUDIT_v*.md` y `VALIDATION.md` conservan la trazabilidad. No se afirma que la batería externa de 133 pruebas haya sido ejecutada de nuevo sobre esta v1.0.0; sí se conservan y ejecutan los contratos estructurales y de políticas incluidos en `validation/`.

## Límites conocidos

- Android puede impedir la ejecución después de **Force Stop** hasta que el usuario vuelva a abrir la aplicación.
- Apagado, batería agotada, Bluetooth desactivado, ausencia de SIM/cobertura o permisos retirados pueden impedir parte de la cadena de aviso.
- `CompanionDeviceManager` refuerza la supervivencia, pero las pulsaciones solo se aceptan cuando un driver registrado las valida y normaliza.
- BTHome cifrado se detecta pero no se descifra en esta versión.

## Entorno de compilación

- ARM64 / AndroidIDE-Rv2
- JDK 17
- SDK / target 34
- Build Tools 34.0.4
- Gradle 8.9
- AGP 8.7.3

Compilar desde la raíz del proyecto:

```sh
sh build-on-phone.sh
```

APK esperado:

```text
/storage/emulated/0/Download/AlertaBLE_v1.2.0.apk
```

El script usa deliberadamente `sh ./gradlew`, `JAVA_OPTS=-Xmx768m`, `--no-daemon`, `--max-workers=1` y el AAPT2 de AndroidIDE.

## Nota sobre firma

**Desde v1.4.0 la versión oficial es la del canal `alertable-updates`**, firmada con la clave de publicación de AlertaBLE (huella `42:7B:1E:…:12:62`). Una APK compilada en el móvil con `build-on-phone.sh` va firmada con la clave de AndroidIDE y **no se instala encima** de la oficial (ni al revés): úsala solo para pruebas en otro dispositivo. Para pasar de la clave de AndroidIDE a la oficial sin perder la configuración existe la APK de transición (`RELEASE_v1.7.1.md`).

El flujo `build-on-phone.sh` genera el APK `debug` habitual para mantener compatibilidad con las instalaciones anteriores realizadas en el teléfono. Esta es la **release funcional v1.4.0 para instalación directa**.

Desde v1.3.0, `build-on-phone.sh` compara la huella SHA-256 del certificado del APK con `EXPECTED_CERT_SHA256`. Rellénala una vez con la huella de la app instalada (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`). Si no coincide, el script falla y no copia el APK. **Nunca desinstales para resolver un conflicto de firma**: con `allowBackup=false` se perdería toda la configuración. Guarda una copia privada de `~/.android/debug.keystore` fuera del teléfono y nunca en el repositorio. Para publicar en Google Play será necesario crear y custodiar una clave de firma de publicación y generar el artefacto firmado correspondiente.

## v1.1.6 — alta de contactos y números de origen

`Añadir contacto` permite escoger un número desde la agenda del teléfono o introducirlo manualmente. La selección desde agenda usa el selector de datos de Android y el usuario revisa el nombre/número antes de guardarlo.

En Configuración puede definirse un nombre de origen opcional y los números desde los que se enviarán SMS y se realizarán llamadas. Estos datos se incluyen en el SMS informativo de alta para que el destinatario sepa de dónde llegará una alerta. Si falta alguno de los números necesarios, el SMS queda pendiente hasta completar el dato.
