"""Siberian hitch "with a pistol", drawn after Serghei's photos 141-147: python3 pist_sheet.py -> pist.png"""
from f4 import *
import trucker_sheets as TS
from trucker_sheets import arc,label,line,e,n,B,N,GR,RED
import os
from concurrent.futures import ThreadPoolExecutor
Q2=S_+TR+W0[:3]+[(190,214),(192,250),(184,276),(168,280),(156,262),(154,228),(150,200),(136,190),(122,204),(118,236),(112,276),(96,314)]
Q3=S_+TR+[(124,122),(140,152),(172,184),(206,214),(240,230),(276,234),(306,226),(316,200),(302,178),(272,172),(240,176),(196,192),(150,230),(112,276),(92,314)]
Q4=F4+[(98,200),(98,228),(90,262),(66,294)]
Q5=F4+[(88,190),(96,208),(140,208),(200,209),(240,211),(330,208),(352,217),(330,227),(240,226),(200,223),(140,223),(100,244),(56,266)]
def hnd(caps): H=Pole((0,0),(1,0),1,SKIN,'hand'); H.caps=caps; return H
def up_hand(ln,ang=0,at=(0,0)):
    """The hand palm up; the caps of hand() turned by ang about its finger tips and moved to at."""
    H=hand(0,0,ln); c,s=math.cos(ang),math.sin(ang); P0=np.array([8,237.]); M_=np.array([[c,-s],[s,c]])
    f=lambda p:tuple(M_@(np.array(p,float)-P0)+np.array(at)); H.caps=[(f(a),f(b),*r_) for a,b,*r_ in H.caps]; return H
def lift(q,x,y,rad,dz):
    i=np.arange(len(q.p)); d=np.hypot(q.p[:,0]-x,(q.p[:,1]-y)*.6); q.p[:,2]+=dz*np.exp(-(d/rad)**2)*(i<q.marks[len(F4)-4]); return q
def q3():
    fs=[[(x,310),(x,136)] for x in (264,286)]
    q=flat([Q3]+fs,'OO OU UU OO UU OU OU',r=r,colors=[ORANGE,SKIN,SKIN],pins=[(0,len(Q3)-1),(),()],h=2.1)[0]
    k=len(S_); back(q,k-1,k+5); q.pin|=set(range(q.marks[k],q.marks[k+4]+1)); F=[]
    for x in (264,286): f=Rope([(x,310,0),(x,200,0),(x,136,0)],r=10); f.pin=set(range(len(f.p))); F.append(f)
    return relax([q]+F,it=40)[0]
def core(it=(5000,10000)):
    """The finished knot (the one checked by cand.sig) without the tree, pulled tight: the long part and the rope that goes on inside it."""
    A=[(240,330),(240,240),(241,190),(242,120)]; B=[(196,120),(194,200),(194,240)]+P4[len(BASE):]
    q=flat([A,B],'OOUO OUOO UU OOUU OUU UUO',r=r,colors=[ORANGE,ORANGE],pins=[(0,3),(0,len(B)-1)]); m=q[1].marks; ft=m[len(B)-7]; L=len(q[1].p)-1; g=relax(q,it=40)
    e=[g[0].p[-1].copy(),g[1].p[0].copy(),g[1].p[ft].copy(),g[1].p[-1].copy()]; T_=[np.array(v,float) for v in ((243,150,0),(228,150,0),(310,214,0),(70,226,0))]
    for s in range(1,121):
        v=s/120; P=[x*(1-v)+y*v for x,y in zip(e,T_)]; g[0].p[-1]=P[0]; g[1].p[0]=P[1]; g[1].p[ft]=P[2]; g[1].p[-1]=P[3]; g[1].pin={0,ft,L}; g=relax(g,it=25)
    g[1].pin={0,L}
    for R0 in (1,3,5): g=relax(g,poles=[peg((304-R0,214),R0)],it=40)
    o=[]
    for n_ in it: g=relax(g,poles=[peg((299,214),5)],it=n_); print('core',round(report(g),3)); o.append(g)
    return o
def tied(g,dy,path,z=None):
    """The tight knot moved by dy along the long part and joined round the tree."""
    v=np.array([0,dy,0.]); a=g[0].p+v; a=a[a[:,1]<330][:-1]; b=g[1].p[3:]+v; a[0]=[a[0][0],335,0]
    P=[tuple(p) for p in a[::6]]+[(x,y,0) for x,y in path]+[tuple(p) for p in b[::4]]+[tuple(b[-1])]
    q=Rope(P,r=r); i=len(a[::6]); m=q.marks; j=[n_ for n_,p in enumerate(path) if p in TR]; w=np.arange(len(q.p)); u=np.clip((w-m[i+j[0]-1])/(m[i+j[-1]+1]-m[i+j[0]-1]),0,1); q.p[:,2]-=50*np.sin(u*math.pi)
    q.pin=set(range(0,m[i]+1))|{m[i+n_] for n_ in j}|set(range(m[i+len(path)],len(q.p))); return relax([q],it=60)[0]
DOWN=[((470,292),(330,250),27,30,16),((322,246),(262,232),34,29,14),((250,214),(170,206),12.5,12,24),((170,206),(86,212),12,10,24),((250,230),(170,226),13,12,25),((170,226),(80,227),12,10.2,25),((300,268),(210,270),17,14,20),((210,270),(104,250),14,11,24)]
def frames():
    a1=build([*S_,*TR,*W0,(190,280),(178,306),(160,324)],'OO OO UU UU',104); a2=build(Q2,'OO OOUUOO UUOU UUOU',104); a3=q3()
    a4=lift(build(Q4,'OUUO OUUU OOO OO UUU'),143,228,40,34); a5=build(Q5,'OUUUUO OUUUUUUU OOO OO OUU O UUU UOOOO OOOOU')
    if os.path.exists('core.npy'): g=[[Rope([(0,0,0),(1,1,1),(2,2,2)],r=r) for _ in 'ab'] for _ in 'ab']; Z=np.load('core.npy',allow_pickle=True); [setattr(g[i][j],'p',np.array(Z[i][j],float)) for i in (0,1) for j in (0,1)]
    else:
        g=core(); Z=np.empty((2,2),object)
        for i in (0,1):
            for j in (0,1): Z[i,j]=g[i][j].p.tolist()
        np.save('core.npy',Z,allow_pickle=True)
    t6=tied(g[0],38,[(246,165),(254,135)]+TR+[(118,122),(128,148),(166,174),(210,189)]); t7=tied(g[1],0,TR+[(134,108),(150,128),(188,143),(218,152)])
    print([round(report([x]),3) for x in (a1,a2,a3,a4,a5,t6,t7)]); F=lambda a,new=None,h=(),x=(),**k:dict(dict(ropes=[(a,0,e(a),new)],box=BOX,size=SIZE,bg=ground,poles=[T,*h],extra=x),**k); m=len(F4)
    return [F(a1,None,[hand(104,0,116)],[label(118,190,'ходовой',anchor='rm'),label(262,150,'коренной',anchor='lm')]),
      F(a2,(n(a2,15),e(a2)),[hand(104,0,116)],[label(98,196,'ходовой',anchor='rm'),label(262,150,'коренной',anchor='lm')]),
      F(a3,None,[up_hand(112,math.pi/2,(264,140))],[arc(275,240,124,212,258),label(78,258,'ходовой',anchor='rm'),label(262,112,'коренной',anchor='lm')]),
      F(a4,(n(a4,m-2),e(a4)),[hnd(DOWN)],[label(60,250,'ходовой',col=RED,anchor='mm'),label(262,112,'коренной',anchor='lm')]),
      F(a5,(n(a5,m),n(a5,m+12)),(),[line([(356,217),(388,217)]),label(330,250,'бантик',col=RED),label(50,240,'ходовой'),label(262,112,'коренной',anchor='lm')]),
      F(t6,None,(),[line([(312,250),(346,250)]),line([(112,280),(76,280)]),label(330,274,'тяни',col=RED),label(120,280,'тяни',col=RED,anchor='lm'),label(262,150,'коренной',anchor='lm')]),
      F(t7,None,(),[line([(262,284),(262,206)][::-1]),label(272,270,'тяни коренной',col=RED,anchor='lm'),label(316,192,'длинный\nбантик',anchor='lm',size=10),label(94,196,'длинный\nходовой',size=10,anchor='rs')])]
CAP=[('1','Сделай пистолетик','Правая ладонь вверх, два пальца\nпрямо. Коренной лежит на ладони,\nходовой на пальцах.'),
 ('2','Обмотай ствол','Ходовым сделай один оборот вокруг\nдвух пальцев: под ними и снова\nсверху, ближе к кончикам.'),
 ('3','Подними ствол','Поверни кисть: пальцы проходят\nпод коренным и смотрят на дерево.\nПетля остаётся на пальцах.'),
 ('4','Накрой и хватай','Переверни ладонь вниз, поверх\nкоренного. Большим и двумя пальцами\nвозьми ходовой.'),
 ('5','Вытяни бантик','Вынимай руку из петли вместе с\nходовым. Вышел бантик, а сам кончик\nостался снаружи.'),
 ('6','Затяни узел','Потяни за бантик и за ходовой, чтобы\nузел собрался. Бантик оставь длинным,\nкончик не втягивай.'),
 ('✓','Подтяни к дереву','Тяни коренной: узел едет по нему\nи садится вплотную к дереву.\nРазвязать: дёрни ходовой.')]
INFO=[('Удавка: затягивается сама','Плюс: вяжется и затягивается одной\nрукой, развязывается рывком.'),
 ('Оставь концы подлиннее','При затяжке узел проворачивается\nвокруг себя. Если бантик и ходовой\nкороткие, он может развязаться.'),
 ('Вяжи близко к опоре','Чем дольше узел едет по верёвке, тем\nбольше риск, что он развяжется.\nНе для веса человека.')]
def sheet():
    ims=list(ThreadPoolExecutor(4).map(lambda f:picture(**f),frames())); w,h=720,540; g=30; ch=200; f=ImageFont.truetype
    s=Image.new('RGB',(2*w+3*g,4*(h+ch)+5*g+120),(247,243,232)); d=ImageDraw.Draw(s)
    d.text((g,22),'Сибирский узел',font=f(B,40),fill=GR); d.text((g,80),'Он же эвенкийский. Вяжется «пистолетиком», правой рукой',font=f(N,32),fill=(30,43,35))
    for i,(m,(num,t,c)) in enumerate(zip(ims,CAP)):
        x,y=g+i%2*(w+g),g+120+i//2*(h+ch+g); s.paste(m.resize((w,h),Image.LANCZOS),(x,y))
        d.ellipse([x+14,y+14,x+70,y+70],fill=GR); d.text((x+42,y+42),num,font=f(B,34),fill='white',anchor='mm')
        d.text((x+4,y+h+12),t,font=f(B,36),fill=GR); d.multiline_text((x+4,y+h+62),c,font=f(N,30),fill=(30,43,35),spacing=8)
        if i not in (0,1,2,3): d.text((x+w-14,y+h-14),'ты здесь ↓',font=f(N,24),fill=(90,105,80),anchor='rs')
    x,y=g+w+g,g+120+3*(h+ch+g); d.rounded_rectangle([x,y,x+w,y+h+ch-20],radius=24,fill=(255,250,240),outline=GR,width=3); yy=y+34
    for t,c in INFO: d.text((x+30,yy),t,font=f(B,34),fill=RED if t[0]!='У' else GR); d.multiline_text((x+30,yy+52),c,font=f(N,31),fill=(30,43,35),spacing=9); yy+=52+42*(c.count('\n')+1)+34
    s.save('pist.png'); s.resize((s.width*2//3,s.height*2//3)).save('sp.png')
if __name__=='__main__': sheet()
