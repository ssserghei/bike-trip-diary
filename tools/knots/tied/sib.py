"""Siberian (Evenk) hitch on two fingers ("pistol"). The long part is on the right, the free end on the left, the tree in front.
Over/under after animatedknots.com: over the hand, round the tree, back across the hand; under the hand, over both ropes, back under both; a bight through the loop."""
from truck2 import *
from check import jones
SKIN=(232,178,140); FY=(226,247)
S_=[(236,330),(238,290),(240,240),(242,195),(246,160),(254,128)]
TR=[(256,112),(248,86),(228,60),(190,46),(152,60),(134,84)]
W0=[(124,122),(150,140),(182,165),(192,200),(194,240)]
U1=[(190,272),(166,284),(142,268),(138,236),(142,208)]
WR=[(160,194),(194,192),(244,188),(276,180),(276,162),(246,152),(194,152),(140,160),(104,176)]
def fingers(tip,ys=FY,r1=9.5):
    out=[]
    for y,dx in zip(ys,(0,5)):
        q=Rope([(430,y+4,0),(340,y+1,0),(260,y,0),(tip+dx,y,0)],color=SKIN,r=r1); q.pin=set(range(len(q.p))); q.plain=1; out.append(q)
    return out
def hand(tip,pinch=0,ln=196):
    """The right hand, palm up: index and middle finger straight, thumb up, the other two bent."""
    x=tip+8; p=pinch; b=x+ln; i,m=FY[0]-p,FY[1]+p; H=Pole((0,0),(1,0),1,SKIN,'hand')
    H.caps=[((b+190,268),(b+70,256),26,28,-32),((b+58,252),(b+18,246),35,33,-34),((b+8,i+2*(p>0)+1),(x,i),12.4,10.4,0),((b+8,m+1),(x-5,m),12.8,10.6,0),
      ((b+8,268),(b-26,270),11,10.5,0),((b-26,270),(b+4,263),10.5,9,9),((b+12,285),(b-14,286),10,9.5,-2),((b-14,286),(b+10,279),9.5,8,7),((b+44,226),(b+6,198),14,11.5,-4),((b+6,198),(b-6,166),11.5,9.5,0)]
    return H
def build(P,sg,tip=None,fs=None,it=40):
    """sg: signs of the rope itself, then of the two fingers from the wrist to the tips."""
    k=len(S_); F=fingers(tip) if tip else []
    L=[P]+[[(430,y),(tip-3,y)] for y in FY] if tip else [P]
    q=flat(L,sg,r=r,colors=[ORANGE,SKIN,SKIN],pins=[(0,len(P)-1)]+[()]*(len(L)-1),h=2.1 if tip else 1.25)[0]
    back(q,k-1,k+5); q.pin|=set(range(q.marks[k],q.marks[k+4]+1)); return relax([q]+F,it=it)[0]
BASE=S_+TR+W0
P1=S_+TR+W0+[(192,280),(186,316)]
P2=BASE+U1+[(140,178),(130,150)]
P3=BASE+U1+WR+[(84,206),(72,252)]
P4=BASE+U1+WR+[(92,200),(108,226),(140,229),(194,229),(240,229),(300,226),(322,236),(300,246),(240,244),(194,244),(140,246),(100,254),(56,268)]
SG1='OO OO UU UU'; SG2='OO OO UU UUO UUO'
SG3='OOUO OUOO UU OOUU UUO UUO'
SG4='OOUO OUOO UU OOUU OUU UUO'
def simple(P): # the end pulled through whole, for the comparison
    return P
P35=BASE+U1+WR+[(112,192),(124,214),(124,238),(118,262),(92,292)]
SG35='OOUO OUOO UU OOUU OU UUUO UUOU'
S5,T5=len(S_),len(TR)
def tight(it,hold=None,tipx=(270,226,0)):
    a=build(P4,SG4); m=a.marks; g=a.copy(); L=len(g.p)-1; ft=m[len(P4)-7]; tree=set(range(m[S5],m[S5+4]+1)); e=g.p[ft].copy(); w=m[S5+T5+1]
    for s in range(1,41):
        v=s/40; g.p[ft]=e*(1-v)+np.array(tipx)*v; g.pin={0,L,ft}|tree
        if hold: g.pin|={w}
        g=relax([g],it=25)[0]
    g=relax([g],it=it)[0]; print('tight',it,round(report([g]),3)); return g
if __name__=='__main__':
    A=[build(P1,SG1,104),build(P2,SG2,104),build(P3,SG3,104),build(P35,SG35,104),build(P4,SG4),tight(400,1),tight(3500)]
    print([round(report([a]),3) for a in A]); hs=[hand(104)]*4+[hand(292,13)]+[None]*2
    ims=[picture([(a,0,len(a.p)-1,None)],box=BOX,size=(640,480),bg=ground,poles=[T]+([h] if h else [])) for a,h in zip(A,hs)]; s=Image.new('RGB',(1920,1440))
    for i,m in enumerate(ims): s.paste(m,(i%3*640,i//3*480))
    s.save('k.png')
