import re,shutil,os
from final import *
O='/mnt/project-files/look/icon';B=O+'/android-bigger/res'
shutil.copytree(O+'/android/res',B,dirs_exist_ok=True)
f=378/330;v=1080/f;G=build(**PAR);im=png(svg(G,grain(G),bg=False,vb=f'{540-v/2} {540-v/2} {v} {v}'),2160)
a=np.asarray(im).astype(np.float32)/255;a=a.copy();a[...,:3]*=a[...,3:]
for x,s in zip(('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'),(108,162,216,324,432)):
    r=np.clip(np.stack([np.asarray(Image.fromarray(a[...,i]).resize((s,s),Image.LANCZOS)) for i in range(4)],-1),0,1)
    r[...,:3]=np.where(r[...,3:]>0,r[...,:3]/np.maximum(r[...,3:],1e-5),0)
    Image.fromarray((np.clip(r,0,1)*255).round().astype(np.uint8),'RGBA').save(f'{B}/mipmap-{x}/ic_launcher_foreground.png',optimize=True)
p=B+'/drawable/ic_launcher_monochrome.xml';s=open(p).read()
s=re.sub(r'pathData="([^"]*)"',lambda m:'pathData="'+re.sub(r'-?\d+\.?\d*',lambda n:'%g'%round(54+(float(n[0])-54)*f,3),m[1])+'"',s);open(p,'w').write(s)
