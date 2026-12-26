"""Two sheets of the trucker's hitch: python3 trucker_sheets.py -> traker_a.png (facing the tree), traker_b.png (pull towards yourself)."""
from truck2 import *
from concurrent.futures import ThreadPoolExecutor
B_='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'; B=B_; N=B.replace('-Bold',''); GR=(46,81,57); RED=NEW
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

e=lambda t:len(t.p)-1
n=lambda t,j:t.marks[j]
def f_a(D):
    P1=[(150,330),(146,262),(160,196),(196,146),(246,128),(296,134),(330,172),(322,220),(284,236),(256,212),(250,160)]+TREE+HG
    one=relax([smooth(P1,'OU',12,16)],it=30)[0]; two,_=flat1(H2,'UOOOUU'); th=D['a0']; a5=D['a5']; (w,w1,_),(h,_,h2),(d,d1,_)=D['A']; Z=(48,62,272,230); Z=(48,56,288,236)
    print('A',*[round(report([t]),3) for t in (one,two,th,a5,w,h,d)])
    return [dict(ropes=[(one,0,e(one),(n(one,3),n(one,10)))],extra=[key(288,184),arc(288,184,30,-150,60),label(80,222,'ходовой'),label(162,262,'коренной',anchor='lm')]),
      dict(ropes=[(two,0,e(two),(n(two,4),n(two,13)))],extra=[key(330,184),arc(330,184,30,-150,60),label(80,222,'ходовой'),label(130,296,'коренной'),label(300,254,'ещё раз',anchor='lm',col=RED)]),
      dict(ropes=[(th,0,e(th),(n(th,14),n(th,23)))],extra=[line([(326,190),(380,190)]),label(80,222,'ходовой'),label(130,296,'коренной'),label(268,112,'от дерева',anchor='lm')]),
      dict(ropes=[(a5,0,e(a5),None)],box=Z,extra=[label(94,226,'ходовой',size=8),label(168,212,'ушко',size=8),label(236,184,'узел тугой',anchor='lm',size=7.4,col=RED)]),
      dict(ropes=[(w,0,e(w),(w1,e(w)))],box=Z,extra=[label(82,222,'тяни',col=RED,size=8),label(170,212,'ушко',size=8)]),
      dict(ropes=[(h,0,e(h),(h2,e(h)))],box=Z,extra=[label(78,136,'штык',col=RED,size=8),label(150,218,'два витка',size=8)]),
      dict(ropes=[(d,0,e(d),(d1,e(d)))],box=(58,72,250,216),extra=[label(84,162,'ходовой',size=7),label(172,204,'коренной',anchor='rm',size=7),label(204,164,'плотно',anchor='lm',size=6.6,col=RED)])]
def f_b(D):
    one,_=flatB(B1,'UO'); two,_=flatB(B2,'UOOOUU'); th=D['b0']; t=D['t']; (w,w1,_),(h,_,h2),(d,d1,_)=D['B']; X=[label(262,8,'коренной',anchor='lm'),label(200,240,'опора',size=9)]; HD=label(134,84,'ходовой',anchor='rm')
    print('B',*[round(report([q]),3) for q in (one,two,th,t,w,h,d)])
    return [dict(ropes=[(one,0,e(one),(n(one,2),n(one,11)))],extra=X+[HD,key(286,74),arc(286,74,24,-150,60)]),
      dict(ropes=[(two,0,e(two),(n(two,4),n(two,14)))],extra=X+[HD,key(340,90),arc(340,90,28,-150,60),label(340,140,'ещё раз',col=RED)]),
      dict(ropes=[(th,0,e(th),(n(th,16),n(th,28)))],box=(6,-2,428,306),extra=X+[HD,line([(338,118),(382,120)])]),
      dict(ropes=[(t,0,e(t),None)],extra=X+[HD,line([(354,118),(388,120)]),label(290,146,'ушко'),label(280,62,'узел тугой',anchor='lm',col=RED)],box=(6,-2,428,306)),
      dict(ropes=[(w,0,e(w),(w1,e(w)))],extra=X+[line([(94,238),(72,270)],w=6,s=13),label(82,288,'тяни на себя',col=RED),label(140,118,'ушко',anchor='rm')]),
      dict(ropes=[(h,0,e(h),(h2,e(h)))],extra=X+[label(118,178,'штык',col=RED),label(138,130,'два витка',anchor='rm')]),
      dict(ropes=[(d,0,e(d),(d1,e(d)))],box=(82,26,306,194),extra=[label(262,40,'коренной',anchor='lm',size=8),label(108,170,'ходовой',size=8),label(262,120,'всё сидит\nплотно',anchor='lm',size=8,col=RED)])]
CAP=dict(a=[('1','Заведи машину','Ходовой обведён вокруг дерева.\nПоверни коренной, как ключ:\nвышла петелька.'),
 ('2','Доверни ключ','Поверни ещё раз: петелька\nперекрутится. Накрой ею верёвку,\nчто идёт к дереву.'),
 ('3','Поздоровайся','Рука в петельку, бери верёвку\nот дерева, а не коренной.\nВытяни ушко.'),
 ('4','Сначала затяни узел','Тяни за ушко и за коренной, пока узел\nне сядет туго. Иначе ослабнет\nпод натяжкой.'),
 ('5','Два витка','Ходовой в ушко снизу и натяни.\nЕщё виток через ушко: он помогает\nудержать натяжение.'),
 ('6','Один штык','Между ушком и деревом обведи\nходовой вокруг его же верёвки\nи продень под него самого.'),
 ('✓','Затяни и готово','Сдвинь штык вплотную к виткам и\nзатяни. Развязать: распусти штык,\nсними витки и дёрни ушко.')])
CAP['b']=[('1','Заведи машину','Ходовой обведён вокруг опоры,\nона рядом с тобой. Поверни коренной,\nкак ключ: вышла петелька.'),
 ('2','Доверни ключ','Поверни ещё раз: петелька\nперекрутится. Накрой ею верёвку,\nчто идёт к опоре.'),
 ('3','Поздоровайся','Рука в петельку, бери верёвку\nот опоры, а не коренной.\nВытяни ушко.'),
 ('4','Сначала затяни узел','Тяни за ушко и за коренной, пока узел\nне сядет туго. Иначе ослабнет\nпод натяжкой.'),
 ('5','Два витка, тяни на себя','Поверни ушко к ходовому. Продень\nснизу, тяни на себя и сделай\nещё виток через ушко.'),
 CAP['a'][5][:2]+('Между ушком и опорой обведи\nходовой вокруг его же верёвки\nи продень под него самого.',),CAP['a'][6]]
def box_(where): return [('Когда пригодится',{'a':'Натянуть верёвку для тента, белья,\nгамака. Опора перед тобой.','b':'Когда удобнее тянуть на себя: опора\nрядом с тобой. Груз, тент, гамак.'}[where]),
 ('Работает как блок','Тянуть легче, но верёвки выбираешь\nбольше. Оставь длинный ходовой,\nа ушко вяжи подальше от '+{'a':'дерева','b':'опоры'}[where]+':\nпри натяжке оно едет туда.'),
 ('Если вешаешь гамак','Не перетягивай: ремень или верёвка\nидёт к дереву примерно под 30°\nк горизонту. Сначала проверь весом\nневысоко над землёй.')]
def sheet(w_,title,sub,F):
    ims=list(ThreadPoolExecutor(4).map(lambda f:picture(**f),F)); w,h=720,540; g=30; ch=200; f=ImageFont.truetype
    s=Image.new('RGB',(2*w+3*g,4*(h+ch)+5*g+120),(247,243,232)); d=ImageDraw.Draw(s)
    d.text((g,22),title,font=f(B,40),fill=GR); d.text((g,80),sub,font=f(N,32),fill=(30,43,35))
    for i,(m,(num,t,c)) in enumerate(zip(ims,CAP[w_])):
        x,y=g+i%2*(w+g),g+120+i//2*(h+ch+g); s.paste(m.resize((w,h),Image.LANCZOS),(x,y))
        d.ellipse([x+14,y+14,x+70,y+70],fill=GR); d.text((x+42,y+42),num,font=f(B,34),fill='white',anchor='mm')
        d.text((x+4,y+h+12),t,font=f(B,36),fill=GR); d.multiline_text((x+4,y+h+62),c,font=f(N,30),fill=(30,43,35),spacing=8); d.text((x+w-14,y+h-14),'ты здесь ↓',font=f(N,24),fill=(90,105,80),anchor='rs')
    x,y=g+w+g,g+120+3*(h+ch+g); d.rounded_rectangle([x,y,x+w,y+h+ch-20],radius=24,fill=(255,250,240),outline=GR,width=3); yy=y+30
    for t,c in box_(w_): d.text((x+30,yy),t,font=f(B,36),fill=GR); d.multiline_text((x+30,yy+52),c,font=f(N,31),fill=(30,43,35),spacing=9); yy+=52+42*(c.count('\n')+1)+28
    s.save(f'traker_{w_}.png'); s.resize((s.width*2//3,s.height*2//3)).save(f's{w_}.png')
if __name__=='__main__':
    D=build(); std=lambda F,bg,p:[{**dict(box=BOX,size=SIZE,bg=bg,poles=p),**q} for q in F]
    sheet('a','Тракер хич: дерево перед тобой','Натягивает верёвку сильнее, чем просто руками',std(f_a(D),ground,[T]))
    sheet('b','Тракер хич: тянешь на себя','Опора рядом с тобой, показана сверху. Коренной уходит от тебя',std(f_b(D),top,[]))
