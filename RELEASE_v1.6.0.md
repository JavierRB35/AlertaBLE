# AlertaBLE v1.6.0 — mensajes para la familia y respuesta VOY

## Cambios

- **Mensaje de estado** diario o semanal, a la hora elegida, a uno o varios contactos. Al configurarlo se les explica por SMS que, si un día no llega, deben llamar. Se envía «sobre» esa hora: en reposo puede retrasarse unos 10 minutos.
- **Problemas**: SMS a los 15 min (batería del móvil al 15 %, inmediato), recordatorio cada 12 h y aviso al arreglarse. Cada problema se sigue por separado. Sin cobertura se reintenta cada 15 min, hasta 12 h.
- **VOY / OK / VALE** detienen las llamadas solo si son el mensaje entero. Otra respuesta se contesta una vez y se sigue llamando.
- Sin confirmación: hasta 2 rondas más, cada 5 min, dentro de los 30 min, y aviso por voz. Solo en alertas reales.
- Sin ubicación a los 90 s: SMS a los contactos, con el domicilio si está escrito.
- Un problema crítico nuevo vuelve a sonar aunque siga en pantalla el anterior.
- Altavoz automático limitado a los 30 min de llamadas.
- Acciones de GitHub fijadas por commit.

## Compatibilidad

Se conservan todos los ajustes. El contacto responsable pasa a ser el primero de «Mensajes para la familia». El mensaje periódico empieza desactivado.

## Pruebas físicas pendientes

1. Configurar el mensaje, recibir la explicación y el mensaje a su hora con el móvil en reposo.
2. Apagar el Bluetooth más de 15 min: SMS de problema y, al encenderlo, de arreglo.
3. PRUEBA: responder «Vale, no puedo ir» (sigue llamando y contesta una vez) y luego «VOY» (se detiene).
4. PRUEBA con la ubicación apagada: SMS con el domicilio a los 90 s.
5. Voz «Todavía no ha confirmado nadie» y rondas extra: solo ocurren en una alerta real; avisar antes a los contactos.
