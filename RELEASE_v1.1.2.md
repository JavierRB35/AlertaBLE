# AlertaBLE v1.1.2 — acceso visible a Buscar botón

Fecha: 20 de septiembre de 2026

## Cambio principal

- La función de localización física del botón pasa a estar visible en la pantalla principal.
- Se añade **BUSCAR BOTÓN** justo debajo del gran botón rojo de alerta.
- El botón usa un icono de búsqueda para que su finalidad resulte inmediata.
- Si hay un único Shelly compatible, abre directamente la confirmación para hacerlo sonar.
- Si hay varios botones compatibles, muestra un selector para elegir cuál localizar.
- Si no existe ningún dispositivo compatible, lo indica sin iniciar ninguna operación BLE.

## Prioridad durante una alerta

Cuando existe una alerta o prueba activa, el botón **BUSCAR BOTÓN** se oculta y el control de cancelación ocupa su lugar. De esta forma, una operación secundaria nunca desplaza la acción crítica de cancelar una alerta activa.

## Seguridad de vigilancia

La localización sonora sigue siendo una operación de mantenimiento. Si la vigilancia real está activa, AlertaBLE solicita desactivarla antes de localizar el dispositivo, evitando crear una ventana voluntaria sin escucha BLE.

## Alcance

No se modifica el motor de emergencia, SMS, llamadas, ubicación, reiteraciones, recuperación tras reinicio ni el protocolo de recepción de pulsaciones.

## Compilación en AndroidIDE-Rv2

```sh
sh build-on-phone.sh
```

APK esperado:

```text
/storage/emulated/0/Download/AlertaBLE_v1.1.2.apk
```
