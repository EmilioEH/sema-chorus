import re
from final import *
from PIL import ImageDraw,ImageFont
from scipy import ndimage as ni
import base
# 1) how well the plain trace sits on his picture (weave only, before the agreed changes)
from build import lines,K
M=np.load('masks.npz');L=lines()
from skimage.draw import polygon as pg
from shapely.geometry import LineString
T={k:LineString(c).buffer(base.HW,cap_style=2) for k,c in L.items()}
for k in COL:
    yy,xx=np.nonzero(M[k]);t=((xx-535.5)+(yy-538.5))/2**.5;s=(t>520)&(t<1130)&(np.random.default_rng(0).random(len(xx))<.2)
    print(k,'share of his strand under my trace: %.3f'%shapely.contains_xy(T[k],xx[s],yy[s]).mean())
# 2) bigger option
big={}
for n,R in(('safe',330),('big',378)):
    f=R/330;G=build(**PAR);gr=grain(G);v=720/f;im=png(svg(G,gr,bg=False,vb=f'{540-v/2} {540-v/2} {v} {v}'),1440)
    b=Image.new('RGBA',im.size,BG);b.alpha_composite(im);big[n]=b
q=lambda s,n=4.3:(lambda g:Image.fromarray(((abs(g[0])**n+abs(g[1])**n<1)*255).astype(np.uint8)).resize((s,s),1))(np.meshgrid(*[(np.arange(s*4)+.5)/(s*4)*2-1]*2))
F=lambda s,wt:ImageFont.truetype(f'/usr/share/fonts/opentype/inter/Inter-{wt}.otf',s)
W=Image.new('RGBA',(1248,900),'#F3EEE6');d=ImageDraw.Draw(W)
for i,(n,t,u) in enumerate((('safe','1. Regular','Whole on any phone'),('big','2. Bigger','Dots get clipped on round icons'))):
    cx=324+i*600;d.text((cx,52),t,font=F(36,'SemiBold'),fill='#23211F',anchor='mm')
    a=big[n].resize((480,480),1);a.putalpha(q(480));W.alpha_composite(a,(cx-240,96))
    a=big[n].resize((159,159),1);c=a.copy();a.putalpha(q(159));W.alpha_composite(a,(cx-190,620));c.putalpha(q(159,2));W.alpha_composite(c,(cx+30,620))
    d.text((cx-110,806),'Your Fold',font=F(28,'Medium'),fill='#5C5852',anchor='mm');d.text((cx+110,806),'Round icons',font=F(28,'Medium'),fill='#5C5852',anchor='mm')
    d.text((cx,856),u,font=F(30,'Medium'),fill='#23211F',anchor='mm')
W.convert('RGB').save('/mnt/project-files/look/icon/sema-icon-size-options.png')
s=open('/mnt/project-files/look/icon/android/res/drawable/ic_launcher_monochrome.xml').read();print('longest path',max(map(len,re.findall('pathData="([^"]*)',s))))
z=png(open('/mnt/project-files/look/icon/sema-icon-one-color.svg').read().replace('#000','#fff'),1500);b=Image.new('RGBA',z.size,'#33402F');b.alpha_composite(z);b.crop((250,250,1250,1250)).save('monoz.png')
