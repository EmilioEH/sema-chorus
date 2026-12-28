# outline polyline -> smooth cubic Beziers with true corners kept (Schneider-style least squares)
import numpy as np
def B(t):return np.c_[(1-t)**3,3*t*(1-t)**2,3*t*t*(1-t),t**3]
def fitc(P,t0,t1,tol,out,depth=0):
    n=len(P)
    if n<4:
        out.append((P[0],P[0]+(P[-1]-P[0])/3,P[-1]-(P[-1]-P[0])/3,P[-1]));return
    u=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))];L=u[-1];u/=L
    for it in range(5):
        b=B(u);R=P-(b[:,:1]+b[:,1:2])*P[0]-(b[:,2:3]+b[:,3:])*P[-1]
        A=np.r_[np.c_[b[:,1]*t0[0],b[:,2]*t1[0]],np.c_[b[:,1]*t0[1],b[:,2]*t1[1]]]
        a=np.linalg.lstsq(A,np.r_[R[:,0],R[:,1]],rcond=None)[0]
        if min(a)<L*.02:a=np.array([L/3,L/3])
        C=np.array([P[0],P[0]+a[0]*t0,P[-1]+a[1]*t1,P[-1]])
        Q=B(u)@C;e=np.linalg.norm(Q-P,axis=1)
        if e.max()<tol:out.append(tuple(C));return
        d1=3*((1-u)**2)[:,None]*(C[1]-C[0])+6*(u*(1-u))[:,None]*(C[2]-C[1])+3*(u*u)[:,None]*(C[3]-C[2])
        u=np.clip(u-((Q-P)*d1).sum(1)/((d1**2).sum(1)+1e-9),0,1);u=np.maximum.accumulate(u)
    m=int(np.clip(e.argmax(),2,n-3)) if depth<12 else n//2
    k=min(4,m,n-1-m);t=P[m+k]-P[m-k];t=t/np.linalg.norm(t)
    fitc(P[:m+1],t0,-t,tol,out,depth+1);fitc(P[m:],t,t1,tol,out,depth+1)
def ring(co,tol=.12,step=1.0,ang=24):
    P=np.array(co)[:-1];n=len(P)
    from shapely.geometry import LineString
    # corners measured over a short arm so tiny edges don't hide them
    l=LineString(np.r_[P,P[:1]]);L=l.length
    s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]
    arm=1.2;at=lambda x:np.array(l.interpolate(x%L).coords[0])
    T=[]
    for i in range(n):
        a=P[i]-at(s[i]-arm);b=at(s[i]+arm)-P[i]
        T.append(abs(np.degrees(np.arctan2(a[0]*b[1]-a[1]*b[0],a@b))))
    T=np.array(T);cs=[i for i in range(n) if T[i]>ang and T[i]>=max(T[j%n] for j in range(i-6,i+7) if min((s[j%n]-s[i])%L,(s[i]-s[j%n])%L)<2.5)]
    if not cs: cs=[0]
    out=[]
    for a,b in zip(cs,cs[1:]+[cs[0]]):
        x0=s[a];x1=s[b] if b>a else s[b]+L
        m=max(2,int((x1-x0)/step)+1)
        Q=np.array([at(x) for x in np.linspace(x0,x1,m)])
        if len(cs)==1 and T[cs[0]]<ang:
            t=Q[1]-Q[-2];t/=np.linalg.norm(t);fitc(Q,t,-t,tol,out);continue
        j=min(3,m-1);t0=Q[j]-Q[0];t1=Q[-1-j]-Q[-1]
        fitc(Q,t0/np.linalg.norm(t0),t1/np.linalg.norm(t1),tol,out)
    return out
def path(poly,fx=lambda p:p,nd=2,tol=.12):
    f=lambda p:' '.join(('%.*f'%(nd,v)).rstrip('0').rstrip('.') for v in fx(np.asarray(p)))
    s=''
    for r in [poly.exterior,*poly.interiors]:
        c=ring(r.coords,tol);s+='M'+f(c[0][0])
        for q in c:s+='C'+' '.join(f(x) for x in q[1:])
        s+='Z'
    return s
