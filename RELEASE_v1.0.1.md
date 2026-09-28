# AlertaBLE v1.0.1 — diagnóstico y robustez Shelly

Fecha: 19 de septiembre de 2026.

Esta versión parte de v1.0.0 y limita los cambios a supervisión/diagnóstico BLE y mantenimiento del Shelly SBBT-102C. No modifica el motor de emergencia, SMS, llamadas, GPS, cascadas ni la política de gestos.

## Cambios

1. Beacon health: 12 s esperado; señal reciente <=1 min; retrasada 1–3 min; vigilancia degradada desde 3 min; no detectado desde 5 min.
2. Batería fresca: baja <=20 %, crítica <=10 %, lectura antigua = desconocida.
3. Parser BTHome: guarda `device type id` y firmware; el modelo esperado es SBBT-102C / id 0x17.
4. Configuración GATT: Beacon Mode ON + buzzer HIGH, ambos verificados.
5. Acción Find My Device para hacer sonar el botón desde AlertaBLE.
6. Se mantiene BTHome cifrado detectado pero no descifrado.

## Validación pendiente obligatoria en hardware

- Confirmar en el Shelly físico que el buzzer queda en HIGH tras CONFIGURAR.
- Confirmar Find My Device y su parada automática.
- Dejar pantalla apagada/Doze y comprobar que el umbral de 3–5 min no produce falsos positivos en el teléfono real.
- Confirmar que modelo/firmware aparecen tras recibir balizas del dispositivo.
