# AlertaBLE v1.1.6 — contactos y origen de avisos

## Objetivo

Hacer más claro el alta de contactos y permitir que el SMS informativo indique de forma explícita desde qué número recibirán los SMS y las llamadas de AlertaBLE.

## Cambios

- Al pulsar `Añadir contacto` se ofrecen dos vías:
  - `Elegir de Contactos`: abre el selector de teléfonos de Android y precarga nombre y número para revisión.
  - `Introducir manualmente`: conserva el flujo existente.
- El selector usa `ACTION_PICK` sobre números de teléfono y no añade `READ_CONTACTS`; Android concede acceso temporal únicamente al dato elegido.
- Nueva configuración `Identidad de origen para los contactos`:
  - nombre del origen opcional;
  - número de origen para SMS;
  - número de origen para llamadas.
- Los números de origen son confirmados por el usuario; no se intenta inferirlos silenciosamente de la SIM porque su disponibilidad/corrección no está garantizada por Android/operador.
- El SMS automático de alta ahora diferencia:
  - número del destinatario registrado;
  - número desde el que llegarán los SMS;
  - número desde el que llegarán las llamadas;
  - nombre del origen, si se ha configurado.
- Si SMS y llamadas proceden del mismo número, el texto se simplifica y muestra un solo número de origen.
- Si falta la identidad de origen, el contacto se guarda pero el SMS informativo queda pendiente y se envía automáticamente al completar la configuración.
- No se reenvían automáticamente SMS de bienvenida a contactos ya existentes ni al editar un contacto.

## APK esperado

```sh
sh build-on-phone.sh
```

copia:

```text
/storage/emulated/0/Download/AlertaBLE_v1.1.6.apk
```
