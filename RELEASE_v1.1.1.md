# AlertaBLE v1.1.1 — indicador de vigilancia

Fecha: 20 de septiembre de 2026

## Cambio

- Sustituido el icono de casilla marcada de la tarjeta de estado principal por un **escudo verde**.
- El escudo es puramente informativo y no tiene comportamiento táctil, evitando la apariencia de checkbox o acción pendiente.
- Se mantiene el texto y el diseño de la tarjeta de supervisión.

## Alcance

Cambio exclusivamente visual. No se modifica:

- recepción BLE ni drivers multiprotocolo;
- comportamiento del Shelly;
- alta o autorización de botones;
- motor de alarma y reiteraciones;
- SMS, llamadas o ubicación;
- recuperación tras reinicio;
- políticas de vigilancia en reposo.

## Compilación en AndroidIDE-Rv2

```sh
sh build-on-phone.sh
```

APK esperado:

```text
/storage/emulated/0/Download/AlertaBLE_v1.1.1.apk
```
