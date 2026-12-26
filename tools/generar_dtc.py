# -*- coding: utf-8 -*-
"""Genera fit/src/main/res/raw/dtc.txt: codigos con significado, causas y que revisar.

Cada significado se contrasto con dos listas publicas (ver docs/CODIGOS.md):
  P0xxx/P2xxx  nombres SAE J2012 (lista de python-OBD)
  P1xxx        lista de codigos propios de Honda de freeautomechanic.com
Las explicaciones son generales, para cualquier motor: el motor exacto del Fit
no se conoce y aqui no se supone.

  python tools/generar_dtc.py
"""
import os

F = {}


def pon(cod, grav, titulo, expl, causas, rev):
    assert cod not in F, cod
    assert grav in ("leve", "atencion", "grave"), cod
    assert not any("\t" in x or "\n" in x for x in (titulo, expl, causas, rev)), cod
    F[cod] = (grav, titulo, expl, causas, rev)


MODO = {
    "circuito": ("falla en el circuito", "La computadora detectó una falla eléctrica en ese circuito."),
    "rango": ("lectura fuera de lo esperado", "El dato llega, pero no concuerda con lo que el motor está haciendo."),
    "baja": ("señal demasiado baja", "El voltaje llega por debajo de lo normal, típico de un corto a masa o falta de alimentación."),
    "alta": ("señal demasiado alta", "El voltaje llega por encima de lo normal, típico de un cable cortado o un conector suelto."),
    "inter": ("señal intermitente", "La señal aparece y desaparece, típico de un falso contacto."),
    "lenta": ("responde lento", "El sensor contesta, pero tarda más de lo permitido."),
    "muda": ("sin actividad", "La computadora no ve que la señal cambie."),
    "calef": ("falla del calefactor", "No funciona bien la resistencia que calienta la sonda para que pueda medir."),
    "sin": ("sin señal", "La computadora no recibe la señal."),
}

ELEC = "conector flojo, sucio o con agua; cable cortado o rozado"


def sensor(nombre, para, sintoma, grav, codigos, causas="", rev=""):
    for cod, modo in codigos.items():
        t, e = MODO[modo]
        pon(cod, grav, f"{nombre}: {t}", f"{para} {e} {sintoma}",
            f"{ELEC}; sensor dañado" + (f"; {causas}" if causas else ""),
            rev or "Revisá el conector y los cables primero; después, medí el sensor con multímetro antes de comprarlo.")


# --- aire, presion, temperatura, mariposa
sensor("Sensor de flujo de aire (MAF)", "Mide cuánto aire entra al motor.",
       "Puede haber tirones, ralentí inestable y más consumo.", "atencion",
       {"P0100": "circuito", "P0101": "rango", "P0102": "baja", "P0103": "alta", "P0104": "inter"},
       "sensor sucio; entrada de aire sin medir",
       "Revisá el filtro de aire, las mangueras de admisión y el conector. No todos los motores traen este sensor.")
sensor("Sensor de presión del múltiple (MAP)", "Mide la presión del aire en la admisión para calcular la gasolina.",
       "Puede haber ralentí irregular, poca fuerza y más consumo.", "atencion",
       {"P0105": "circuito", "P0106": "rango", "P0107": "baja", "P0108": "alta", "P0109": "inter"},
       "manguera o empaque con fuga de vacío")
sensor("Sensor de temperatura del aire", "Mide qué tan caliente entra el aire.",
       "Suele notarse poco: arranque algo difícil o más consumo.", "leve",
       {"P0110": "circuito", "P0111": "rango", "P0112": "baja", "P0113": "alta", "P0114": "inter"},
       "sensor desconectado al cambiar el filtro de aire")
sensor("Sensor de temperatura del motor", "Mide la temperatura del refrigerante.",
       "Puede costar arrancar, gastar más y hacer trabajar mal los ventiladores. Vigilá que el motor no se recaliente.",
       "atencion",
       {"P0115": "circuito", "P0116": "rango", "P0117": "baja", "P0118": "alta", "P0119": "inter"},
       "refrigerante bajo; termostato pegado",
       "Con el motor frío, revisá el nivel de refrigerante; después, el conector y el sensor.")
sensor("Sensor de posición de la mariposa A", "Le dice a la computadora cuánto está abierta la mariposa.",
       "Puede haber tirones, mala respuesta al acelerar o modo de emergencia.", "grave",
       {"P0120": "circuito", "P0121": "rango", "P0122": "baja", "P0123": "alta", "P0124": "inter"},
       "cuerpo de aceleración sucio")
sensor("Sensor de mariposa o pedal B", "Es la segunda medida de la mariposa o del pedal, para comprobar la primera.",
       "Puede haber poca respuesta al acelerar o modo de emergencia.", "grave",
       {"P0220": "circuito", "P0221": "rango", "P0222": "baja", "P0223": "alta", "P0224": "inter"})
pon("P0125", "leve", "El motor tarda en calentar para ajustar la mezcla",
    "El refrigerante no llega a tiempo a la temperatura con la que la computadora empieza a corregir la mezcla. Gasta más gasolina.",
    "termostato pegado abierto; refrigerante bajo; sensor de temperatura desviado",
    "Con el motor frío, revisá el nivel de refrigerante; después, el termostato.")
pon("P0128", "leve", "Termostato: el motor no llega a su temperatura",
    "El motor trabaja más frío de lo que debería. Gasta más y la calefacción calienta poco.",
    "termostato pegado abierto; refrigerante bajo; sensor de temperatura desviado",
    "Con el motor frío, revisá el nivel de refrigerante; después, el termostato.")

# --- sondas de oxigeno
SO = "fuga en el escape; sonda vieja o contaminada"
RO = "Revisá fugas de escape cerca de la sonda, su conector y el fusible del calefactor antes de cambiarla."
sensor("Sonda de oxígeno delantera", "Mide la mezcla antes del catalizador y con ella se ajusta la gasolina.",
       "Puede gastar más y, a la larga, dañar el catalizador.", "atencion",
       {"P0130": "circuito", "P0131": "baja", "P0132": "alta", "P0133": "lenta", "P0134": "muda", "P0135": "calef"}, SO, RO)
sensor("Sonda de oxígeno trasera", "Vigila el trabajo del catalizador.",
       "Normalmente no cambia cómo anda el carro.", "leve",
       {"P0136": "circuito", "P0137": "baja", "P0138": "alta", "P0139": "lenta", "P0140": "muda", "P0141": "calef"}, SO, RO)
for cod, cual, modo in (("P0030", "delantera", "circuito"), ("P0031", "delantera", "baja"), ("P0032", "delantera", "alta"),
                        ("P0036", "trasera", "circuito"), ("P0037", "trasera", "baja"), ("P0038", "trasera", "alta")):
    pon(cod, "atencion" if cual == "delantera" else "leve",
        f"Calefactor de la sonda {cual}: {MODO[modo][0]}",
        f"Es el control de la resistencia que calienta la sonda de oxígeno {cual}. {MODO[modo][1]}",
        f"{ELEC}; fusible quemado; calefactor de la sonda dañado", RO)

# --- mezcla, inyectores, bomba
pon("P0171", "atencion", "Mezcla pobre",
    "Entra más aire o llega menos gasolina de lo calculado, y la computadora ya no alcanza a compensar. Puede haber ralentí inestable y tirones.",
    "fuga de vacío; sensor de aire o de presión desviado; filtro o bomba de gasolina débil; inyectores sucios",
    "Buscá mangueras de vacío rotas o sueltas y entradas de aire después del filtro; después, medí la presión de gasolina.")
pon("P0172", "atencion", "Mezcla rica",
    "Se está quemando con gasolina de más. Puede oler a gasolina, echar humo negro y dañar el catalizador.",
    "inyector que gotea; presión de gasolina alta; filtro de aire tapado; sensor de temperatura o de presión desviado",
    "Revisá el filtro de aire y si hay olor a gasolina; después, sensores e inyectores.")
pon("P0200", "grave", "Circuito de inyectores: falla",
    "La computadora detectó una falla eléctrica en el control de los inyectores. El motor puede temblar o fallar.",
    ELEC + "; inyector dañado", "Revisá los conectores de los inyectores y su alimentación.")
for i in range(1, 5):
    pon(f"P020{i}", "grave", f"Inyector del cilindro {i}: falla en el circuito",
        f"La computadora no controla bien el inyector del cilindro {i}. El motor puede temblar y perder fuerza.",
        ELEC + "; inyector dañado", f"Revisá el conector del inyector {i} y medí su resistencia.")
    pon(f"P030{i}", "grave", f"Falla de encendido en el cilindro {i}",
        f"El cilindro {i} no está quemando bien. El motor tiembla y pierde fuerza. Si la luz PARPADEA, no aceleres a fondo: se puede dañar el catalizador.",
        "bujía gastada; bobina dañada; inyector sucio o desconectado; compresión baja; entrada de aire",
        f"Revisá la bujía y la bobina del cilindro {i}; pasar la bobina a otro cilindro ayuda a ver si la falla se mueve con ella.")
for i, (b, a) in enumerate((("P0261", "P0262"), ("P0264", "P0265"), ("P0267", "P0268"), ("P0270", "P0271")), 1):
    for cod, m in ((b, "baja"), (a, "alta")):
        pon(cod, "grave", f"Inyector del cilindro {i}: {MODO[m][0]}",
            f"Es el circuito eléctrico del inyector {i}. {MODO[m][1]} El motor puede temblar.",
            ELEC + "; inyector dañado", f"Revisá el conector y el cableado del inyector {i}.")
for cod, m in (("P0230", "circuito"), ("P0231", "baja"), ("P0232", "alta"), ("P0233", "inter")):
    pon(cod, "grave", f"Bomba de gasolina: {MODO[m][0]}",
        f"Es el circuito que alimenta la bomba de gasolina. {MODO[m][1]} El motor puede apagarse o no arrancar.",
        "fusible o relé dañado; " + ELEC + "; bomba dañada",
        "Revisá el fusible y el relé de la bomba; después, la alimentación en su conector.")
pon("P0300", "grave", "Fallas de encendido en varios cilindros",
    "Varios cilindros no queman bien. El motor tiembla y pierde fuerza. Si la luz PARPADEA, no aceleres a fondo: se puede dañar el catalizador.",
    "bujías gastadas; bobinas dañadas; entrada de aire; presión de gasolina baja; inyectores sucios",
    "Revisá bujías y bobinas, después fugas de vacío y la presión de gasolina.")
pon("P0217", "grave", "Motor recalentado",
    "La computadora registró una temperatura demasiado alta. Pará en un lugar seguro y apagá el motor.",
    "refrigerante bajo o con fuga; ventilador que no arranca; termostato pegado cerrado; bomba de agua dañada",
    "Dejá enfriar por completo antes de abrir el radiador. Revisá el nivel, las fugas y el ventilador.")
pon("P0219", "atencion", "El motor pasó de las revoluciones permitidas",
    "La computadora registró que el motor giró más rápido de su límite.",
    "cambio equivocado a una marcha baja; aceleración excesiva; patinaje",
    "Revisá si hubo un cambio equivocado y si el motor hace ruidos nuevos.")

# --- encendido y sincronia
sensor("Sensor de detonación (knock)", "Escucha si la gasolina explota antes de tiempo.",
       "La computadora atrasa el encendido para proteger el motor y se siente con menos fuerza.", "atencion",
       {"P0325": "circuito", "P0326": "rango", "P0327": "baja", "P0328": "alta", "P0329": "inter"},
       "sensor mal apretado; gasolina de bajo octanaje")
sensor("Sensor del cigüeñal", "Le dice a la computadora la posición y la velocidad del motor.",
       "El motor puede apagarse o no arrancar.", "grave",
       {"P0335": "circuito", "P0336": "rango", "P0337": "baja", "P0338": "alta", "P0339": "inter"},
       "rueda dentada dañada o con suciedad metálica")
sensor("Sensor del árbol de levas", "Le dice a la computadora en qué punto va cada cilindro.",
       "Puede costar arrancar, dar tirones o apagarse.", "grave",
       {"P0340": "circuito", "P0341": "rango", "P0342": "baja", "P0343": "alta", "P0344": "inter"},
       "distribución fuera de punto")
pon("P0350", "grave", "Bobinas de encendido: falla en el circuito",
    "La computadora detectó una falla eléctrica en las bobinas. El motor puede temblar o no arrancar.",
    ELEC + "; bobina dañada", "Revisá conectores, fusible y alimentación de las bobinas.")
for i, l in enumerate("ABCD", 1):
    pon(f"P035{i}", "grave", f"Bobina de encendido {l}: falla en el circuito",
        f"La computadora detectó una falla eléctrica en la bobina {l}. El motor tiembla y pierde fuerza.",
        ELEC + "; bobina dañada", f"Revisá el conector de la bobina {l} y probala en otro cilindro.")

# --- arbol de levas variable
ACEITE = "aceite bajo, viejo o de viscosidad equivocada; solenoide o su filtro sucio; distribución desgastada"
pon("P0010", "atencion", "Control del árbol de levas de admisión: falla en el circuito",
    "Es la válvula eléctrica que mueve el avance del árbol de levas. Puede haber ralentí áspero y menos fuerza.",
    ELEC + "; solenoide dañado", "Revisá el conector y la resistencia del solenoide.")
pon("P0011", "atencion", "Árbol de levas de admisión: avance de más o no obedece",
    "La posición del árbol de levas no es la que pide la computadora.", ACEITE,
    "Revisá primero el nivel y el estado del aceite del motor.")
pon("P0012", "atencion", "Árbol de levas de admisión: atrasado",
    "El árbol de levas quedó más atrasado de lo que pide la computadora.", ACEITE,
    "Revisá primero el nivel y el estado del aceite del motor.")

# --- emisiones
for cod, t, e in (
    ("P0400", "flujo incorrecto", "El flujo de gases no es el esperado."),
    ("P0401", "flujo insuficiente", "Pasan menos gases de lo debido. Puede cascabelear."),
    ("P0402", "flujo excesivo", "Pasan gases de más. Puede temblar en ralentí."),
    ("P0403", "falla en el circuito", "Hay una falla eléctrica en el control de la válvula."),
    ("P0404", "no responde como debería", "La válvula no llega a la posición pedida."),
    ("P0405", "sensor A, señal baja", "El sensor de posición de la válvula da un voltaje muy bajo."),
    ("P0406", "sensor A, señal alta", "El sensor de posición de la válvula da un voltaje muy alto."),
):
    pon(cod, "atencion", f"Válvula EGR: {t}",
        f"La EGR devuelve parte de los gases de escape al motor para contaminar menos. {e}",
        "válvula o conductos tapados de carbón; " + ELEC + "; válvula dañada",
        "Revisá si la válvula y sus conductos tienen carbón, y el conector.")
pon("P0420", "atencion", "El catalizador no limpia lo suficiente",
    "Comparando las dos sondas, la computadora ve que el catalizador trabaja por debajo de lo normal. Suele andar igual.",
    "catalizador gastado; fuga de escape; sonda trasera dañada; fallas de encendido o mezcla rica anteriores",
    "Antes de cambiar el catalizador, revisá fugas de escape, la sonda trasera y otros códigos guardados.")
EV = "El sistema EVAP guarda los vapores del tanque y los quema en el motor."
TAP = "Revisá primero que la tapa del tanque cierre bien y que su empaque no esté roto; después, las mangueras."
SP = "Revisá el sensor de presión del tanque y su conector."
VV = "Revisá la válvula de ventilación y su conector."
for cod, t, e, c, r in (
    ("P0440", "falla general", "La computadora detectó una falla en el sistema.", "tapa del tanque floja; manguera rota; válvula dañada", TAP),
    ("P0441", "flujo de purga incorrecto", "El paso de vapores al motor no es el esperado.", "válvula de purga pegada; manguera tapada o suelta", "Revisá la válvula de purga y sus mangueras."),
    ("P0442", "fuga pequeña", "Se detectó una fuga pequeña de vapores.", "tapa del tanque floja o gastada; manguera agrietada", TAP),
    ("P0443", "válvula de purga, falla en el circuito", "Hay una falla eléctrica en la válvula de purga.", ELEC + "; válvula dañada", "Revisá el conector y la resistencia de la válvula de purga."),
    ("P0446", "control de ventilación, falla en el circuito", "Hay una falla en el control de la ventilación del sistema.", ELEC + "; válvula de ventilación dañada", VV),
    ("P0450", "sensor de presión, falla en el circuito", "Falla el sensor de presión de vapores del tanque.", ELEC + "; sensor dañado", SP),
    ("P0451", "sensor de presión, lectura fuera de lo esperado", "El sensor de presión del tanque da un dato que no concuerda.", "sensor dañado; manguera tapada", SP),
    ("P0452", "sensor de presión, señal baja", "El sensor de presión del tanque da un voltaje muy bajo.", ELEC + "; sensor dañado", SP),
    ("P0453", "sensor de presión, señal alta", "El sensor de presión del tanque da un voltaje muy alto.", ELEC + "; sensor dañado", SP),
    ("P0455", "fuga grande", "Se detectó una fuga grande de vapores.", "tapa del tanque abierta o floja; manguera suelta", TAP),
    ("P0456", "fuga muy pequeña", "Se detectó una fuga muy pequeña de vapores.", "empaque de la tapa gastado; manguera agrietada", TAP),
    ("P0457", "tapa del tanque floja o sin poner", "La fuga detectada apunta a la tapa del tanque.", "tapa floja, olvidada o con el empaque roto", TAP),
    ("P0496", "purga de más", "Entran vapores al motor cuando no toca.", "válvula de purga pegada abierta", "Revisá si la válvula de purga cierra."),
    ("P0497", "purga de menos", "No llegan suficientes vapores al motor.", "válvula de purga pegada cerrada; manguera tapada", "Revisá la válvula de purga y sus mangueras."),
    ("P0498", "válvula de ventilación, señal baja", "El control de la válvula de ventilación da un voltaje muy bajo.", ELEC + "; válvula dañada", VV),
    ("P0499", "válvula de ventilación, señal alta", "El control de la válvula de ventilación da un voltaje muy alto.", ELEC + "; válvula dañada", VV),
):
    pon(cod, "leve", f"Vapores de gasolina (EVAP): {t}",
        f"{EV} {e} No cambia cómo anda el carro, salvo algún ralentí irregular.", c, r)
sensor("Sensor de nivel de gasolina", "Mide cuánta gasolina hay en el tanque.",
       "El indicador del tablero puede marcar mal: no te confiés de él.", "leve",
       {"P0460": "circuito", "P0461": "rango", "P0462": "baja", "P0463": "alta", "P0464": "inter"}, "flotador trabado")
for i in (1, 2):
    pon(f"P048{i - 1}", "grave", f"Ventilador {i}: falla en el circuito",
        "La computadora no controla bien un ventilador de enfriamiento. El motor puede recalentarse en el tráfico.",
        "relé o fusible dañado; " + ELEC + "; motor del ventilador dañado",
        "Revisá fusible y relé, y vigilá la temperatura. Cuidado: el ventilador puede arrancar solo.")

# --- velocidad, ralenti, electricidad
sensor("Sensor de velocidad", "Mide la velocidad del carro.",
       "El velocímetro puede fallar y la caja automática cambiar mal.", "atencion",
       {"P0500": "circuito", "P0501": "rango", "P0502": "baja", "P0503": "inter"})
RAL = "cuerpo de aceleración o válvula de ralentí sucia; fuga de vacío"
RR = "Revisá fugas de vacío y la suciedad del cuerpo de aceleración."
pon("P0505", "atencion", "Control de ralentí: falla",
    "La computadora no logra controlar las revoluciones en reposo. Puede apagarse al parar.", RAL + "; " + ELEC, RR)
pon("P0506", "atencion", "Ralentí más bajo de lo esperado",
    "En reposo, el motor gira más lento de lo que pide la computadora. Puede apagarse al parar.", RAL, RR)
pon("P0507", "atencion", "Ralentí más alto de lo esperado",
    "En reposo, el motor gira más rápido de lo que pide la computadora.", RAL, RR)
for cod, m in (("P0520", "circuito"), ("P0521", "rango"), ("P0522", "baja"), ("P0523", "alta")):
    pon(cod, "grave", f"Presión de aceite, sensor o interruptor: {MODO[m][0]}",
        f"Vigila la presión del aceite del motor. {MODO[m][1]} Si además se enciende la luz roja de aceite, apagá el motor.",
        "aceite bajo; " + ELEC + "; sensor dañado",
        "Revisá ya el nivel de aceite. Si está bien, hay que medir la presión antes de seguir usando el carro.")
BAT = "Revisá bornes, batería y carga del alternador."
pon("P0560", "atencion", "Voltaje del sistema: falla", "El voltaje que llega a la computadora no es normal.",
    "batería débil; bornes flojos; fusible; alternador", BAT)
pon("P0561", "atencion", "Voltaje del sistema inestable", "El voltaje que llega a la computadora sube y baja.",
    "bornes flojos; batería débil; alternador", BAT)
pon("P0562", "grave", "Voltaje del sistema bajo",
    "Llega poco voltaje. Si el alternador no carga, el carro puede quedarse tirado.",
    "alternador que no carga; faja floja; bornes flojos; batería agotada",
    "Medí la batería con el motor encendido; revisá la faja y los bornes.")
pon("P0563", "grave", "Voltaje del sistema alto",
    "Llega demasiado voltaje. Puede dañar la batería y los aparatos eléctricos.",
    "regulador del alternador dañado; masas flojas", "Medí el voltaje de carga cuanto antes.")
COMP = "voltaje bajo o masas flojas; programación dañada; falla interna de la computadora"
RC = "Revisá batería, fusibles y masas antes de culpar a la computadora; después, llevalo a un taller con escáner de Honda."
for cod, t in (("P0600", "comunicación interna"), ("P0601", "error de suma de memoria"), ("P0602", "error de programación"),
               ("P0603", "error de memoria permanente (KAM)"), ("P0604", "error de memoria RAM"),
               ("P0605", "error de memoria ROM"), ("P0606", "falla del procesador")):
    pon(cod, "grave", f"Computadora del motor: {t}",
        "La computadora encontró una falla en sí misma o en su comunicación. El carro puede andar raro o no arrancar.", COMP, RC)
pon("P0620", "atencion", "Alternador: falla en el circuito de control",
    "La computadora no controla bien la carga del alternador.", ELEC + "; alternador dañado",
    "Medí el voltaje de carga y revisá el conector del alternador.")
pon("P0650", "leve", "Luz de avería: falla en su circuito",
    "Falla el circuito que enciende la luz del motor en el tablero.", "foco quemado; " + ELEC,
    "Revisá si la luz enciende al poner el contacto.")

# --- caja automatica
ATF = "aceite de la caja bajo o viejo"
RAT = "Revisá el nivel y el color del aceite de la caja; después, conectores y solenoides en un taller."
pon("P0700", "atencion", "La caja automática pide revisión",
    "La computadora de la caja encontró una falla y guardó otro código que dice cuál.",
    "depende del otro código guardado", "Leé todos los códigos: el otro es el que explica la falla.")
sensor("Selector de marchas", "Le dice a la computadora si la palanca está en P, R, N o D.",
       "Puede no arrancar o cambiar mal.", "atencion",
       {"P0705": "circuito", "P0706": "rango", "P0707": "baja", "P0708": "alta", "P0709": "inter"},
       "interruptor desajustado")
sensor("Temperatura del aceite de la caja", "Mide qué tan caliente está el aceite de la caja.",
       "La caja puede cambiar distinto para protegerse.", "atencion",
       {"P0710": "circuito", "P0711": "rango", "P0712": "baja", "P0713": "alta", "P0714": "inter"})
sensor("Sensor de giro de entrada de la caja", "Mide la velocidad a la que entra el giro del motor.",
       "La caja puede cambiar brusco o quedarse en una marcha.", "atencion",
       {"P0715": "circuito", "P0716": "rango", "P0717": "sin", "P0718": "inter"})
sensor("Sensor de giro de salida de la caja", "Mide la velocidad a la que sale el giro hacia las llantas.",
       "La caja puede cambiar brusco y el velocímetro fallar.", "atencion",
       {"P0720": "circuito", "P0721": "rango", "P0722": "sin", "P0723": "inter"})
pon("P0730", "grave", "Relación de marcha incorrecta",
    "El giro de entrada y el de salida no concuerdan con la marcha puesta: algo patina.",
    ATF + "; solenoide pegado; embragues gastados", RAT)
for i in range(1, 6):
    pon(f"P073{i}", "grave", f"{i}ª marcha: relación incorrecta",
        f"En {i}ª, el giro de entrada y el de salida no concuerdan: la marcha patina o no entra.",
        ATF + "; solenoide pegado; embragues gastados", RAT)
for cod, t in (("P0740", "falla en el circuito"), ("P0741", "no acopla"), ("P0742", "se queda acoplado"),
               ("P0743", "falla eléctrica"), ("P0744", "falla intermitente")):
    pon(cod, "atencion", f"Embrague del convertidor: {t}",
        "Es lo que une motor y caja a velocidad constante para gastar menos. Puede vibrar, gastar más o apagarse al frenar.",
        ATF + "; solenoide dañado; convertidor gastado", RAT)
for n, l in ((750, "A"), (755, "B"), (760, "C"), (765, "D")):
    for j, t in enumerate(("falla", "no actúa o pegado apagado", "pegado encendido", "falla eléctrica", "falla intermitente")):
        pon(f"P0{n + j}", "grave", f"Solenoide de cambio {l}: {t}",
            "Es una válvula eléctrica que hace entrar las marchas. La caja puede quedarse en una marcha o cambiar brusco.",
            ATF + "; solenoide sucio o dañado; " + ELEC, RAT)
pon("P0780", "grave", "La caja no logra hacer el cambio",
    "La computadora pidió un cambio y la caja no lo completó.", ATF + "; solenoide pegado; desgaste interno", RAT)

# --- P2 del estandar
for cod, g, cual, hacia in (("P2195", "atencion", "delantera", "pobre"), ("P2196", "atencion", "delantera", "rica"),
                            ("P2270", "leve", "trasera", "pobre"), ("P2271", "leve", "trasera", "rica")):
    pon(cod, g, f"Sonda {cual} clavada en {hacia}",
        f"La sonda de oxígeno {cual} marca siempre mezcla {hacia}.", SO + "; mezcla realmente " + hacia, RO)
for cod, t in (("P2646", "no actúa o pegado apagado"), ("P2647", "pegado encendido"),
               ("P2648", "circuito con señal baja"), ("P2649", "circuito con señal alta")):
    pon(cod, "atencion", f"Control de balancines (A): {t}",
        "Es el sistema que cambia el levantamiento de las válvulas; en Honda, el VTEC. Puede faltar fuerza.",
        "aceite bajo o sucio; solenoide o interruptor de presión dañado; " + ELEC,
        "Revisá primero el nivel y el estado del aceite; después, el conector del solenoide.")

# --- propios de Honda
H = "Código propio de Honda, puede variar por modelo. "
RH = " Confirmá el significado con el manual de servicio del Fit."
SD = ELEC + "; sensor dañado"
RS = "Revisá el sensor y su conector."
RB = "Revisá conectores y masas."
VR = "Falla eléctrica de la válvula que controla el ralentí. Puede apagarse al parar."
for cod, g, t, e, c, r in (
    ("P1106", "atencion", "Presión atmosférica: lectura fuera de lo esperado", "El sensor barométrico da un dato que no concuerda.", SD, RB),
    ("P1107", "atencion", "Presión atmosférica: señal baja", "El sensor barométrico da un voltaje muy bajo.", SD, RB),
    ("P1108", "atencion", "Presión atmosférica: señal alta", "El sensor barométrico da un voltaje muy alto.", SD, RB),
    ("P1121", "atencion", "Mariposa: posición más baja de lo esperado", "El sensor marca la mariposa más cerrada de lo calculado.", "cuerpo de aceleración sucio; sensor desviado", "Revisá la suciedad del cuerpo de aceleración."),
    ("P1122", "atencion", "Mariposa: posición más alta de lo esperado", "El sensor marca la mariposa más abierta de lo calculado.", "sensor desviado; mariposa que no cierra", "Revisá que la mariposa cierre por completo."),
    ("P1128", "atencion", "Presión del múltiple más baja de lo esperado", "El sensor MAP marca menos presión de la calculada.", "filtro de aire tapado; sensor desviado", "Revisá el filtro de aire y el sensor MAP."),
    ("P1129", "atencion", "Presión del múltiple más alta de lo esperado", "El sensor MAP marca más presión de la calculada.", "fuga de vacío; sensor desviado", "Buscá fugas de vacío."),
    ("P1162", "atencion", "Sonda delantera: falla en el circuito", "Falla eléctrica de la sonda delantera.", SO + "; " + ELEC, RO),
    ("P1163", "atencion", "Sonda delantera: responde lento", "La sonda delantera tarda en reaccionar.", SO, RO),
    ("P1164", "atencion", "Sonda delantera: lectura fuera de lo esperado", "La sonda delantera da un dato que no concuerda.", SO, RO),
    ("P1165", "atencion", "Sonda delantera: lectura fuera de lo esperado", "La sonda delantera da un dato que no concuerda.", SO, RO),
    ("P1166", "atencion", "Calefactor de la sonda delantera: falla eléctrica", "No funciona bien el calefactor de la sonda delantera.", "fusible; " + ELEC + "; sonda dañada", RO),
    ("P1167", "atencion", "Calefactor de la sonda delantera: falla del sistema", "No funciona bien el calefactor de la sonda delantera.", "fusible; " + ELEC + "; sonda dañada", RO),
    ("P1259", "atencion", "Sistema VTEC: falla", "El sistema que cambia el levantamiento de las válvulas no responde como debe. Puede faltar fuerza.", "aceite bajo o sucio; solenoide o interruptor de presión dañado", "Revisá primero el nivel y el estado del aceite."),
    ("P1297", "leve", "Detector de carga eléctrica: señal baja", "Falla el sensor que mide cuánta electricidad consume el carro.", ELEC + "; detector dañado", "Revisá los fusibles."),
    ("P1298", "leve", "Detector de carga eléctrica: señal alta", "Falla el sensor que mide cuánta electricidad consume el carro.", ELEC + "; detector dañado", "Revisá los fusibles."),
    ("P1300", "grave", "Fallas de encendido en varios cilindros", "Varios cilindros no queman bien. Si la luz PARPADEA, no aceleres a fondo.", "bujías; bobinas; entrada de aire; presión de gasolina baja", "Revisá bujías y bobinas."),
    ("P1361", "grave", "Sensor TDC 1: señal intermitente", "Se pierde a ratos la señal que indica la posición del motor. Puede apagarse.", SD, RS),
    ("P1362", "grave", "Sensor TDC 1: sin señal", "No llega la señal que indica la posición del motor. Puede no arrancar.", SD, RS),
    ("P1366", "grave", "Sensor TDC 2: señal intermitente", "Se pierde a ratos la segunda señal de posición del motor.", SD, RS),
    ("P1367", "grave", "Sensor TDC 2: sin señal", "No llega la segunda señal de posición del motor.", SD, RS),
    ("P1381", "grave", "Sensor de posición de cilindro: señal intermitente", "Se pierde a ratos la señal de posición de los cilindros.", SD, RS),
    ("P1382", "grave", "Sensor de posición de cilindro: sin señal", "No llega la señal de posición de los cilindros.", SD, RS),
    ("P1456", "leve", "Vapores de gasolina: fuga en el lado del tanque", "Se detectó una fuga de vapores en el tanque. No cambia cómo anda.", "tapa floja o con empaque roto; manguera agrietada", TAP),
    ("P1457", "leve", "Vapores de gasolina: fuga en el lado del canister", "Se detectó una fuga de vapores en el canister. No cambia cómo anda.", "válvula de ventilación que no cierra; manguera o canister agrietado", "Revisá el canister, sus mangueras y válvulas."),
    ("P1486", "leve", "Termostato: fuera de lo esperado", "La temperatura del motor no se comporta como debería.", "termostato pegado; refrigerante bajo", "Con el motor frío, revisá el nivel de refrigerante."),
    ("P1491", "atencion", "Válvula EGR: abre menos de lo debido", "La válvula EGR no llega a la posición pedida.", "válvula o conductos tapados de carbón; " + ELEC, "Revisá si tiene carbón."),
    ("P1498", "atencion", "Válvula EGR: sensor con voltaje alto", "El sensor de posición de la EGR da un voltaje muy alto.", ELEC + "; válvula dañada", "Revisá el conector de la EGR."),
    ("P1508", "atencion", "Válvula de ralentí: falla en el circuito", VR, ELEC + "; válvula dañada", "Revisá el conector de la válvula."),
    ("P1509", "atencion", "Válvula de ralentí: falla en el circuito", VR, ELEC + "; válvula dañada", "Revisá el conector de la válvula."),
    ("P1519", "atencion", "Válvula de ralentí: falla en el circuito", VR, ELEC + "; válvula dañada", "Revisá el conector de la válvula."),
    ("P1607", "grave", "Computadora del motor: falla interna", "La computadora encontró una falla en su propio circuito.", COMP, RC),
):
    pon(cod, g, t, H + e, c, r + RH)

if __name__ == "__main__":
    destino = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fit/src/main/res/raw/dtc.txt")
    with open(destino, "w", encoding="utf-8", newline="\n") as f:
        f.write("# GENERADO por tools/generar_dtc.py. No editar a mano.\n")
        f.write("# codigo<TAB>gravedad<TAB>titulo<TAB>explicacion<TAB>causas<TAB>que revisar\n")
        for cod in sorted(F):
            f.write("\t".join((cod,) + F[cod]) + "\n")
    print(len(F), "codigos")
