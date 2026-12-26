# Alertas

**Motor caliente:** dos lecturas seguidas de 110 °C o más. Mensaje rojo que se quita al
tocarlo y vuelve cada minuto mientras siga caliente. Lo normal es de 80 a 100. Los 110
son un límite elegido para esta app, no un dato publicado por Honda.

**Código nuevo:** cada minuto se pregunta cuántos códigos guardados hay (PID 01). Si
sube, se lee la lista y se avisa cuál apareció. Los que ya estaban no avisan; después
de borrar, si vuelven, sí. Los pendientes no avisan: todavía no están confirmados.

Se ven mientras alguna pantalla de Fit está abierta. No suenan.
