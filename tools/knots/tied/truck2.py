"""Trucker's hitch, two ways of standing (photos of 26.12): A = facing the tree, B = the support is at your side and you pull towards yourself.
In both the knot of the eye is pulled tight BEFORE the free end goes through it."""
from truck import *
Z1=np.array([0,0,1.])
TC,TRR=(200,240),33            # B: the trunk seen from above
def top(W,H,tr):
    f,ox,oy=tr; y,x=np.mgrid[0:H,0:W]; X=(x-ox)/f-TC[0]; Y=(y-oy)/f-TC[1]; d=np.hypot(X,Y)+1.2*np.sin(3*np.arctan2(Y,X)); im=np.empty((H,W,3)); im[:]=(222,229,196)
    ring=.5+.5*np.cos(d*1.35); w=np.array([214,176,124.])*(1-.16*ring[...,None]); b=np.array([120,86,56.])
    a=np.clip((TRR-d)*f/2+.5,0,1)[...,None]; c=np.clip((TRR-5-d)*f/2+.5,0,1)[...,None]
    sh=np.clip((TRR+7-np.hypot(X-3,Y-4))/7,0,1)[...,None]*.28
    im=im*(1-sh); return im*(1-a)+(b*(1-c)+w*c)*a
arc_=[(TC[0]+41*math.cos(math.radians(a)),TC[1]+41*math.sin(math.radians(a))) for a in (0,35,70,110,145,180)]
FREE=[(156,190),(152,140),(154,92)]
B1=[(222,-30),(224,0),(232,34),(242,66),(262,94),(292,106),(318,98),(322,72),(300,44),(272,28),(248,36),(236,62),(234,100),(240,150),(244,200)]
B2=[(248,-30),(249,0),(250,20),(246,44),(234,61),(207,97),(210,125),(228,142),(250,146),(270,140),(290,112),(292,83),(279,50),(257,32),(240,40),(234,54),(241,73),(257,99),(267,123),(272,145),(266,180)]
B3=[(238,-30),(237,0),(233,25),(234,53),(220,71),(210,86),(211,106),(224,121),(249,126),(268,117),(280,101),(280,79),(268,55),(244,39),(224,42),(219,60),(229,75),(249,86),(275,87),(310,79),(354,77),(385,97),(392,126),(372,152),(341,154),(310,137),(279,115),(257,108),(235,110),(223,120),(222,136),(236,180)]
def flatB(P,sg,it=30):
    k=len(P); q=flat([P+arc_+FREE],sg,r=r,pins=[(0,len(P)+len(arc_)+len(FREE)-1)])[0]; q.pin|=set(range(q.marks[k],q.marks[k+5]+1)); return relax([q],it=it)[0],k
def swing(a,pins,tip,path,j,K,far,EYE,side,it):
    """Moves the tip of the eye along a path in front of the knot, hangs it on a peg, and pulls the knot tight against the long part held at node j."""
    g=a.copy(); L=len(g.p)-1; e0=g.p[0].copy(); ej=g.p[j].copy(); et=g.p[tip].copy(); path=[et]+path; w9=9; N=70
    for s in range(1,N+1):
        u=s/N*(len(path)-1); i=min(int(u),len(path)-2); w=u-i; v=s/N
        g.p[tip]=np.array(path[i],float)*(1-w)+np.array(path[i+1],float)*w; g.p[0]=e0*(1-v)+np.array([*far,0])*v; g.p[j]=ej*(1-v)+np.array([*K,0])*v
        g.pin=pins|{0,L,tip,j}; g=relax([g],it=25)[0]; w9=min(w9,report([g]))
    g.pin=pins|{0,L,j}
    for R0 in (1,3,5,7,8): g=relax([g],poles=[peg(EYE,R0)],it=50)[0]
    g=relax([g],poles=[peg(EYE,8)],it=it)[0]; print('swing',round(w9,3),round(report([g]),3)); return g
def knot(it=2600,E1=(334,112)):
    """The eye knot pulled tight, the eye to the right (photo 4 of B). Everything else is this knot turned round."""
    a,k=flatB(B3,'UOOUUOUOOU'); pins=set(range(a.marks[k],a.marks[k+5]+1)); K=(244,28)
    return a,k,swing(a,pins,a.marks[21],[(360,122,10),(E1[0]+12,E1[1]+4,0)],a.marks[1],K,(243,-34),E1,0,it),E1
def rejoin(t,x,turn,tail,pin,E0,E1,it=500):
    """The tight knot (nodes 0..x) turned as a rigid body and joined to another leg; the peg in the eye moves from E0 to E1."""
    h=turn(t.p[:x+1]); st=np.linalg.norm(np.diff(t.p,axis=0),axis=1).mean(); n=max(2,int(np.linalg.norm(tail[0]-h[-1])/st)); mid=[h[-1]+(tail[0]-h[-1])*i/n for i in range(1,n)]
    o=t.copy(); o.p=np.vstack([h,mid,tail]) if mid else np.vstack([h,tail]); b=x+len(mid)+1; o.pin={0,len(o.p)-1,t.marks[1]}|{b+i for i in pin}
    for s in range(1,21): o=relax([o],poles=[peg(np.array(E0)+(np.array(E1)-np.array(E0))*s/20,8)],it=25)[0]
    o=relax([o],poles=[peg(E1,8)],it=it)[0]; print('turned',round(report([o]),3)); return o,b
def turns(g,span,j,EYE,d,t,end,hitch,near=.52):
    """span = marks of the eye strand, j = the node after which the free end is drawn anew, d = outwards from the eye, t = along the strand, from the tree side on."""
    r0=g.r; body=g.p[:j+1]; eye=body[span[0]:span[1]]; d=np.array([*d,0.]); t=np.array([*t,0.]); d/=np.linalg.norm(d); t/=np.linalg.norm(t); T0=np.array([*EYE,0.])
    c=eye[np.argmin(np.linalg.norm(eye-(T0+d*14.4),axis=1))].copy(); R=2*r0+.8; W=[]
    ang=np.linspace(.6,3.5*math.pi+.35,60); co=[c+t*(-13+26*(a-.6)/(ang[-1]-.6))+d*(R*math.cos(a))-Z1*(R*math.sin(a)) for a in ang]
    st=co[0]+d*8; W+=[body[-1]+(st-body[-1])*f for f in (.12,.25,.4,.55,.7,.85,.95)]; m=(body[-1]*near+st*(1-near)); u_=body[-1]-st; m=m if near>.5 else st+u_/np.linalg.norm(u_)*near*100; W+=co; l=body[-1]-st; l/=np.linalg.norm(l)
    n=np.array([l[1],-l[0],0]); n=n if n[0]<0 else -n; e=W[-1]
    if hitch: W+=([e+d*8+n*5+Z1*2,m+n*18-l*17+Z1*7] if near>.5 else [e+n*7+l*3+Z1*4])+[m+n*u+l*v+Z1*w for u,v,w in ((17,-8,8),(16,2,3),(12,10,-7),(0,13,-14),(-13,9,-6),(-15,0,3),(-11,-7,11),(0,-10,14),(8,-10,6),(17,-9,-7),(28,-8,-8),(54,2,-2))]
    else: W+=[e+(np.array(end)-e)*f+Z1*3*math.sin(math.pi*f) for f in (.15,.3,.5,.7,.85,1)]
    P=np.vstack([body,W]); d_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]; stp=np.linalg.norm(np.diff(g.p,axis=0),axis=1).mean(); N=int(d_[-1]/stp); q=np.linspace(0,d_[-1],N)
    at=lambda i:int(np.searchsorted(q,d_[i])); o=g.copy(); o.p=np.c_[tuple(np.interp(q,d_,P[:,i]) for i in range(3))]; o.pin={0,N-1}|{at(i) for i in g.pin if i<=j and i!=len(g.p)-1}
    return o,at(j),at(j+7+60)
EA,EB=(158,176),(176,128)
def build():
    b0,kb,t,E1=knot(); x=t.marks[31]
    # B: turned half round about the long part, so that the eye looks at the free end
    X=244; tail=t.p[t.marks[kb]:]; n5=t.marks[kb+5]-t.marks[kb]
    b5,ib=rejoin(t,x,lambda p:p*[-1,1,-1]+[2*X,0,0],tail,range(0,n5+1),(2*X-E1[0],E1[1]),EB)
    # A: turned upside down in the plane, the leg goes up to the tree
    a0,ka=flat1(H3,'UOUUOOUOOU'); m=a0.marks; tail=a0.p[m[ka+1]:]
    a5,ia=rejoin(t,x,lambda p:p*[-1,-1,1]+[480,296,0],tail,range(0,m[ka+3]-m[ka+1]+1),(480-E1[0],296-E1[1]),EA)
    sp=(t.marks[14],t.marks[29]); ja=ia+m[ka+4]+2-m[ka+1]; jb=ib+n5
    A_=[turns(a5,sp,ja,EA,(-.8,-.6),(-.6,.8),(64,214,0),h) for h in (0,1)]; B_=[turns(b5,sp,jb,EB,(-.35,1),(-1,-.35),(98,232,0),h) for h in (0,1)]
    At=turns(a5,sp,ja,EA,(-.8,-.6),(-.6,.8),(64,214,0),1,-.04); Bt_=turns(b5,sp,jb,EB,(-.35,1),(-1,-.35),(98,232,0),1,.04)
    def fin(o,n):
        q=o[0].copy(); q.pin={i for i in q.pin if not 0<i<t.marks[1]+6}; return relax([q],it=n)[0],o[1],o[2]
    def straight(q,E):
        q=q.copy(); q.pin={i for i in q.pin if not 0<i<t.marks[1]+6}; return relax([q],poles=[peg(E,8)],it=250)[0]
    return dict(b0=b0,t=straight(t,E1),a5=straight(a5,EA),b5=straight(b5,EB),A=[fin(A_[0],120),fin(A_[1],70),fin(At,3000)],B=[fin(B_[0],120),fin(B_[1],70),fin(Bt_,3000)],a0=a0)
if __name__=='__main__':
    from concurrent.futures import ThreadPoolExecutor
    D=build(); fr=[(D['a5'],0,None)]+[(o,0,n) for o,n,_ in D['A']]+[(D['t'],1,None),(D['b5'],1,None)]+[(o,1,n) for o,n,_ in D['B']]
    print([round(report([f[0]]),3) for f in fr])
    ims=list(ThreadPoolExecutor(4).map(lambda t:picture([(t[0],0,len(t[0].p)-1,t[2])],box=BOX,size=(640,480),bg=top if t[1] else ground,poles=[] if t[1] else [T]),fr))
    s=Image.new('RGB',(1920,1440))
    for i,m in enumerate(ims): s.paste(m,(i%3*640,i//3*480))
    s.save('k.png')
