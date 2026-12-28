# final geometry: traced weave + the three agreed changes, in a 1080-unit canvas (108dp x10; launcher shows 180..900)
import numpy as np,sys,json
from shapely.geometry import LineString,Point,Polygon,MultiPolygon
from shapely.ops import unary_union
import base
O=400
S1=np.array([535.5,538.5]);S2=np.array([1508.5,1508.5])
K=720/1537.
def lines():
    seg={k:base.center(k) for k in base.guides}
    g=dict(
     ochre=([(136,139),(178,196),(228,262),(271,332)],[(990,942),(1026,985),(1072,1036),(1115,1080)]),
     brick=([(136,139),(202,186),(262,250),(312,322),(352,378)],[(880,925),(925,975),(1000,1040)]),
     sage=([(136,139),(224,158),(308,220),(370,274),(430,303)],[(712,932),(758,982),(822,1008),(900,1033),(980,1070),(1050,1102),(1108,1115)]),
     lilac=([(136,139),(160,206),(202,262),(264,313),(345,352),(426,403),(464,480)],[(1045,1050),(1108,1108)]))
    out={}
    for k,(a,b) in g.items():
        sg=seg[k]
        if k=='ochre': sg=[sg[0][sg[0][:,1]>400+385]]+sg[1:]
        if k=='sage': sg=[sg[0][sg[0][:,0]>400+450]]+sg[1:]
        out[k]=base.fit(k,sg,a,b,s=1.6)
    return out
def make_warp(total=None,gv=1.0,end=1.0):
    d=(S2-S1)/np.linalg.norm(S2-S1);n=np.array([-d[1],d[0]]);L=np.linalg.norm(S2-S1)
    t=np.linspace(-200,L+200,4000)
    w=1/(1+np.exp(-(t-250)/60))*1/(1+np.exp((t-1180)/60))
    # slope = a*w + b*(1-w); solve a so total matches given b
    ins=(t>=0)&(t<=L);dt=t[1]-t[0]
    a=(total-end*(1-w)[ins].sum()*dt)/(w[ins].sum()*dt)
    sl=a*w+end*(1-w);f=np.cumsum(sl)*dt;f-=np.interp(0,t,f)
    print('weave slope along',round(a,3))
    return lambda P:np.c_[np.interp((P-S1)@d,t,f),((P-S1)@n)*gv],d,n
def build(radius=330,gv=1.12,end=.8,hwk=1.06,gapk=1.0,dot=1.0,rot0=True,gap=15.5,fg=0,dg=0,sliver=True):
    r1,r2=66*K*dot,100*K*dot
    total=(2*radius-r1-r2)/K
    f,d,n=make_warp(total,gv,end)
    c0=-(radius-r1)
    def to(P):
        q=f(P)*K;q[:,0]+=c0
        return 540+q[:,:1]*d+q[:,1:]*n
    hw=base.HW*K*hwk;gp=gap*K*gapk
    C={k:to(v) for k,v in lines().items()}
    # resample evenly
    for k,c in C.items():
        l=LineString(c);C[k]=np.array([l.interpolate(x).coords[0] for x in np.arange(0,l.length,1.0)])
    lo=np.linalg.norm(C['brick']-0,axis=1)
    A={k:LineString(c).buffer(hw,cap_style=2,quad_segs=32) for k,c in C.items()}
    D1=Point(540+c0*d).buffer(r1,quad_segs=64);D2=Point(540+(radius-r2)*d).buffer(r2,quad_segs=64)
    U={k:LineString(c) for k,c in C.items()}
    def cut(under,over,where=None,g=gp):
        z=U[over].buffer(hw+g,cap_style=2,quad_segs=32)
        if where is not None: z=z.intersection(where)
        A[under]=A[under].difference(z)
    def half(t0,t1): # diagonal band in original px along the diagonal
        a=to(np.array([S1+d*t0]))[0];b=to(np.array([S1+d*t1]))[0]
        return Polygon([a-n*900,a+n*900,b+n*900,b-n*900])
    weave=half(400,1500);launch=half(-200,400)
    # over / under order exactly as in the picture
    cut('ochre','lilac',half(500,900)); cut('ochre','lilac',half(900,1500),fg)
    cut('brick','sage',weave); cut('brick','ochre',weave); cut('brick','lilac',half(880,1500))
    cut('sage','ochre',weave); cut('sage','lilac',weave)
    # lilac dives under brick: flush on the launch side, gap on the far side
    bc=C['brick'];nb=np.gradient(bc,axis=0);nb/=np.linalg.norm(nb,axis=1)[:,None];nb=np.c_[nb[:,1],-nb[:,0]] # up-right side
    j=np.linalg.norm(bc-to(np.array([S1+d*560]))[0],axis=1).argmin()
    up=Polygon(np.r_[bc[:j],(bc[:j]+nb[:j]*(hw+60))[::-1]]).buffer(0)
    lil=unary_union([A['lilac'].difference(U['brick'].buffer(hw+gp).intersection(half(-200,750))).difference(up),A['lilac'].intersection(up).difference(U['brick'].buffer(hw+fg).intersection(half(-200,750)))])
    A['lilac']=lil.difference(U['ochre'].buffer(hw+fg).intersection(launch))
    A['brick']=A['brick'].difference(U['ochre'].buffer(hw+fg).intersection(launch))
    A['sage']=A['sage'].difference(U['brick'].buffer(hw+fg).intersection(launch))
    # brick stays hidden after it dives under lilac
    far=half(1005,1500)
    for k in A:
        a=A[k].difference(D1.buffer(dg)).difference(D2.buffer(dg))
        ps=[p for p in (a.geoms if hasattr(a,'geoms') else [a]) if p.area>25]
        if k=='brick': ps=[p for p in ps if not far.contains(p.representative_point()) ]
        if k=='lilac': ps=[p for p in ps if p.area>150 or p.intersects(up)]
        if k=='lilac' and not sliver: ps=[max(ps,key=lambda p:p.area)]
        if not sliver: ps=[p for p in ps if p.area>260]
        A[k]=MultiPolygon(ps)
    return dict(A=A,C=C,U=U,D1=D1,D2=D2,hw=hw,gap=gp)
