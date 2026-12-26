"""Bowline as the person sees it who stands in front of the tree. Sketch, not in the app."""
from rope import *
from knots import BOW
import rope as M
from PIL import ImageFont
BOX=(-14,-2,408,306); SIZE=(960,720); r=6.4; TX,TB,TR=190,98,40
s=1.5; CX,H=190,296
q=[(-(x-100)*s+CX, -y*s*.98+H) for x,y in BOW]
S=[(q[0][0],330),(q[1][0],262)]+q[2:12]
# the long part goes up on the left, behind the trunk, down on the right
S+=[(136,214),(118,176),(118,128),(134,84),(152,60),(190,46),(228,60),(248,86),(258,116),(246,142),(218,146)]
S+=q[20:35]+[(q[35][0],q[35][1]+4)]
SG='OUUOOUOUUOUOOU'
def ground(W,H,tr):
    f,ox,oy=tr; y=(np.arange(H)-oy)/f; im=np.empty((H,W,3)); im[:]=PAPER
    k=np.clip((y-62)/10,0,1)[:,None,None]
    g=np.array([222,229,196.])[None,None]
    im[:]=im*(1-k)+g*k
    return im
def back(q,a,b,d=50):
    """Between the marks a and b the rope is behind the trunk."""
    i=np.arange(len(q.p)); u=np.clip((i-q.marks[a])/(q.marks[b]-q.marks[a]),0,1); q.p[:,2]-=d*np.sin(u*math.pi)
T=Pole((TX,-20),(TX,TB),TR,(158,116,76),'trunk')
def smooth(P,sg,a,b):
    q=flat([P],sg,r=r,pins=[(0,len(P)-1)])[0] if sg else Rope([(x,y,0) for x,y in P],r=r,pin=(0,len(P)-1))
    back(q,a-1,b+1); q.pin|=set(range(q.marks[a],q.marks[b]+1)); return q
def frames():
    P1=[(190,330),(186,262),(166,226),(136,196),(118,160),(118,122),(134,84),(152,60),(190,46),(228,60),(248,86),(258,118),(260,160),(268,214)]
    q1=relax([smooth(P1,None,6,10)],it=20)[0]
    P2=S[:21]+[(262,160),(272,206)]
    q2=relax([smooth(P2,'UO',15,19)],it=30)[0]
    q=smooth(S,SG,15,19); a=relax([q],it=30)[0]; e=len(S)-1
    n=lambda k:a.marks[k]
    kw=dict(box=BOX,size=SIZE,bg=ground,poles=[T])
    out=[dict(ropes=[(q1,0,len(q1.p)-1,None)],arrow=(q1,len(q1.p)-1)),
      dict(ropes=[(q2,0,len(q2.p)-1,(q2.marks[2],q2.marks[12]))]),
      dict(ropes=[(a,0,n(26),n(19))],arrow=(a,n(26))),
      dict(ropes=[(a,0,n(32),n(26))],arrow=(a,n(32))),
      dict(ropes=[(a,0,n(e),n(32))],arrow=(a,n(e)))]
    g=q.copy(); g.pin=set(range(q.marks[16],q.marks[18]+1))|{0,len(q.p)-1}
    t=relax([g],it=1500)[0]; print('gap',report([a]),report([t]))
    out.append(dict(ropes=[(t,0,len(t.p)-1,None)]))
    return [dict(o,**kw) for o in out]
if __name__=='__main__':
    from concurrent.futures import ThreadPoolExecutor
    F=frames(); ims=list(ThreadPoolExecutor(3).map(lambda f:picture(**f),F))
    B='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'; N=B.replace('-Bold','')
    cap=['Дерево перед тобой. Верёвка обведена\nвокруг него: слева длинная часть\n(к гамаку), справа короткий конец.',
     'На длинной части сделай петельку.\nЧасть, что идёт к дереву, лежит\nсверху длинной.',
     'Правый конец заведи под петельку\nи вытяни через неё вверх, к себе.',
     'Обведи конец под длинной частью,\nсправа налево.',
     'Верни конец в ту же петельку сверху\nвниз. Он уходит к дереву, внутрь\nбольшой петли.',
     'Затяни: одной рукой тяни длинную\nчасть к себе, другой держи конец\nи петлю у дерева.']
    w,h=720,540; g=30; ch=150; s=Image.new('RGB',(3*w+4*g,2*(h+ch)+3*g+70),(247,243,232)); d=ImageDraw.Draw(s)
    d.text((g,22),'Булинь: ты стоишь лицом к дереву, узел перед тобой',font=ImageFont.truetype(B,40),fill=(46,81,57))
    for i,m in enumerate(ims):
        x,y=g+i%3*(w+g),g+70+i//3*(h+ch+g); s.paste(m.resize((w,h),Image.LANCZOS),(x,y))
        d.ellipse([x+14,y+14,x+70,y+70],fill=(46,81,57)); d.text((x+42,y+42),str(i+1),font=ImageFont.truetype(B,34),fill='white',anchor='mm')
        d.multiline_text((x+4,y+h+12),cap[i],font=ImageFont.truetype(N,30),fill=(30,43,35),spacing=8)
        d.text((x+w-14,y+h-14),'ты здесь ↓',font=ImageFont.truetype(N,24),fill=(90,105,80),anchor='rs')
    s.save('sheet.png'); s.resize((s.width*2//3,s.height*2//3)).save('s.png')
