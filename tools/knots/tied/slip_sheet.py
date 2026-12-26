"""Sheet for Serghei: python3 slip_sheet.py -> bantik.png"""
from key import *
from slipdone import doubled
from slip_step import folded
B='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'; N=B.replace('-Bold',''); GR=(46,81,57); RED=NEW
def label(x,y,t,col=GR,anchor='mm',size=11):
    return lambda d,XY,f:d.text(XY((x,y)),t,font=ImageFont.truetype(B,int(size*f)),fill=col,anchor=anchor,stroke_width=int(1.6*f),stroke_fill='white')
def head(d,XY,f,tip,ang,s=9,col=RED):
    P=[(tip[0]+s*math.cos(ang+a)*k,tip[1]+s*math.sin(ang+a)*k) for a,k in ((0,1),(2.35,1),(-2.35,1))]
    d.polygon([XY(p) for p in P],fill=col,outline='white',width=int(.8*f))
def line(pts,col=RED,w=4.2,s=10):
    def go(d,XY,f):
        p=[XY(q) for q in pts]
        for c,ww in (('white',w+2),(col,w)): d.line(p,fill=c,width=int(ww*f),joint='curve')
        (x0,y0),(x1,y1)=pts[-2:]; head(d,XY,f,(x1,y1),math.atan2(y1-y0,x1-x0),s,col)
    return go
def arc(cx,cy,r,a,b): return line([(cx+r*math.cos(t),cy+r*math.sin(t)) for t in np.linspace(math.radians(a),math.radians(b),40)],w=3.4,s=8)
def key(cx,cy):
    def go(d,XY,f):
        R=lambda x0,y0,x1,y1,c:d.rounded_rectangle([*XY((cx+x0,cy+y0)),*XY((cx+x1,cy+y1))],radius=int(2*f),fill=c)
        c=(70,84,96); d.ellipse([*XY((cx-9,cy-19)),*XY((cx+9,cy-1))],fill=c); d.ellipse([*XY((cx-4,cy-15)),*XY((cx+4,cy-7))],fill=(222,229,196))
        R(-2.5,-3,2.5,20,c); R(0,8,7,12,c); R(0,15,6,19,c)
    return go
def frames():
    m=len(BIGHT)
    P1=[(150,330),(146,262),(160,196),(196,146),(246,128),(296,134),(330,172),(322,220),(284,236),(256,212),(250,160)]+TREE+HANG
    q=smooth(P1,'OU',12,16); one=relax([q],it=30)[0]
    PL=[(130,330),(158,296),(196,272),(236,246),(250,214),(238,186),(214,168),(212,146),(238,132)]+BIGHT[15:]+TREE+HANG
    k=len(PL)-len(TREE+HANG); ql=smooth(PL,'UUOOOU',k+1,k+5); lay=relax([ql],it=30)[0]
    q3,two=loose(P3,SG3); q4,three=loose(P4,SG4)
    def pull(q,a,b,it):
        h=q.copy(); h.pin={0,len(h.p)-1}|set(range(h.marks[a],h.marks[b]+1)); return relax([h],it=it)[0]
    four=pull(q4,m+2,m+4,150); bad=pull(q4,m+2,m+4,1500)
    three,nf,four4=folded(); _,done,dn,_=doubled(3000,peg=True); _,loose_,ln,_=doubled(120)
    four=four4
    print('gaps',*[round(report([t]),3) for t in (one,lay,two,three,four,done,loose_)])
    e=lambda t:len(t.p)-1
    n=lambda t,k:t.marks[k]
    F=[dict(ropes=[(one,0,e(one),(n(one,3),n(one,10)))],extra=[key(288,184),arc(288,184,30,-150,60),label(100,232,'ходовой'),label(162,262,'коренной',anchor='lm')]),
       dict(ropes=[(lay,0,e(lay),(n(lay,0),n(lay,8)))],extra=[label(100,232,'ходовой'),label(118,276,'коренной'),label(306,150,'петелька\nсверху',anchor='lm')]),
       dict(ropes=[(two,0,e(two),(n(two,5),n(two,13)))],extra=[line([(296,222),(362,222)]),label(100,232,'ходовой'),label(118,276,'коренной')]),
       dict(ropes=[(three,0,e(three),(nf,e(three)))],extra=[label(398,184,'бантик'),label(84,248,'ходовой'),label(108,282,'коренной')]),
       dict(ropes=[(four,0,e(four),None)],extra=[label(388,180,'держи бантик',size=10),line([(172,262),(132,300)],w=6,s=13),label(162,292,'тяни на себя',col=RED,anchor='lm')]),
       dict(ropes=[(done,0,e(done),(dn,e(done)))],extra=[label(248,130,'← бантик\nвнутри петли',anchor='lm',size=8.6),label(92,212,'ходовой',size=8.6)],box=(52,50,292,219)),
       dict(ropes=[(loose_,0,e(loose_),(ln,e(loose_)))],extra=[line([(60,206),(8,206)],w=6,s=13),label(56,226,'дёрни',col=RED),label(276,150,'сначала\nослабь',anchor='lm')])]
    return [{**dict(box=(BOX[0]+(44 if i in (3,4) else 0),)+BOX[1:],size=SIZE,bg=ground,poles=[T]),**f} for i,f in enumerate(F)]
if __name__=='__main__':
    from concurrent.futures import ThreadPoolExecutor
    ims=list(ThreadPoolExecutor(4).map(lambda f:picture(**f),frames()))
    cap=[('1','Заведи машину','Поверни коренной конец, как ключ\nзажигания: вышла петелька.\nКоренной лежит сверху.'),
     ('2','Накрой коренной','Положи петельку на коренной конец.\nОн проходит под ней и виден\nвнутри петельки.'),
     ('3','Поздоровайся','Той же рукой сквозь петельку возьми\nкоренной и вытяни его к себе.\nПоявилась новая петля.'),
     ('4','Нитка вдвое в иголку','Сложи ходовой пополам и продень\nслева: поверх петельки и вниз в новую\nпетлю. Вытяни бантик с ладонь.'),
     ('5','Дёрни на себя','Держи бантик, чтобы его не втянуло,\nи тяни коренной. Петельку заранее\nне затягивай.'),
     ('✓','Щёлк, и готов','Узел сел плотно, бантик торчит внутрь\nпетли с ладонь. Вышел короткий?\nВытяни, иначе проскочит.'),
     ('↺','Как развязать','Сними нагрузку, расшатай и ослабь\nбантик, потом дёрни за ходовой:\nбантик выскользнет.')]
    w,h=720,540; g=30; ch=200; s=Image.new('RGB',(2*w+3*g,4*(h+ch)+5*g+120),(247,243,232)); d=ImageDraw.Draw(s); f=ImageFont.truetype
    d.text((g,22),'Булинь с бантиком: дерево перед тобой',font=f(B,40),fill=GR)
    d.text((g,80),'Шаги 1–3 те же, что у обычного булиня. Отличие в шаге 4',font=f(N,32),fill=(30,43,35))
    for i,(m,(num,t,c)) in enumerate(zip(ims,cap)):
        x,y=g+i%2*(w+g),g+120+i//2*(h+ch+g); s.paste(m.resize((w,h),Image.LANCZOS),(x,y)); col=(178,48,38) if num=='↺' else GR
        d.ellipse([x+14,y+14,x+70,y+70],fill=col); d.text((x+42,y+42),num,font=f(B,34),fill='white',anchor='mm')
        d.text((x+4,y+h+12),t,font=f(B,36),fill=col); d.multiline_text((x+4,y+h+62),c,font=f(N,30),fill=(30,43,35),spacing=8)
        d.text((x+w-14,y+h-14),'ты здесь ↓',font=f(N,24),fill=(90,105,80),anchor='rs')
    x,y=g+w+g,g+120+3*(h+ch+g); d.rounded_rectangle([x,y,x+w,y+h],radius=24,fill=(255,250,240),outline=(178,48,38),width=3)
    yy=y+34
    for t,c in (('Когда пригодится','Привязать так, чтобы потом быстро\nотвязать: оттяжку тента, лодку.'),
                ('Осторожно','Мягкая тянущаяся верёвка под\nнагрузкой зажимает бантик намертво.\nСлучайный рывок за ходовой может\nраспустить узел. Гамак не вешай.')):
        d.text((x+34,yy),t,font=f(B,36),fill=GR); d.multiline_text((x+34,yy+54),c,font=f(N,32),fill=(30,43,35),spacing=10); yy+=54+44*c.count('\n')+94
    s.save('bantik.png'); s.resize((s.width*2//3,s.height*2//3)).save('s.png')
