"""python3 easy.py -> easy.png: the Kalmyk loop, four pictures, the free end red (kgood.npy from kstep2.py)."""
from kstep2 import *
from trucker_sheets import label,line,e,n,B,N,GR,RED
from concurrent.futures import ThreadPoolExecutor
N1=[(272,345),(266,318),(258,292),(262,240),(274,190),(296,150),(330,138),(362,162),(374,214),(362,268),(326,304),(282,304),(248,280),(228,240),(222,195),(232,155),(250,122)]
k1=len(N1); G1=N1+TREE_+[(120,112),(118,138),(140,160)]
A1=N1+TREE_+[(114,120),(98,170),(92,222)]
IN=[(160,146),(200,152),(236,156),(276,160),(316,164),(334,178),(322,194),(280,200),(236,208)]
G1=N1+TREE_+[(120,108),(130,132)]
A2=G1+IN+[(196,220),(160,238),(122,262)]
BT=[(204,216),(188,230),(198,244),(226,246),(262,243),(320,238),(376,232),(394,240),(380,250),(320,254),(256,259),(236,261),(190,270),(150,282),(108,294)]
A3=G1+IN+BT
Z=(62,58,338,253.5)
def frames():
    a1,a2,a3=bld(A1,'UO',k1),bld(A2,'UOUOUU OOUO',k1),bld(A3,'UOOOUUUOOOUU OOUO UUO OUU',k1); g=bld(K4,SG4_,kk); m=g.marks; g.p=np.load('ktight.npy'); T2=T.__class__((T.a[0],T.a[1]-35),(T.b[0],T.b[1]-35),T.rad,T.color,T.kind)
    print([round(report([x]),3) for x in (a1,a2,a3,g)])
    D=lambda a,c,x,box=Z,T=T:dict(ropes=[(a,0,e(a),(c,e(a)))],box=box,size=(1120,792),bg=ground,poles=[T],extra=x); S_=lambda x,y,**k_:label(x,y,'коренной',size=9.5,**k_); W_=lambda x,y,**k_:label(x,y,'ходовой',size=9.5,col=RED,**k_)
    return [D(a1,n(a1,k1+2),[W_(108,222,anchor='lm'),S_(248,300,anchor='rm')]),
      D(a2,n(a2,k1+2),[line([(304,186),(304,187)]) if 0 else label(-50,-50,'x'),W_(126,262,anchor='rm') if 0 else W_(92,240),S_(248,302,anchor='rm')]),
      D(a3,n(a3,k1+2),[line([(352,276),(392,276)]) if 0 else label(366,214,'бантик',size=9.5,col=RED,anchor='lm') if 0 else label(352,222,'бантик',size=9.5,col=RED),W_(92,272),S_(258,303,anchor='rm') if 0 else S_(250,303,anchor='rm')]),
      D(g,m[kk+2],[W_(146,206),label(251,232,'коренной',size=9.5,anchor='lm'),label(298,118,'бантик',size=9.5,col=RED),line([(261,122),(261,101)])],(94,66,246,174),T2)]
CAP=[('1','Сделай петельку, коренной снизу'),('2','Опусти ходовой в петельку сверху'),('3','Обведи верёвку к дереву и вернись бантиком'),('✓','Тяни коренной и правую сторону петли')]
def sheet():
    ims=list(ThreadPoolExecutor(4).map(lambda a:picture(**a),frames())); w,h=1120,792; g=36; ch=92; f=ImageFont.truetype
    s=Image.new('RGB',(w+2*g,120+4*(h+ch)+130),(247,243,232)); d=ImageDraw.Draw(s); d.text((g,28),'Калмыцкий узел',font=f(B,54),fill=GR); y=120
    for m,(num,t) in zip(ims,CAP):
        s.paste(m,(g,y)); d.ellipse([g+18,y+18,g+92,y+92],fill=GR); d.text((g+55,y+55),num,font=f(B,44),fill='white',anchor='mm'); d.text((g+4,y+h+10),t,font=f(B,40),fill=(30,43,35)); y+=h+ch
    d.text((g+4,y+8),'Проверь: подёргай большую петлю,\nона не должна скользить.',font=f(N,42),fill=(30,43,35),spacing=8); s.save('easy.png'); s.resize((s.width//2,s.height//2)).save('sp.png')
if __name__=='__main__': sheet()
