from final import *
from mono import msvg
from shapely.geometry import LineString,Point
from shapely.ops import unary_union
# tiny one-color glyph: same two dots, two strands that weave between them
def note(waves=2,amp=108,hw=30,gap=20,r1=44,r2=62,R=350,sk=0.0):
    d=np.array([1,1])/2**.5;n=np.array([-1,1])/2**.5
    a=-(R-r1);b=R-r2;t=np.linspace(0,1,900)
    env=np.sin(np.pi*t)**.35 if waves==1 else np.ones_like(t)
    y=amp*np.sin(np.pi*waves*t)
    # lean the waves so bends look squared like the weave
    def L(s):
        u=a+(b-a)*t+sk*s*np.sin(2*np.pi*waves*t)
        return LineString(540+u[:,None]*d+(s*y)[:,None]*n)
    l1,l2=L(1),L(-1)
    A,B=[l.buffer(hw,cap_style=2) for l in(l1,l2)]
    for i in range(1,waves):
        c=540+(a+(b-a)*i/waves)*d;z=Point(c).buffer(105)
        if i%2: B=B.difference(l1.buffer(hw+gap,cap_style=2).intersection(z))
        else: A=A.difference(l2.buffer(hw+gap,cap_style=2).intersection(z))
    D1=Point(540+a*d).buffer(r1);D2=Point(540+b*d).buffer(r2)
    out=[]
    for S in(A,B):
        q=S.difference(D1.buffer(gap*.9)).difference(D2.buffer(gap*.9)).buffer(-4).buffer(4)
        out+=[p for p in(q.geoms if hasattr(q,'geoms') else [q]) if p.area>600]
    return dict(A={k:MultiPolygon(out if k=='ochre' else []) for k in COL},D1=D1,D2=D2)
if __name__=='__main__':
    W=Image.new('RGB',(1720,640),(40,44,52))
    for i,kw in enumerate([dict(),dict(waves=3,amp=105),dict(waves=3,amp=125,hw=23,sk=22),dict(waves=2,amp=135,sk=30)]):
        m=msvg(note(**kw),vb='280 280 520 520');a=png(m,400);W.paste(a,(10+i*430,10),a)
        x=20+i*430
        for w in(96,63,48,32):
            a=png(m,w);W.paste(a,(x,460),a);x+=w+20
    W.save('note.png')
