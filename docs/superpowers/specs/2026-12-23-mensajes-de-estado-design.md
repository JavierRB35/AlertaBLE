# AlertaBLE 1.6.0: mensajes de estado y respuesta VOY

**Para qué:** que la familia sepa, sin tecnicismos, si el botón puede pedir ayuda, y que nadie detenga las llamadas sin querer.

## Aprobado (2026-12-23)
- Mensaje de estado diario o semanal, a la hora elegida, a uno o varios contactos ya existentes. Incluye la pila del botón y la batería del móvil. Desactivado por defecto.
- Problemas: aviso a los 15 min; batería del móvil al 15 %, inmediato; otro SMS al arreglarse. El «contacto responsable» de antes se conserva.
- Al configurarlo, cada contacto recibe un SMS: si un día no le llega el mensaje, que llame.
- Solo VOY, OK o VALE como mensaje entero detienen las llamadas. A otra respuesta se contesta una vez y se sigue llamando.
- Si nadie confirma, más rondas espaciadas y aviso por voz. Un segundo problema crítico también suena.
- Si no hay ubicación, se dice, con el domicilio si está escrito.
- Contestar en altavoz solo en los 30 min de llamadas.

## Descartado
Marcar el 112, PIN para desactivar, cifrado del botón, cambiar la lectura de datos del botón, borrar la última alerta.

## Enfoques
1. **SMS programado desde el propio móvil (elegido):** sin internet ni servidor. Si el móvil se apaga, la señal es que falta el mensaje.
2. Servidor que vigile al móvil: detecta el apagado solo, pero exige internet, mantenimiento y datos fuera del móvil.

## Decisiones de construcción
- Dos rondas extra como máximo, cada 5 min, solo en alertas reales y si el SMS ofrecía responder VOY.
- Un mensaje «todo bien» no sale durante una alerta, ni de madrugada si va con retraso.
- Envíos pendientes por contacto en una cola con reintento cada 15 min y caducidad.
- Los textos técnicos de la app no cambian; `PlainStatus` los traduce a tipos de problema.
