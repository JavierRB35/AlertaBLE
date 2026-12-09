# AlertaBLE v1.5.2 — número de devolución de llamada en el SMS

## Cambio

- El primer SMS y los SMS de ubicación decían «Llama a este telefono» sin número. Si el contacto lo lee en otro dispositivo, se lo reenvían o la llamada sale de otra SIM, no sabía a qué número llamar.
- Ahora incluyen el número de **Configuración → Identidad de origen**: primero el de llamadas y, si falta, el de SMS. Ejemplo: «Llama al +34612345678; si comunica, insiste.»
- Sin número válido se conserva el texto anterior. El número se guarda en la alerta al crearla (`callbackPhone`); las alertas de versiones anteriores lo leen vacío.

## Pruebas

- `AlertMessageTest`: número en el primer SMS y en los de ubicación, texto anterior sin número, preferencia llamadas → SMS.
- `validation/check-callback-number-v1.5.2.py`.

## Prueba física pendiente

Con el número rellenado en Identidad de origen, lanzar una PRUEBA y comprobar que el SMS recibido dice «Llama al …» con el número correcto.
