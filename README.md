# Fit

App para el radio Android (10", 1024x600) del Honda Fit: diagnóstico OBD2,
recorridos GPS sobre un mapa de Guatemala sin internet, horas de motor y
gasolina. Lo grabado se ve, pero no se borra ni se cambia.

## Instalar en el radio, por red

La PC y el radio en la misma red, y en el radio la depuración por red encendida
(Opciones de desarrollador).

```
adb connect IP_DEL_RADIO:5555
adb -s IP_DEL_RADIO:5555 install -r -g apk/fit-1.2.0.apk
adb -s IP_DEL_RADIO:5555 shell am start -n com.nonosky.fitdash/.ui.TableroActivity
```

1. `-g` da los permisos. Sin él no hay GPS al arrancar el radio.
2. Abrirla una vez: Android no arranca solas las apps que nunca se abrieron.
3. Configuración → Adaptador OBD2 → ELEGIR, con la llave en contacto.

El radio necesita unos 300 MB libres (APK de 130 MB más el mapa sacado a disco).
Actualizar es repetir el `install -r`; el registro se conserva.
Desde la 1.1.0 la base cambió: no se puede volver a la 1.0.3 con los mismos datos.

## Compilar

Hace falta el mapa en `fit/src/main/assets/` (ver [docs/MAPA.md](docs/MAPA.md)),
JDK 17 y Gradle 8.7: `gradle :fit:testDebugUnitTest :fit:assembleRelease`.

La firma es la clave `debug` de esta PC (`~/.android/debug.keystore`). Si se
pierde, una versión nueva no entra encima de la instalada.

## Probar sin carro

Para ver lo que se habla con el adaptador: `adb logcat -d -s ObdTraza SondeoObd`.

`tools/elm_falso.py` imita un ELM327 clon; la versión `debug` se conecta a él.

## Qué protege el registro y qué no

- La base rechaza todo DELETE, y todo UPDATE de un viaje cerrado o de una carga.
- Cada punto se escribe en el acto. Si se corta la corriente se pierden unos segundos.
- Hay copia automática en la carpeta `Fit` del radio: al cerrar cada viaje, al
  guardar gasolina y cada 30 minutos. Al reinstalar se recupera sola.
- NO protege de formatear el radio, de que se dañe, ni de quien borre a la vez
  los datos de la app y la carpeta `Fit`. Para eso hay que sacar una copia:
  `adb pull /sdcard/Fit`.

Códigos de falla: [docs/CODIGOS.md](docs/CODIGOS.md). Cálculos de gasolina y VTEC:
[docs/GASOLINA.md](docs/GASOLINA.md). Apagado solo: [docs/APAGADO.md](docs/APAGADO.md). Alertas: [docs/ALERTAS.md](docs/ALERTAS.md).
Letra: Barlow Condensed, licencia OFL (`fit/src/main/assets/fuentes`).
