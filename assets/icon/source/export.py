import os,sys,re
from final import *
from mono import MONO,msvg
import note as N
from PIL import ImageDraw,ImageFont
OUT=os.environ['OUT'];SC=float(os.environ['SC']);v=1080/SC;VB=f'{540-v/2:.3f} {540-v/2:.3f} {v:.3f} {v:.3f}';A=OUT+'/android/res'
for p in ['drawable','mipmap-anydpi-v26','values',*('mipmap-'+x for x in('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'))]:os.makedirs(f'{A}/{p}',exist_ok=True)
G=build(**PAR);gr=grain(G)
allg=unary=shapely.union_all([*G['A'].values(),G['D1'],G['D2']])
print('farthest from center (dp):',round(max(np.hypot(*(np.array(c)-540)) for p in allg.geoms if hasattr(allg,'geoms') for c in p.exterior.coords)/10,2) if hasattr(allg,'geoms') else '')
w=lambda f,s:open(f,'w').write(s)
w(f'{OUT}/sema-icon-master.svg',svg(G,gr,vb=VB))
w(f'{OUT}/sema-icon-clean-shapes.svg',svg(G,None,vb=VB))
fg=svg(G,gr,bg=False,vb=VB);w(f'{OUT}/sema-icon-foreground.svg',fg)
big=png(fg,2160)
def down(im,s): # premultiplied resize
    a=np.asarray(im).astype(np.float32)/255;a[...,:3]*=a[...,3:]
    c=[Image.fromarray(a[...,i]).resize((s,s),Image.LANCZOS) for i in range(4)];r=np.clip(np.stack([np.asarray(x) for x in c],-1),0,1)
    r[...,:3]=np.where(r[...,3:]>0,r[...,:3]/np.maximum(r[...,3:],1e-5),0);return Image.fromarray((np.clip(r,0,1)*255).round().astype(np.uint8),'RGBA')
for x,s in zip(('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'),(108,162,216,324,432)):down(big,s).save(f'{A}/mipmap-{x}/ic_launcher_foreground.png',optimize=True)
def vd(paths,vp,dp,col='#FFFFFFFF'):
    return f'<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="{dp}dp"\n    android:height="{dp}dp"\n    android:viewportWidth="{vp}"\n    android:viewportHeight="{vp}">\n'+''.join(f'    <path\n        android:fillColor="{col}"\n        android:pathData="{p}" />\n' for p in paths)+'</vector>\n'
M=build(**MONO)
for k in COL:
    M['A'][k]=MultiPolygon([q for p in M['A'][k].geoms for q in (lambda z:z.geoms if hasattr(z,'geoms') else [z])(p.buffer(-3.2).buffer(3.2)) if q.area>200])
def polys(g):return [p for k in COL for p in g['A'][k].geoms]+[g['D1'],g['D2']]
f108=lambda p:54+(p-540)/10*SC
w(f'{A}/drawable/ic_launcher_monochrome.xml',vd([path(p,f108,3) for p in polys(M)],108,108))
NG=N.note();b=(268,544);fn=lambda p:(p-b[0])/b[1]*24
w(f'{A}/drawable/ic_stat_sema.xml',vd([path(p,fn,3,.2) for p in polys(NG)],24,24))
w(f'{OUT}/sema-icon-one-color.svg',msvg(M,'#000',VB));w(f'{OUT}/sema-notification.svg',msvg(NG,'#000',f'{b[0]} {b[0]} {b[1]} {b[1]}'))
w(f'{A}/values/ic_launcher_background.xml',f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">{BG}</color>\n</resources>\n')
w(f'{A}/mipmap-anydpi-v26/ic_launcher.xml','<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@color/ic_launcher_background" />\n    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n</adaptive-icon>\n')
# ---- picture for him; built from the shipped 432px foreground so it is what the phone would draw
def squircle(s,n=4.3):
    q=s*4;g=(np.arange(q)+.5)/q*2-1;X,Y=np.meshgrid(abs(g),abs(g));return Image.fromarray(((X**n+Y**n<1)*255).astype(np.uint8)).resize((s,s),Image.LANCZOS)
def icon(s,src=None):
    if src is None:
        im=Image.new('RGBA',big.size,BG);im.alpha_composite(big);im=im.crop((360,360,1800,1800))
    else:im=src
    im=im.convert('RGB').resize((s,s),Image.LANCZOS).convert('RGBA');im.putalpha(squircle(s));return im
def shipped(s):
    f=Image.open(f'{A}/mipmap-xxxhdpi/ic_launcher_foreground.png');im=Image.new('RGBA',f.size,BG);im.alpha_composite(f);return icon(s,im.crop((72,72,360,360)))
icon(1024).save(f'{OUT}/sema-icon-1024.png');im=Image.new('RGBA',big.size,BG);im.alpha_composite(big);im.crop((360,360,1800,1800)).convert('RGB').resize((512,512),1).save(f'{OUT}/sema-icon-512-square.png')
F=lambda s,wt='Medium':ImageFont.truetype(f'/usr/share/fonts/opentype/inter/Inter-{wt}.otf',s)
W=1248;H=2190;I=Image.new('RGBA',(W,H),'#F3EEE6');d=ImageDraw.Draw(I)
def txt(x,y,s,f,c='#23211F',a='mm'):d.text((x,y),s,font=f,fill=c,anchor=a)
his=Image.open('/mnt/project-files/look/chosen-candidate-four-strands.jpg').crop((273,273,1806,1806))
S=580;I.alpha_composite(icon(S,his),(32,100));I.alpha_composite(icon(S),(W-32-S,100))
txt(32+S/2,54,'Your picture',F(36,'SemiBold'));txt(W-32-S/2,54,'The redraw',F(36,'SemiBold'))
# home screen mockup
y0=800;h=860;txt(W/2,752,'On your home screen, about real size (mockup)',F(36,'SemiBold'))
yy=np.linspace(0,1,h)[:,None,None];c0,c1=np.array([96,116,124]),np.array([196,160,132]);wp=np.broadcast_to(c0*(1-yy)+c1*yy,(h,W-64,3)).round().astype(np.uint8)
ma=Image.new('L',((W-64)*2,h*2),0);ImageDraw.Draw(ma).rounded_rectangle((0,0,(W-64)*2-1,h*2-1),120,fill=255)
I.paste(Image.fromarray(wp),(32,y0),ma.resize((W-64,h),1))
wh='#FFFFFF';txt(96,y0+48,'10:24',F(34,'SemiBold'),wh,'lm')
def glyph(m,vb,s,c):
    return png(msvg(m,c,vb),s*4).resize((s,s),Image.LANCZOS)
NV=f'{b[0]} {b[0]} {b[1]} {b[1]}'
I.alpha_composite(glyph(NG,NV,42,'#fff'),(204,y0+27))
txt(W/2,y0+205,'10:24',F(150,'Light'),wh);txt(W/2,y0+315,'Sunday, December 27',F(36),wh)
R=Image.open('/mnt/project-files/look/sema-style-reference.png').convert('RGB')
def ref(x,y):return R.crop((x,y,x+894,y+894))
apps=[('Cudo',icon(159,ref(63,63))),('Vox Motif',icon(159,ref(1023,63))),('Sema Chorus',shipped(159)),('Timer',icon(159,ref(63,1023)))]
for i,(n,ic) in enumerate(apps):
    cx=32+(W-64)*(i+.5)/4;I.alpha_composite(ic,(int(cx-79),y0+500));txt(cx,y0+700,n,F(31),wh)
# small versions
y=1730;txt(W/2,y,'The small one-color versions',F(36,'SemiBold'))
for i,(bgc,fc) in enumerate((('#DDE5D3','#3C4A32'),('#33402F','#CFE0BF'))):
    t=Image.new('RGBA',(159,159),bgc);t.putalpha(squircle(159));g=glyph(M,f'{540-360/SC} {540-360/SC} {720/SC} {720/SC}',159,fc);t.alpha_composite(g);I.alpha_composite(t,(76+i*195,y+72))
txt(76+177,y+282,'Themed home screen',F(30))
x=500;d.rounded_rectangle((x,y+66,W-40,y+236),44,fill='#FFFFFF')
t=Image.new('RGBA',(96,96),(0,0,0,0));ImageDraw.Draw(t).ellipse((0,0,95,95),fill='#1D221C');t.alpha_composite(glyph(NG,NV,60,'#FDECDA'),(18,18));I.alpha_composite(t,(x+34,y+103))
txt(x+160,y+130,'Sema Chorus',F(33,'SemiBold'),a='lm');txt(x+160,y+176,'The tests passed',F(31,'Regular'),'#5C5852','lm')
txt((x+W-40)/2,y+282,'Notification',F(30))
I=I.crop((0,0,W,2070));I.convert('RGB').save(f'{OUT}/sema-icon-home-screen.png',optimize=True)
# my own small-size check
T=Image.new('RGBA',(1400,760),'#808a90')
for i,s in enumerate((159,96,48,32)):
    k=shipped(s);z={159:2,96:3,48:6,32:8}[s];T.alpha_composite(k.resize((s*z,s*z),0),([10,345,650,955][i],10));T.alpha_composite(k,([10,345,650,955][i],420))
g=glyph(NG,NV,48,'#fff');T.alpha_composite(g.resize((288,288),0),(10,620-20));T.alpha_composite(glyph(NG,NV,63,'#fff'),(340,640))
T.save('small.png')
