# Gasolina, consumo y VTEC

Todo lo que lleva "≈" en la app es un cálculo, no una medida.

## Tanque: 10.8 galones de EE. UU.

Dato de terceros (carspecs.us y cars.usnews.com para el Fit 2007,
fueltankcap.com). No se confirmó con una publicación de Honda; otra fuente da 11
galones para otro mercado. Se cambia en Configuración.

## Consumo ahora (MPG)

Aire = carga absoluta (PID 43) × 1.184 g/L × cilindrada × RPM/120, como define
esa carga la norma SAE J1979. Si falta, presión y temperatura de admisión con
80 % de llenado. Gasolina = aire ÷ 14.7, corregida por la mezcla pedida y las
correcciones de gasolina. Detenido se muestra en galones por hora. Si los datos
son de momentos distintos, "--".

## Kilómetros que quedan

Según el gasto propio de los últimos 80 km. Con menos de 5 km dice "sin datos".

## Gasto de cada recorrido

Sale en la lista, en el mapa y al terminar el viaje. Se suma el consumo calculado con
los datos del motor; si el adaptador contestó en al menos 40 % del camino, se completa
al resto. Si no, se usa la bajada del nivel (5 puntos o más) o el promedio de siempre,
y la pantalla dice cuál. El precio es el de la carga anterior al viaje. Para poner solo
el precio: GASOLINA, precio, GUARDAR con los galones vacíos.

## Cargas detectadas

Una subida de 10 puntos o más del nivel (≈ 1 galón), estable por un minuto con el
carro quieto, se guarda sola como carga automática, al último precio, y
cuenta en los totales. La app no pregunta: enseña un mensaje de 30 segundos con los
galones y los km que deberían durar. Menos que eso se confunde con una
cuesta. Al registrar la carga a mano, las dos quedan unidas y calibran los galones.

## VTEC

El carro no informa si el VTEC actúa: la app lo estima por RPM. 3400 rpm sale de
la información de prensa de Honda para el Fit 2007 de EE. UU. (hondanews.com), que
también dice que depende de la carga. Se cambia en Configuración.
