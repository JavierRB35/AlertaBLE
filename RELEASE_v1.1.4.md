# AlertaBLE v1.1.4 — notificación de vigilancia no reiterativa

## Corrección

En v1.1.3 la tarjeta silenciosa de vigilancia se actualizaba mediante `notify()` en cada ciclo de servicio (1 s). En Android/OEMs que permiten descartar una notificación de servicio en primer plano, al cerrarla volvía a aparecer inmediatamente.

La v1.1.4 mantiene la notificación necesaria para arrancar el servicio en primer plano, pero solo la vuelve a publicar cuando cambia algo visible en esa tarjeta: vigilancia activa/inactiva, prueba activa o número de botones supervisados.

Consecuencias:
- si el sistema permite descartar la tarjeta y el usuario la cierra, no reaparece cada segundo;
- la vigilancia BLE sigue ejecutándose;
- una emergencia real sigue usando su canal de alta prioridad;
- un problema crítico sigue usando su canal específico;
- si Android reinicia el servicio, la tarjeta de vigilancia puede mostrarse de nuevo, porque el sistema exige una notificación al iniciar un servicio en primer plano.

APK esperado tras `sh build-on-phone.sh`:

`/storage/emulated/0/Download/AlertaBLE_v1.1.4.apk`
