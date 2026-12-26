# Códigos de falla

`tools/generar_dtc.py` genera `fit/src/main/res/raw/dtc.txt`: 245 códigos con
significado, causas comunes y qué revisar.

- P0xxx y P2xxx: cada significado se comparó con la lista SAE J2012 de
  python-OBD, https://github.com/brendan-w/python-OBD (`obd/codes.py`).
- P1xxx de Honda: lista de freeautomechanic.com. Pueden variar por modelo y año;
  la app lo avisa en cada uno y pide confirmar con el manual.
- Causas y qué revisar: orientación general, no salen del manual del Fit.
- Un código que no está en la tabla se muestra con "Sin explicación disponible"
  y solo el sistema al que pertenece, que sale de la forma del número.

## Borrar

Solo con el toque del dueño y una confirmación. La app exige RPM = 0 leídas en ese
momento, guarda en el registro lo leído (códigos, luz y cuadro congelado), manda
el modo 04 una sola vez y vuelve a leer. Dice "Borrados" solo si esa lectura lo
confirma. Si la falla sigue, el código vuelve.

No lee ABS, airbag ni funciones propias de Honda.

## Lo demás del escáner

- EMISIONES: pruebas terminadas desde el borrado (0101) y en este viaje (0141), y
  el modo 06 con valor y límites. Escalas de SAE J1979 comparadas con python-OBD.
  Una prueba que no está en la lista sale con su número crudo.
- COMPUTADORA: VIN, programa (CALID) y verificación (CVN), modo 09. Un mensaje al
  que le falta un trozo se descarta entero.
- Permanentes (modo 0A): si el carro no contesta, la app lo dice. Es un modo
  posterior a muchos carros de esa época.
- HISTORIAL: cada lectura y cada borrado. GUARDAR REPORTE los escribe en
  `Fit/reporte-escaner.txt`.
