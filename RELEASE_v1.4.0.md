# AlertaBLE v1.4.0 — actualizaciones desde la propia app

Objetivo: que AlertaBLE se actualice como Nexo Android y Biblioteca IA, sin volver a compilar en el móvil.

## Cómo funciona

1. Push a `main` → **Android CI** (validaciones, tests, compilación).
2. Si la CI termina bien y el commit sigue siendo el último de `main`, **Publish signed update**:
   - compila la APK *release* y la firma con la clave de publicación de AlertaBLE (secretos `ALERTABLE_SIGNING_KEYSTORE_BASE64` y `ALERTABLE_SIGNING_PASSWORD`), que no está en el repositorio;
   - verifica paquete, versión y certificado (variable `ALERTABLE_CERT_SHA256`);
   - publica `AlertaBLE-vX.Y.Z.apk` y su `.sha256` como Release de `JavierRB35/alertable-updates` y actualiza `latest.json` (token `ALERTABLE_UPDATE_PUBLISH_TOKEN`, limitado a ese repositorio).
   - No publica si el `versionCode` no es mayor que el publicado; nunca sobrescribe una etiqueta.
3. La app lee `latest.json`, avisa y, al pulsar **Instalar actualización**, descarga, verifica y abre el instalador de Android.

## Seguridad

- Internet solo para el canal de actualizaciones (comprobado en `validation/check-updates-v1.4.0.py`).
- Solo se descarga el enlace oficial exacto; redirecciones solo a GitHub por HTTPS; tamaño limitado.
- SHA-256, paquete, versión superior y **mismo certificado** que la app instalada antes de abrir el instalador.
- Nada de esto ocurre durante una alerta (cuenta atrás, abierta o sin resolver).
- El fichero temporal vive en `cache/updates`, el único directorio que ve el instalador.

## Primera instalación

La v1.4.0 se instala **una vez a mano desde la Release pública** de `alertable-updates`. A partir de ahí, las siguientes versiones llegan solas. Una APK compilada en el móvil con AndroidIDE lleva otra firma y no puede instalarse encima de la oficial.

## Pruebas físicas pendientes

1. Instalar la v1.4.0 encima de la versión actual: contactos, botones y vigilancia se conservan.
2. Publicar una versión de prueba (por ejemplo 1.4.1) y comprobar: notificación, diálogo, descarga con progreso, permiso «instalar apps desconocidas», instalador de Android y vigilancia restaurada tras instalar.
3. Con una alerta de PRUEBA activa, abrir la app: no debe ofrecer ni instalar actualizaciones.
4. Sin conexión: la app funciona igual y Configuración muestra el motivo.
