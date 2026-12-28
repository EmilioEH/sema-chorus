import numpy as np,io,cairosvg,shapely
from PIL import Image
from shapely.geometry import MultiPolygon
from build import build,S1,S2
from bez import path
COL=dict(ochre='#E9A131',brick='#E05432',sage='#6B9074',lilac='#A593BF')
GR=dict(ochre='#653205',brick='#701D0E',sage='#1D2A20',lilac='#3E2F55')
BG='#1D221C';CREAM='#FDECDA';SPECK='#C9A98B'
PAR=dict(radius=330,gv=1.16,end=.7,hwk=1.14)
def grain(G,seed=7,sp=1.42):
    rng=np.random.default_rng(seed);hw,gp=G['hw'],G['gap'];U=G['U']
    d=(S2-S1)/np.linalg.norm(S2-S1)
    under=dict(ochre=[('lilac','main')],brick=[('sage','weave'),('ochre',None),('lilac','late')],
      sage=[('ochre',None),('lilac',None),('brick','early')],lilac=[('brick','launch'),('ochre','early')])
    out={};tot=0
    g=np.arange(200,880,sp);X,Y=np.meshgrid(g,g);X=X+(np.arange(len(g))%2)[:,None]*sp/2
    base=np.c_[X.ravel(),Y.ravel()]
    for k in [*COL,'dots']:
        P=base+rng.uniform(-.65,.65,base.shape)
        poly=G['A'][k] if k!='dots' else MultiPolygon([G['D1'],G['D2']])
        pt=shapely.points(P);shapely.prepare(poly);m=shapely.contains(poly,pt);P,pt=P[m],pt[m]
        t=(P-540)@d; p=np.zeros(len(P))
        if k!='dots':
            for o,z in under[k]:
                dd=np.maximum(shapely.distance(pt,U[o])-hw,0)
                ok={None:1,'main':t>-110,'weave':t>-130,'late':t>60,'launch':t<-60,'early':np.clip((-t-105)/60,0,1)}[z]
                flush=(t<-130)
                x=np.clip(1-(dd-np.where(dd>gp,gp*.6,0))/46,0,1)
                p=np.maximum(p,ok*.95*x**1.5)
            p=np.maximum(p,.014 if k in('ochre','brick') else .008)
        else: p[:]=.013
        # soft clumping, so the edge of the shade is uneven like a print
        keep=rng.random(len(P))<p;P,p=P[keep],p[keep]
        r=(.40+.35*np.sqrt(p))*rng.uniform(.75,1.3,len(P))
        if k=='dots':r*=.85
        s=[]
        for (x,y),q in zip(P,r):
            n=rng.integers(5,7);a=np.sort(rng.uniform(0,1,n)*.5+np.arange(n))/n*2*np.pi;rr=q*rng.uniform(.8,1.2,n)
            v=np.c_[x+rr*np.cos(a),y+rr*np.sin(a)].round(1);dv=np.diff(v,axis=0).round(1)
            s.append('M%g %gl'%tuple(v[0])+' '.join('%g %g'%tuple(w) for w in dv)+'z')
        out[k]=''.join(s);tot+=len(P)
    print('grains',tot);return out
def svg(G,gr=None,bg=True,vb='180 180 720 720',mask=None,extra=''):
    o=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}">'
    P={k:[path(p) for p in G['A'][k].geoms] for k in COL};P['dots']=[path(G['D1']),path(G['D2'])]
    if gr:
        o+='<defs>'+''.join(f'<clipPath id="c-{k}"><path d="{"".join(v)}"/></clipPath>' for k,v in P.items())+'</defs>'
    if bg:o+=f'<rect id="background" width="1080" height="1080" fill="{BG}"/>'
    for k,v in P.items():
        o+=f'<g id="{k}">'+''.join(f'<path d="{q}" fill="{COL.get(k,CREAM)}"/>' for q in v)
        if gr:o+=f'<g clip-path="url(#c-{k})"><path class="grain" d="{gr[k]}" fill="{GR.get(k,SPECK)}"/></g>'
        o+='</g>'
    return o+extra+'</svg>'
import resvg_py
def png(s,w):
    r=resvg_py.svg_to_bytes(svg_string=s,width=w);return Image.open(io.BytesIO(bytes(r))).convert('RGBA')
if __name__=='__main__':
    import time;t=time.time()
    G=build(**PAR);gr=grain(G);s=svg(G,gr);open('master.svg','w').write(s);print(len(s)//1024,'KB',time.time()-t)
    png(s,1440).convert('RGB').save('r1440.png');print(time.time()-t)
    b=png(s,2880).convert('RGB');z=Image.new('RGB',(1600,800));z.paste(b.crop((380,380,1180,1180)),(0,0));z.paste(b.crop((1500,1500,2300,2300)),(800,0));z.save('zoom.png')
