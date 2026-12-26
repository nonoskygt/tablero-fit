# Fin de viaje y apagado solo

1. El motor se da por apagado con RPM = 0 o, si el carro no contesta, con 3
   lecturas seguidas de 13.0 V o menos del adaptador. Perder el OBD no cuenta
   como apagar. Si el carro se mueve, el viaje sigue.
2. A los 5 minutos se cierra el viaje con la hora del último dato en marcha. Si
   no se sabe si el motor está apagado (sin RPM y sin voltaje), a los 15.
3. Sale el resumen con 45 segundos de cuenta. Con SEGUIR ABIERTA no se apaga.
   Si el motor arranca antes, la cuenta se cancela y empieza otro viaje.
4. Al apagarse cierra las pantallas y suelta Bluetooth y GPS. Queda una
   notificación: Android la exige para poder despertar sola.

## Cómo vuelve

- Cada 60 segundos, y también al encender la pantalla o volver la corriente, se
  conecta al adaptador, le pregunta el voltaje y suelta. No le pregunta nada al
  carro. Con 13.2 V o más, abre la app y empieza otro viaje.
- Si el adaptador no contesta, el GPS queda atento y despierta con el movimiento.
- Se pierde, como mucho, el primer minuto del viaje más lo que tarde en conectar.
- Si el radio se apaga del todo, arranca con él (BOOT_COMPLETED o QUICKBOOT).
- En Android 9 un servicio puede abrir su pantalla. Desde Android 10 puede que no
  se abra, pero el recorrido se graba igual.
