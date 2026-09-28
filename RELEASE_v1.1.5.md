# AlertaBLE v1.1.5 — testigo persistente de vigilancia

## Objetivo

Convertir la notificación silenciosa de vigilancia en un **testigo de estado útil**: debe estar visible mientras el Foreground Service realmente está vivo y, al mismo tiempo, no debe presentar como “correcta” una vigilancia degradada.

## Cambios

- Estado de vigilancia explícito: `VERIFYING`, `VERIFIED`, `DEGRADED`, `COMPROMISED`.
- Verde/verificado solo tras una comprobación de salud reciente y sin incidencias detectables.
- La tarjeta muestra hora de última verificación y no se republica cada segundo.
- Icono pequeño distinto por estado: escudo con check / escudo con exclamación / escudo neutro.
- `setOngoing(true)` y comportamiento Foreground Service `IMMEDIATE`.
- Android 13+ permite descartar notificaciones de Foreground Service. Se usa `deleteIntent` para restaurar el testigo si y solo si la instancia actual de `PanicService` sigue viva y la vigilancia sigue activada.
- Si el servicio ha dejado de existir, no se repone la notificación desde preferencias persistidas: un testigo visible no debe fingir actividad.
- Los canales de emergencia y problemas críticos siguen separados y no se modifica el motor de SMS, llamadas, GPS ni alertas.

## Limitación Android

Android 13+ permite al usuario descartar notificaciones de servicios en primer plano y también detener completamente la app desde el gestor de “Apps activas”. La app puede reponer una tarjeta descartada mientras su servicio sigue vivo, pero no puede impedir de forma absoluta las decisiones del sistema/usuario. Si Android detiene realmente el proceso/servicio, la notificación debe desaparecer.

## APK esperado

Tras:

```sh
sh build-on-phone.sh
```

se copia a:

```text
/storage/emulated/0/Download/AlertaBLE_v1.1.5.apk
```
