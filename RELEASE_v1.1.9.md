# AlertaBLE v1.1.9 — vigilancia que no se congela con el móvil en reposo

Esta versión cierra un hueco de la supervisión en reposo profundo (Doze). La vigilancia del servicio (reparación BLE a 60 s, refresco a 10 min y aviso crítico de botón no detectado a 5 min) dependía de un temporizador interno que se detiene cuando el procesador duerme. Mientras el Shelly emite su baliza, cada señal despierta el móvil y todo funciona. Pero si el botón **deja de emitir** (pila agotada, fuera de alcance, Beacon Mode perdido), nada despertaba el móvil y el aviso crítico podía retrasarse horas.

## Política nueva

- Un despertador del sistema (`AlarmManager`, `ELAPSED_REALTIME_WAKEUP`) despierta la app cada **10 minutos** mientras la vigilancia está activada, aunque el móvil esté en reposo profundo.
- En cada despertar: se reparan las dos rutas BLE si el latido lleva más de 60 s ausente, se esperan **15 s** para que llegue la siguiente baliza y solo entonces se evalúa la salud. Así una escucha simplemente atascada no genera un falso aviso crítico.
- Se mantiene un wake lock acotado de 30 s durante esa comprobación y se libera al terminar.
- Si el servicio había desaparecido, el despertador lo restaura y hace la misma comprobación.
- El despertador **nunca genera una alerta**: solo supervisa.
- La siguiente alarma se programa antes de hacer la comprobación, de modo que un fallo no rompe la cadena. El propio servicio la reprograma si detecta que se ha perdido.
- Solo se cancela al desactivar la vigilancia; no al destruirse el servicio, porque es lo que lo recupera.

Tiempo máximo esperado desde que el botón deja de emitir hasta el aviso crítico con el móvil en reposo: unos **15 minutos** (5 min de umbral + hasta 10 min de intervalo).

## Permiso «Alarmas y recordatorios»

- Se usa `setExactAndAllowWhileIdle` cuando Android lo permite.
- En Android 14 y posteriores ese permiso viene **desactivado** y hay que concederlo en Configuración → **Alarmas y recordatorios (comprobación en reposo)**.
- Sin él se usa `setAndAllowWhileIdle`, que Android puede retrasar. La falta del permiso aparece como aviso no crítico en la salud de vigilancia.

## Validación

- Nueva regresión específica `check-idle-watchdog-v1.1.9.py`.
- Pruebas unitarias de `IdleWatchdog` (regla de cadena vencida y márgenes).
- Prueba física recomendada: con el móvil por USB, `adb shell dumpsys deviceidle force-idle`, quitar la pila del Shelly y medir el tiempo hasta el aviso crítico; después `adb shell dumpsys deviceidle unforce`.
- Baseline del móvil sin cambios: JDK 17, SDK/target 34, Build Tools 34.0.4, Gradle 8.9 y AGP 8.7.3.
