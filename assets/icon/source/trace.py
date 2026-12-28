import numpy as np
from PIL import Image
from scipy import ndimage as ni
from skimage.morphology import skeletonize
from skimage.color import rgb2lab
im=Image.open('/mnt/project-files/look/chosen-candidate-four-strands.jpg').convert('RGB')
A=np.asarray(im).astype(float)
def flat(x,y,r=6):return np.median(A[y-r:y+r,x-r:x+r].reshape(-1,3),0)
s=1.0362
P=dict(ochre=(668,870),brick=(880,838),sage=(900,675),lilac=(835,1150),dot=(1456,1456),bg=(1000,1500),bg2=(600,1500))
col={k:flat(int(x*s),int(y*s)) for k,(x,y) in P.items()}
for k,v in col.items():print(k,v,'#%02X%02X%02X'%tuple(int(round(i)) for i in v))
# classify by nearest hue direction from bg, on median-smoothed image
B=np.stack([ni.median_filter(A[...,i],5) for i in range(3)],-1)
bg=col['bg'];D=B-bg;n=np.linalg.norm(D,axis=-1)
names=['ochre','brick','sage','lilac','dot']
dirs=np.stack([(col[k]-bg)/np.linalg.norm(col[k]-bg) for k in names])
cos=(D@dirs.T)/(n[...,None]+1e-6)
lab=np.where(n>28,cos.argmax(-1)+1,0);lab[cos.max(-1)<.9]=0
lab[:260]=0
M={}
for i,k in enumerate(names,1):
    m=ni.binary_closing(lab==i,iterations=4);m=ni.binary_opening(m,iterations=4)
    L,c=ni.label(m);sz=ni.sum(m,L,range(1,c+1));m=np.isin(L,[j+1 for j,z in enumerate(sz) if z>800])
    M[k]=ni.binary_fill_holes(m)
np.savez_compressed('masks.npz',**M)
vis=np.zeros(A.shape,np.uint8)
for k in names:vis[M[k]]=col[k]
for k in names[:4]:
    dt=ni.distance_transform_edt(M[k]);sk=skeletonize(M[k])
    v=dt[sk];print(k,'halfwidth pct',np.percentile(v,[10,25,50,75,90,97]))
    vis[ni.binary_dilation(sk&(dt>32),iterations=1)]=(255,255,255)
Image.fromarray(vis).crop((400,400,1700,1700)).save('masks.png')
for k in ['dot']:
    L,c=ni.label(M[k])
    for j in range(1,c+1):
        yy,xx=np.nonzero(L==j);print('dot',(xx.min()+xx.max())/2,(yy.min()+yy.max())/2,(xx.max()-xx.min()+1)/2,(yy.max()-yy.min()+1)/2)
