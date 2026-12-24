# AlertaBLE v1.7.0 — botón de ayuda en la pantalla de inicio

- Widget «Pedir ayuda». Tres toques seguidos, con hasta 4 s entre cada uno, inician la misma ALERTA real que el botón físico.
- Uno o dos toques no hacen nada; el widget dice cuántos faltan y vuelve a su estado normal.
- Con la vigilancia desactivada aparece gris y solo abre la app. No inicia pruebas: un SMS de «PRUEBA» de alguien que necesita ayuda sería peor que ninguno.
- El widget no es accesible para otras aplicaciones. No hay permisos nuevos.

## Prueba física pendiente

Añadirlo en el móvil de la persona y, avisando antes a los contactos, dar tres toques con la vigilancia activada: es una alerta real.

## Se retira la respuesta VOY

Play Protect bloquea las APK abiertas desde el móvil que declaran `RECEIVE_SMS`. AlertaBLE lo usaba solo para leer VOY.

- Se eliminan el permiso, el receptor de SMS, su ajuste y los textos que pedían responder.
- Los contactos ya no pueden detener las llamadas ni se avisa al resto de quién va. Se cancela desde el móvil.
- Se eliminan las rondas extra de la 1.6.0, porque nadie podría detenerlas. Se hacen las rondas configuradas y cada nueva pulsación añade otras.
- Al terminar las llamadas de una alerta real, se oye: «Ya hemos llamado a sus contactos. Si necesita ayuda, pulse otra vez el botón».
