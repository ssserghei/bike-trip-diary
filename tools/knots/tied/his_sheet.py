"""python3 his_sheet.py (after his.py, which writes hist.npy) -> kalmyk_his.png"""
from his import *
from trucker_sheets import label,line,B,N,GR,RED
from concurrent.futures import ThreadPoolExecutor
W,H=676,500; BX=(82,97,324,239.6); FW,FH=1388,1130
w_=lambda x,y,**k:label(x,y,'ходовой',size=13.5,col=RED,**k); s_=lambda x,y,**k:label(x,y,'коренной',size=13.5,**k); b_=lambda x,y,z=13.5,**k:label(x,y,'бантик',size=z,col=RED,**k)
qs=[easy.bld(P,g,kh) for P,g in ((H1,G1),(H2,G2),(H3,G3),(H4,G4))]; g=fbld(F4,GF); g.p=np.load('hist.npy')
D=lambda a,x:dict(ropes=[(a,0,a.marks[kh+2],None),(a,a.marks[kh+2],len(a.p)-1,a.marks[kh+2])],box=BX,size=(W,H),bg=ground,poles=[T],extra=x)
F=[D(qs[0],[w_(88,226,anchor="lm"),s_(256,328,anchor='lm')]),
 D(qs[1],[w_(344,150),s_(256,328,anchor='lm')]),
 D(qs[2],[w_(88,290,anchor="lm"),s_(256,328,anchor='lm')]),
 D(qs[3],[w_(118,272,anchor='mm') if 0 else w_(150,316),s_(256,328,anchor='lm'),b_(378,238)]),
 dict(ropes=[(g,0,g.marks[kf+2],None),(g,g.marks[kf+2],len(g.p)-1,g.marks[kf+2])],box=(40,22,330,268.6),size=(FW,FH),bg=ground,poles=[],extra=[label(128,262,'ходовой',size=9.5,col=RED,anchor='rm'),label(256,262,'коренной',size=9.5,anchor='lm'),label(202,84,'бантик',size=9.5,col=RED) if 0 else label(222,88,'бантик',size=9.5,col=RED),line([(118,150),(104,126)]),line([(274,272),(283,288)]) if 0 else line([(236,258),(246,280)])])]
CAP=['Сделай петельку,\nкоренной снизу','Ходовой накрест,\nповерх коренного','Сверху в петельку\nи под обе верёвки','Бантик: над первой, под\nвторой, над краем петельки']
ims=list(ThreadPoolExecutor(5).map(lambda a:picture(**a),F)); G=36; f=ImageFont.truetype; INK=(30,43,35); TX=130
s=Image.new('RGB',(2*W+3*G-0,120+2*(H+TX)+FH+230),(247,243,232)); d=ImageDraw.Draw(s); d.text((G,26),'Калмыцкий узел',font=f(B,58),fill=GR)
def num(x,y,t): d.ellipse([x+16,y+16,x+86,y+86],fill=GR); d.text((x+51,y+51),t,font=f(B,42),fill='white',anchor='mm')
for i in range(4):
    x,y=G+i%2*(W+G),120+i//2*(H+TX); s.paste(ims[i],(x,y)); num(x,y,str(i+1)); d.multiline_text((x+4,y+H+8),CAP[i],font=f(B,39),fill=INK,spacing=6)
y=120+2*(H+TX)+10; s.paste(ims[4],(G,y)); num(G,y,'✓')
d.text((G+4,y+FH+10),'Тяни за оранжевое: коренной и край большой петли',font=f(B,42),fill=INK)
d.multiline_text((G+4,y+FH+72),'Проверь: подёргай большую петлю, она не должна скользить.\nДёрнешь ходовой, и узел распустится весь.',font=f(N,38),fill=INK,spacing=8)
s.save('kalmyk_his.png'); s.resize((s.width*2//3,s.height*2//3)).save('sp.png')
