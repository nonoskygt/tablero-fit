# -*- coding: utf-8 -*-
"""ELM327 de mentira: un clon "v2.1" en linea K, para probar sin carro.

  python tools/elm_falso.py 35000 estado.txt

La version de pruebas de la app (assembleDebug) se conecta sola, tras:
  adb -s emulator-5584 reverse tcp:35000 tcp:35000
estado.txt se relee en cada orden, asi que se cambia en marcha:

  llave=1
  rpm=850
  vel=0
  almacenados=P0301,P1999
  pendientes=P0420
  can=1             (como el Fit: CAN de 29 bits, modulo 0E, relleno 55)
  perdida=85        (con can=1: cuantas de cada 100 se pierden)
  buscando=0        (lo mismo, si la pregunta va con busqueda de protocolo)
  nivel=16 pedal=18 lambda=1.0 cat=540 carga=30   (cat=no: no contesta)
  temp=85           (del motor)
  mudo=1            (contesta al 0100 y a nada mas)

Se porta como los malos: rechaza ordenes con "?", no hace caso a ATS0, su
busqueda automatica no encuentra la linea K y tarda en despertar el bus.
"""
import random, socket, sys, time

class Elm:
    def __init__(self, ruta):
        self.ruta, self.proto, self.bus = ruta, "0", False
        self.busca = False

    def estado(self):
        e = {"llave": "1", "rpm": "850", "vel": "0", "almacenados": "", "pendientes": ""}
        try:
            for l in open(self.ruta, encoding="utf-8"):
                if "=" in l:
                    k, v = l.strip().split("=", 1)
                    e[k] = v
        except OSError:
            pass
        return e

    def codigos(self, prefijo, lista):
        c = [("PCBU".index(x[0]) << 14) | int(x[1:], 16) for x in lista.split(",") if x]
        while len(c) % 3 or not c:
            c.append(0)
        return "\r".join(prefijo + "".join(" %02X %02X" % (n >> 8, n & 255) for n in c[i:i + 3]) for i in range(0, len(c), 3))

    def responder(self, orden):
        o, e = orden.upper().replace(" ", ""), self.estado()
        if e.get("can") == "1": return self.como_el_fit(o, e)
        if o.startswith("AT"):
            if o == "ATZ":
                time.sleep(0.8); self.bus = False
                return "\r\rELM327 v2.1"
            if o.startswith("ATSP"):
                self.proto, self.bus = o[4:], False
                return "OK"
            if o == "ATRV": return "13.9V" if int(e["rpm"]) else "12.3V"
            if o == "ATDPN": return self.proto
            return "?" if o in ("ATAT1", "ATAT0", "ATS0") else "OK"
        if e["llave"] != "1" or self.proto != "3":
            time.sleep(1.5); self.bus = False
            return "UNABLE TO CONNECT" if self.proto == "0" else "BUS INIT: ...ERROR"
        antes = ""
        if not self.bus:
            time.sleep(2.5); self.bus = True; antes = "BUS INIT: ...OK\r"
        time.sleep(0.09)
        return antes + self.dato(o, e)

    def como_el_fit(self, o, e):
        time.sleep(0.04)
        if o.startswith("AT"):
            if o == "ATZ": return "ELM327 v2.1"
            if o.startswith("ATSP"): self.proto = o[-1]
            if o.startswith("ATSP") or o.startswith("ATTP"): self.busca = o.startswith("ATTP")
            if o.startswith("ATTP"): self.proto = o[-1]
            return {"ATRV": "14.4V" if int(e["rpm"]) else "12.5V", "ATDPN": "A7"}.get(o, "OK")
        if self.proto not in "07": time.sleep(1); return "BUS INIT: ...ERROR"
        busca, self.busca = self.busca, False
        time.sleep(0.4 if busca else 0.09)
        pierde = int(e.get("buscando" if busca else "perdida", e.get("perdida", "0")))
        if e["llave"] != "1" or random.randrange(100) < pierde: return random.choice(["NO DATA"] * 3 + ["CAN ERROR"])
        if o == "04":
            borrado = e.get("borrado", "si")   # si, no, o perdido: borra pero la respuesta no llega
            if borrado == "no": return "7F0422".ljust(14, "5")
            t = "".join("almacenados=\n" if l.startswith("almacenados") else "pendientes=\n" if l.startswith("pendientes") else l for l in open(self.ruta, encoding="utf-8"))
            open(self.ruta, "w", encoding="utf-8").write(t)
            return "NO DATA" if borrado == "perdido" else "44".ljust(14, "5")
        if o[:2] == "02":   # cuadro congelado
            if not e["almacenados"]: return "42020000000000" if o[2:4] == "02" else "NO DATA"
            if o[2:4] == "02": return "420200%04X5555" % int(e["almacenados"].split(",")[0][1:], 16)
            r = self.dato("01" + o[2:4], e).replace(" ", "")
            return ("42" + r[2:4] + "00" + r[4:]).ljust(14, "5") if r[:2] == "41" else "NO DATA"
        largos = {"0902": "490201" + b"JHMGE8H50AS000001".hex(), "0904": "490401" + b"37805-RSH-A010".hex() + "0000",
                  "0601": "46" + "01810B020001000300" + "01860B000000000000", "0621": "46" + "218120018000000100", "0639": "46" + "3990FEFF00FE00FF80"}
        if o[:4] in largos: return self.partido(largos[o[:4]].upper())
        cortos = {"0600": "460080000001", "0620": "462080000080", "0906": "4906011234ABCD"}
        if o[:4] in cortos: return cortos[o[:4]].ljust(14, "5")
        if o in ("03", "07"):
            c = [x for x in e["almacenados" if o == "03" else "pendientes"].split(",") if x]
            r = "4%s%02X" % (o[1], len(c)) + "".join("%04X" % (("PCBU".index(x[0]) << 14) | int(x[1:], 16)) for x in c)
            if len(r) > 14: return self.partido(r)
        else:
            r = self.dato(o[:4], e).replace(" ", "")
            if r == "NODATA": return "NO DATA"
        return r.ljust(14, "5")

    def partido(self, r):
        t = [r[:12]] + [r[i:i + 14].ljust(14, "5") for i in range(12, len(r), 14)]
        return "%03X\r" % (len(r) // 2) + "\r".join("%X:%s" % (i % 16, x) for i, x in enumerate(t))

    def dato(self, o, e):
        rpm = int(e["rpm"]) * 4
        n = len([x for x in e["almacenados"].split(",") if x])
        fijos = {
            "0100": "41 00 BE 3E A8 13", "0120": "41 20 80 1F F0 11", "0140": "41 40 FA D0 00 00",
            "012F": "41 2F %02X" % round(float(e.get("nivel", 16)) * 2.55), "0149": "41 49 %02X" % round(float(e.get("pedal", 18)) * 2.55), "014A": "41 4A 24", "014C": "41 4C 20",
            "0134": "41 34 %04X 80 00" % round(float(e.get("lambda", 1)) * 32768), "013C": "41 3C %04X" % round((float(e.get("cat", 540)) + 40) * 10) if e.get("cat") != "no" else "NO DATA",
            "0143": "41 43 00 %02X" % round(float(e.get("carga", 30)) * 2.55), "0144": "41 44 80 00", "0142": "41 42 38 0E", "0141": "41 41 00 07 65 04", "0145": "41 45 10", "0147": "41 47 30",
            "0113": "41 13 03", "0115": "41 15 90 FF", "011C": "41 1C 01", "011F": "41 1F 02 58", "012C": "41 2C 00", "012D": "41 2D 80", "012E": "41 2E 20", "0130": "41 30 22", "0131": "41 31 01 40",
            "0132": "41 32 FF 10", "0133": "41 33 55", "0103": "41 03 02 00",
            "0101": "41 01 %02X 07 65 04" % ((0x80 if n else 0) | n),
            "010C": "41 0C %02X %02X" % (rpm >> 8, rpm & 255), "010D": "41 0D %02X" % int(e["vel"]),
            "0104": "41 04 4A", "0105": "41 05 %02X" % (int(e.get("temp", 85)) + 40), "0106": "41 06 82", "0107": "41 07 7C",
            "010B": "41 0B 23", "010E": "41 0E 94", "010F": "41 0F 44", "0111": "41 11 26", "0121": "41 21 00 00",
        }
        if e.get("mudo") == "1" and o != "0100": return "NO DATA"
        if o == "03": return self.codigos("43", e["almacenados"])
        if o == "07": return self.codigos("47", e["pendientes"])
        return fijos.get(o, "NO DATA")

def servir(puerto, ruta):
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("127.0.0.1", puerto)); s.listen(1)
    while True:
        c, _ = s.accept()
        elm, buf = Elm(ruta), b""
        print("conectado", flush=True)
        try:
            while True:
                d = c.recv(1024)
                if not d: break
                buf += d
                while b"\r" in buf:
                    linea, _, buf = buf.partition(b"\r")
                    orden = linea.decode("ascii", "replace").strip()
                    if orden:
                        r = elm.responder(orden)
                        print(orden, "->", repr(r), flush=True)
                        c.sendall((r + "\r\r>").encode("ascii"))
        except OSError:
            pass
        c.close()

if __name__ == "__main__":
    servir(int(sys.argv[1]), sys.argv[2])
