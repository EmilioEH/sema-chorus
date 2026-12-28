from final import *
MONO=dict(PAR,gapk=1.75,fg=11,dg=11,sliver=False)
NOTE=dict(PAR,gapk=2.7,fg=19,dg=17,sliver=False,hwk=1.2)
def msvg(G,fill='#fff',vb='180 180 720 720'):
    ps=[p for k in COL for p in G['A'][k].geoms]+[G['D1'],G['D2']]
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}">'+''.join(f'<path d="{path(p)}" fill="{fill}"/>' for p in ps)+'</svg>'
if __name__=='__main__':
    W=Image.new('RGB',(1500,760),(40,44,52))
    for i,q in enumerate((MONO,NOTE)):
        G=build(**q);m=msvg(G,vb='200 200 680 680')
        a=png(m,640);W.paste(a,(20+i*660,20),a)
        for j,w in enumerate((150,64,48,32)):
            a=png(m,w);W.paste(a,(1340,20+i*330+[0,155,225,280][j]),a)
    W.save('mono.png')
