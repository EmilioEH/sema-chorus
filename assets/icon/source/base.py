# faithful trace of the chosen picture: centerlines (full-res px coords)
import numpy as np
from scipy import ndimage as ni
from scipy.interpolate import splprep,splev
from skimage.morphology import skeletonize
O=400
HW=35.8
guides=dict(
 ochre=dict(pre=[(135,138),(170,172)],post=[(990,950),(1020,995),(1060,1045),(1108,1108)]),
 brick=dict(pre=[(135,110),(180,150),(238,208),(280,262),(311,318)],post=[(880,925),(945,985),(1108,1108)]),
 sage=dict(pre=[(300,265),(345,292)],post=[(720,945),(775,982),(855,1000),(950,1013),(1030,1060),(1108,1115)]),
 lilac=dict(pre=[(100,140),(137,180),(203,245),(268,303),(350,363),(420,425),(465,485)],post=[(1045,1050),(1108,1108)]))
def hidden(k,pts): return pts
def center(k):
    M=np.load('masks.npz')[k]
    dt=ni.distance_transform_edt(M);sk=skeletonize(M)&(dt>33.2)
    L,c=ni.label(sk,np.ones((3,3)))
    segs=[]
    for j in range(1,c+1):
        yy,xx=np.nonzero(L==j)
        if len(xx)<40:continue
        P=np.c_[xx,yy].astype(float)
        def walk(s0):
            Q=P.copy();cur=s0;out=[]
            while len(Q):
                i=np.argmin(((Q-cur)**2).sum(1))
                if ((Q[i]-cur)**2).sum()>30:break
                cur=Q[i];out.append(cur);Q=np.delete(Q,i,0)
            return out
        out=walk(walk(P[0])[-1])
        if sum(out[0])>sum(out[-1]):out=out[::-1]
        out=np.array(out)[10:-10]
        if len(out)>15:segs.append(out)
    segs.sort(key=lambda s:s.mean(0).sum())
    return segs
def fit(k,segs,pre,post,s=1.2):
    P=[np.array(pre,float)+O]
    W=[np.full(len(pre),.35)]
    for g in segs:
        g=g[::4];P.append(g);W.append(np.full(len(g),1.))
    P.append(np.array(post,float)+O);W.append(np.full(len(post),.35))
    P=np.vstack(P);W=np.concatenate(W)
    keep=np.r_[True,np.linalg.norm(np.diff(P,axis=0),axis=1)>2];P,W=P[keep],W[keep]
    tck,u=splprep(P.T,w=W,s=len(P)*s,k=3)
    return np.array(splev(np.linspace(0,1,1500),tck)).T
if __name__=='__main__':
    from PIL import Image,ImageDraw
    im=Image.open('/mnt/project-files/look/chosen-candidate-four-strands.jpg').convert('RGB')
    C={}
    d=ImageDraw.Draw(im)
    from shapely.geometry import LineString
    for k,g in guides.items():
        S=center(k);print(k,[len(x) for x in S],[tuple((x[0]-O).astype(int)) for x in S],[tuple((x[-1]-O).astype(int)) for x in S])
        c=fit(k,S,g['pre'],g['post']);C[k]=c
        d.line([tuple(p) for p in c],fill=(255,255,255),width=2)
        b=LineString(c).buffer(HW,cap_style=2)
        for r in ([b] if b.geom_type=='Polygon' else b.geoms): d.line(list(r.exterior.coords),fill=(0,255,255),width=2)
    np.savez('center.npz',**C)
    im.crop((420,420,1660,1660)).save('overlay1.png')
