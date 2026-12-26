"""Trucker's hitch the way Serghei ties it (photos 132-140): slipped figure-eight loop, two turns through the eye, a half hitch."""
from key import *
TR2=[(256,112),(248,86),(228,60),(190,46),(152,60),(134,84)]
HG=[(120,122),(104,166),(98,206)]
H2=[(132,330),(172,292),(212,259),(240,237),(270,212),(288,176),(280,146),(254,134),(222,146),(202,184),(202,226),(212,262),(228,277),(245,262),(242,238),(244,204),(248,164)]
H3=[(132,330),(172,292),(212,259),(240,237),(270,216),(290,186),(284,148),(254,134),(222,146),(202,184),(202,226),(212,262),(228,277),(245,262),(243,238),(262,220),(296,216),(338,222),(368,204),(366,176),(336,162),(296,166),(262,168),(250,152)]
def flat1(P,sg,it=30):
    k=len(P)+1; q=smooth(P+TR2+HG,sg,k,k+4); return relax([q],it=it)[0],k
def hold(q,k): return set(range(q.marks[k+1],q.marks[k+3]+1))
def peg(c,R0):
    p=Pole((0,0),(1,0),R0); p.a,p.b,p.d=np.array([c[0],c[1],-90.]),np.array([c[0],c[1],90.]),np.array([0,0,1.]); return p
EYE=(158,196)
def tight(it=7000):
    """The eye is swung to the left in front of the rope, hung on a peg, and the knot pulled tight."""
    a,k=flat1(H3,'UOUUOOUOOU'); tip=a.marks[18]; g=a.copy(); L=len(g.p)-1; e0=g.p[0].copy(); et=g.p[tip].copy(); w9=9
    path=[et,(350,250,60),(270,275,75),(190,262,60),(160,215,30),(EYE[0]-14,EYE[1]-6,0)]
    for s in range(1,61):
        u=s/60*5; i=min(int(u),4); w=u-i; g.p[tip]=np.array(path[i])*(1-w)+np.array(path[i+1])*w
        g.p[0]=e0*(1-s/60)+np.array([246,344,0])*(s/60); g.pin=hold(g,k)|{0,L,tip}; g=relax([g],it=25)[0]; w9=min(w9,report([g]))
    g.pin=hold(g,k)|{0,L}; g=relax([g],poles=[peg(EYE,1)],it=20)[0]
    for R0 in (3,5,7,8): g=relax([g],poles=[peg(EYE,R0)],it=60)[0]
    g=relax([g],poles=[peg(EYE,8)],it=it)[0]; print('swing',w9,report([g])); return a,g,k,tip
def wrap(g,k,hitch,at_=2):
    """The free end from the tree goes twice round the eye and then, with a half hitch, round itself above the eye."""
    r0=g.r; j=g.marks[k+5]; body=g.p[:j+1]; eye=body[g.marks[8]:g.marks[k]]
    c=eye[np.argmin(np.linalg.norm(eye[:,:2]-np.array([EYE[0]-14,EYE[1]-6]),axis=1))].copy(); z0=c[2]
    d=np.array([-.86,-.5,0]); t=np.array([-.5,.86,0]); R=2*r0+1; z=np.array([0,0,1.]); W=[]
    top=c+d*6-t*16; W+=[top+(body[-1]-top)*f for f in (.92,.8,.6,.4,.2)]
    for a in np.linspace(0,4*math.pi-.4,60): W.append(c+t*(-13+26*a/(4*math.pi))+d*(R*math.cos(a))-z*(R*math.sin(a)))
    m=W[at_].copy(); l=body[-1]-top; l/=np.linalg.norm(l); n=np.array([l[1],-l[0],0]); n=n if n[0]<0 else -n; e=W[-1]
    if hitch: W+=[e+n*8+z*9+l*5]+[m+n*u+l*v+z*w for u,v,w in ((17,-8,8),(16,2,3),(12,10,-7),(0,13,-14),(-13,9,-6),(-15,0,3),(-11,-7,11),(0,-10,14),(8,-10,6),(17,-9,-7),(28,-8,-8),(56,2,-2))]
    else: W+=[e+n*24+l*0+z*2,e+n*62+l*4]
    P=np.vstack([body,W]); d_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]; st=np.linalg.norm(np.diff(g.p,axis=0),axis=1).mean(); N=int(d_[-1]/st); q=np.linspace(0,d_[-1],N)
    o=g.copy(); o.p=np.c_[tuple(np.interp(q,d_,P[:,i]) for i in range(3))]; at=lambda i:int(np.searchsorted(q,d_[i])); o.pin={0,N-1}|set(range(at(g.marks[k+1]),at(g.marks[k+3])+1)); return o,at(j),at(j+5+60)
if __name__=='__main__':
    a,g,k,tip=tight(); out=[g]
    for h in (0,1):
        o,nw,_=wrap(g,k,h); out.append(o); print('built',report([o]))
        for n in (60,400): o=relax([o],it=n)[0]; out.append(o); print(n,report([o]))
    s=Image.new('RGB',(2160,1620))
    for i,t in enumerate(out): s.paste(picture([(t,0,len(t.p)-1,None if i==0 else nw)],box=(50,70,260,200),size=(720,540),bg=ground,poles=[T]),(i%3*720,i//3*540))
    s.save('k.png')
