import math
def pt(cx,cy,r,a): a=math.radians(a); return cx+r*math.cos(a),cy+r*math.sin(a)
def arc(cx,cy,r,a0,a1):
    x0,y0=pt(cx,cy,r,a0);x1,y1=pt(cx,cy,r,a1)
    return f"M{x0:.1f} {y0:.1f}A{r} {r} 0 {int(a1-a0>180)} 1 {x1:.1f} {y1:.1f}"
def dial(v,lo,hi,zonas,marcas):
    f=lambda x:180+180*(x-lo)/(hi-lo); cx,cy,r=110,100,82; s=''
    for a,b,c in zonas: s+=f'<path d="{arc(cx,cy,r,f(a)+1,f(b)-1)}" stroke="{c}" stroke-width="9" fill="none"/>'
    for m in marcas:
        x,y=pt(cx,cy,r-18,f(m)); s+=f'<text x="{x:.0f}" y="{y+5:.0f}" class="mk">{m}</text>'
    a=f(v); x0,y0=pt(cx,cy,48,a); x1,y1=pt(cx,cy,r+6,a)
    return f'<svg viewBox="0 0 220 112" class="dial">{s}<line x1="{x0:.1f}" y1="{y0:.1f}" x2="{x1:.1f}" y2="{y1:.1f}" stroke="#FF6A1A" stroke-width="5" stroke-linecap="round"/></svg>'
def tach(v):
    cx,cy,r=246,205,178; f=lambda k:160+220*k/7; s=f'<path d="{arc(cx,cy,r,160,380)}" stroke="#24272C" stroke-width="20" fill="none"/>'
    s+=f'<path d="{arc(cx,cy,r,f(6.2),380)}" stroke="#E5262B" stroke-width="20" fill="none"/><path d="{arc(cx,cy,r,160,f(v/1000))}" stroke="url(#g)" stroke-width="20" fill="none"/>'
    for i in range(0,15):
        k=i/2; L=24 if i%2==0 else 15; x0,y0=pt(cx,cy,r-14,f(k)); x1,y1=pt(cx,cy,r-14-L+8,f(k))
        s+=f'<line x1="{x0:.1f}" y1="{y0:.1f}" x2="{x1:.1f}" y2="{y1:.1f}" stroke="{"#E5262B" if k>=6.2 else "#8D949E"}" stroke-width="{3 if i%2==0 else 2}"/>'
        if i%2==0: x,y=pt(cx,cy,r-48,f(k)); s+=f'<text x="{x:.0f}" y="{y+9:.0f}" class="tk" fill="{"#FF5A5E" if k>6 else "#C9CED6"}">{i//2}</text>'
    x0,y0=pt(cx,cy,r-30,f(v/1000)); x1,y1=pt(cx,cy,r+13,f(v/1000))
    return f'<svg viewBox="0 0 492 348" style="width:100%;height:100%"><defs><linearGradient id="g"><stop offset="0" stop-color="#8A3A10"/><stop offset="1" stop-color="#FF6A1A"/></linearGradient></defs>{s}<line x1="{x0:.1f}" y1="{y0:.1f}" x2="{x1:.1f}" y2="{y1:.1f}" stroke="#fff" stroke-width="6" stroke-linecap="round"/><text x="246" y="230" class="rpm">{v:,}</text><text x="246" y="272" class="u">RPM</text><text x="246" y="322" class="u2">x 1000</text></svg>'.replace(',',' ')
def c(t,b,x=''): return f'<div class="c {x}"><h3>{t}</h3>{b}</div>'
def n(v,u,x=''): return f'<div class="n {x}">{v}<i>{u}</i></div>'
def barra(p,col): return f'<div class="b"><s style="width:{p}%;background:{col}"></s></div>'
az,gr,ro='#4C8DFF','#5A616B','#E5262B'
mez='<div class="mz"><s></s></div><div class="mt"><span>RICA</span><span>NORMAL</span><span>POBRE</span></div>'
esc=''.join(f'<span style="left:{(k-10)*10}%">{k}</span>' for k in (10,12,14,16,18,20))
grande='<div class="afr">14.7<i>AFR</i></div><div class="est">NORMAL</div><div class="gz"><s style="left:47%"></s></div><div class="esc">'+esc+'</div><div class="mt"><span>RICA: más gasolina</span><span>POBRE: más aire</span></div>'
cards=c('AIRE DE ADMISIÓN',dial(40,0,80,[(0,60,gr),(60,80,ro)],[0,80])+n('40','°C','d'))+c('MEZCLA',grande,'big')+c('GASOLINA',n('16','%')+barra(16,'#FFB020')+'<p>≈ 1.7 gal <b>≈ 75 km</b></p>')
cards+=c('ACELERADOR',n('18','%')+barra(18,'#FF6A1A'))+c('CONSUMO AHORA',n('≈ 34','MPG')+barra(57,'#C9CED6')+'<p>Promedio <b>≈ 31 MPG</b></p>')
cards+=c('VTEC ≈ ESTIMADO','<div class="vt">ACTIVO</div><p>Según RPM</p>')+c('RPM','<div class="rp">4 850</div>')+c('ESTE VIAJE','<div class="vj">0:42<i>h</i></div><div class="vj">18.3<i>km</i></div>')+c('CATALIZADOR',n('540','°C')+barra(54,'#C9CED6'))
menu=''.join(f'<div class="m">{x}</div>' for x in ['DATOS','CÓDIGOS','RECORRIDOS','GASOLINA','HORAS Y KM','CONFIGURACIÓN'])
css='''@import url(https://fonts.googleapis.com/css2?family=Barlow+Condensed:wght@500;600;700&display=block);
*{box-sizing:border-box;margin:0}body{width:1024px;height:600px;overflow:hidden;background:#000;color:#fff;font-family:"Barlow Condensed"}
.sb{height:56px;background:#1C1E22;color:#8D949E;font-size:20px;display:grid;place-items:center}.rel{font-size:46px;font-weight:700;line-height:1}.rel i{font-style:normal;font-size:20px;color:#B4BAC3;margin-left:6px}.pos{display:flex;gap:20px;margin-left:26px;font-size:20px;color:#B4BAC3;font-weight:600}.pos b{color:#fff;font-size:26px;font-weight:600;margin-left:3px}header{height:56px;display:flex;align-items:center;padding:0 12px 0 20px;gap:8px}header h1{font-size:30px;letter-spacing:5px;font-weight:700}header h1 em{color:#FF6A1A;font-style:normal;font-size:20px;letter-spacing:3px;margin-left:8px}
header p{flex:1;text-align:right;color:#B4BAC3;font-size:19px;margin-right:12px}.k{height:48px;min-width:60px;border-radius:10px;background:#191B1F;border:1px solid #34383F;display:grid;place-items:center;font-size:20px;font-weight:600;padding:0 14px}
.g{display:grid;grid-template-columns:repeat(4,1fr);grid-template-rows:repeat(3,1fr);gap:8px;padding:0 12px 12px;height:488px}
.c{background:linear-gradient(#15171A,#0C0D0F);border:1px solid #282B30;border-radius:12px;padding:7px 14px;position:relative;overflow:hidden}.big{grid-column:2/4;grid-row:1/3;padding:14px 26px;background:#08090A}.ancha{grid-column:2/4;text-align:center}.ancha h3{text-align:left}.rp{font-size:88px;font-weight:700;line-height:1.15;text-align:center}.vj{font-size:50px;font-weight:700;line-height:1.1}.vj i{font-style:normal;font-size:26px;color:#B4BAC3;margin-left:8px}.afr{font-size:128px;font-weight:700;line-height:.95;text-align:center;padding-left:60px}.afr i{font-style:normal;font-size:34px;color:#B4BAC3;margin-left:10px}.est{text-align:center;font-size:38px;font-weight:700;letter-spacing:4px;margin-bottom:13px;line-height:1.1}.gz{height:22px;border-radius:11px;background:linear-gradient(90deg,#4C8DFF 0 36%,#5A616B 36% 58%,#FFB020 58%);position:relative}.gz s{position:absolute;top:-9px;width:12px;height:40px;margin-left:-6px;background:#fff;border-radius:6px;outline:4px solid #08090A}.esc{position:relative;height:26px;margin-top:12px;font-size:20px;color:#C9CED6;font-weight:600}.esc span{position:absolute;transform:translateX(-50%)}.esc span:first-child{transform:none}.esc span:last-child{transform:translateX(-100%)}.vt{font-size:52px;font-weight:700;color:#FF6A1A;line-height:1.35}
h3{font-size:19px;letter-spacing:1.2px;font-weight:600;color:#B4BAC3}.n{font-size:60px;font-weight:700;line-height:1.02}.n i{font-style:normal;font-size:24px;color:#B4BAC3;margin-left:6px;font-weight:600}
.dial{position:absolute;left:12px;right:12px;bottom:24px;width:200px;margin:0 auto}.d{position:absolute;left:0;right:0;bottom:2px;text-align:center;font-size:50px}
.b{height:12px;border-radius:6px;background:#24272C;margin-top:8px;overflow:hidden}.b s{display:block;height:100%}.c p{font-size:22px;color:#C9CED6;margin-top:5px;font-weight:500}.c p b{float:right;color:#fff}
.mz{height:12px;border-radius:6px;margin-top:8px;background:linear-gradient(90deg,#4C8DFF 0 30%,#5A616B 30% 70%,#FFB020 70%);position:relative}.mz s{position:absolute;left:calc(50% - 4px);top:-5px;width:8px;height:22px;background:#fff;border-radius:4px;outline:3px solid #0C0D0F}.mt{display:flex;justify-content:space-between;font-size:17px;color:#B4BAC3;margin-top:6px;font-weight:600}
text{font-family:"Barlow Condensed";font-weight:600;text-anchor:middle}.mk{font-size:15px;fill:#B4BAC3}.tk{font-size:28px}.rpm{font-size:98px;font-weight:700;fill:#fff}.u{font-size:28px;fill:#B4BAC3;letter-spacing:4px}.u2{font-size:19px;fill:#B4BAC3}
.mas{border:2px dashed #5A616B;background:#08090A;display:grid;place-items:center;font-size:36px;font-weight:700}.ov{position:absolute;inset:112px 0 0;background:#000000e6;padding:12px;display:grid;grid-template-columns:repeat(3,1fr);grid-template-rows:1fr 1fr;gap:12px}.m{background:#191B1F;border:1px solid #3C414A;border-radius:14px;display:grid;place-items:center;font-size:36px;font-weight:700;letter-spacing:1px}'''
svgm='<svg width="30" height="24" stroke="#fff" stroke-width="3.5" stroke-linecap="round"><path d="M2 3H28M2 12H28M2 21H28"/></svg>'; svgx='<svg width="24" height="24" stroke="#fff" stroke-width="3.5" stroke-linecap="round"><path d="M3 3L21 21M21 3L3 21"/></svg>'
a=cards.index('<div class="c "><h3>CATALIZADOR'); vacia=cards[:a]+'<div class="c mas">+ MÁS</div>'
for nom,ex in (('tablero',''),('mas',''),('menu',f'<div class="ov">{menu}</div>')):
    open(f'm_{nom}.html','w',encoding='utf-8').write(f'<!DOCTYPE html><meta charset=utf-8><style>{css}</style><div class=sb>Barra del radio (siempre visible)</div><header><div class=rel>8:12<i>p. m.</i></div><div class=pos><span>LAT <b>14.63490</b></span><span>LON <b>-90.50690</b></span><span>ALT <b>1 502 m</b></span></div><p>OBD · GPS · Grabando</p><div class=k>{svgm}</div><div class=k>{svgx}</div></header><div class=g>{vacia if nom=="mas" else cards}</div>{ex}')
