# AlertaBLE v1.7.1 — actualizaciones automáticas y paso a la versión oficial

## Actualizaciones sin preguntar

- Android 12 o posterior permite que una app se actualice a sí misma sin confirmar. Antes hay que activar una vez «Permitir de esta fuente» para AlertaBLE (**Configuración → Permitir que se instalen solas**).
- Se instala en la revisión periódica de la vigilancia, con la pantalla apagada y sin alerta, prueba ni llamada en curso. Se vuelve a comprobar justo antes de instalar.
- Pasa las mismas comprobaciones que una actualización manual: enlace oficial, huella, tamaño, paquete, versión superior y firma.
- La app se reinicia y la vigilancia se restaura sola. Durante esos segundos no puede recibir el botón, como en cualquier actualización.
- Si Android pide confirmar, o falla 3 veces, esa versión se ofrece como antes. El Bloqueador automático de Samsung puede impedir la instalación.
- Android irá exigiendo un `targetSdk` más alto para no preguntar.

## Pasar a la versión oficial sin desinstalar

Un móvil con AlertaBLE compilada en AndroidIDE no admite encima la versión oficial, porque llevan claves distintas. Desinstalar borra contactos, botones y ajustes.

### Cambio en la app

El actualizador exigía que cada versión llevara todas las claves que hubiera tenido la app instalada. Tras pasar a la clave oficial habría rechazado las siguientes versiones. Ahora exige la clave **actual**, igual que Android. Una APK con otra clave se sigue rechazando.

### APK de transición

- Es la APK oficial ya publicada, firmada con la rotación de clave de Android (clave antigua → oficial). No se publica en el canal.
- En Android 13 o posterior, el móvil queda con la firma oficial y recibe las siguientes versiones desde la app.
- Solo sirve para apps firmadas con la clave de AndroidIDE cuya huella es `21:B6:19:13:…:CD:95:62`.

Para generarla, con la versión ya publicada en el canal:

1. Guardar la clave antigua en base64 como secreto `ALERTABLE_OLD_KEYSTORE_BASE64`. Nunca en el repositorio.
2. Ejecutar **Transition APK** en Actions, sobre `main`. La APK queda como artefacto.
3. Cuando esté instalada, el secreto se puede borrar.

## Pruebas

`transition/test-on-emulator.sh` instala la 1.1.8 en Android 15, 16 y 17 con claves de usar y tirar. Comprueba que la oficial se rechaza, que la de transición se instala y conserva contactos y ajustes, y que después una versión oficial posterior se instala sola y la vigilancia vuelve. Para esto último la app de prueba lee la versión nueva de un fichero en lugar de Internet; el resto del código es el mismo.

## Prueba física pendiente

1. Capturas de contactos y Configuración, por si acaso.
2. Instalar la APK de transición encima: contactos, botones, ajustes y vigilancia se conservan.
3. Permitir que las actualizaciones se instalen solas y comprobarlo con la siguiente versión publicada.
4. Avisar a los contactos y hacer una PRUEBA completa.
