"""1) Kauffman bracket (Jones) of step 4 against the finished bowline; 2) the jerk simulated with collisions."""
from key import *
from collections import Counter
def jones(P):
    P=np.asarray(P,float); a,b=P[0],P[-1]; Z=900
    P=np.vstack([P,[b[0]+.3,b[1]+.2,Z],[b[0]+611,b[1]+37,Z],[701,903,Z],[a[0]-3,905,Z],[a[0]-1,a[1]+20,a[2]]])
    n=len(P); X=[]
    for i in range(n):
        for j in range(i+2,n):
            if i==0 and j==n-1: continue
            A,B,C,D=P[i],P[(i+1)%n],P[j],P[(j+1)%n]; u=B-A; v=D-C; d=u[0]*v[1]-u[1]*v[0]
            if abs(d)<1e-12: continue
            w=C-A; s=(w[0]*v[1]-w[1]*v[0])/d; t=(w[0]*u[1]-w[1]*u[0])/d
            if 0<=s<1 and 0<=t<1: X.append((i+s,j+t,A[2]+s*u[2]>C[2]+t*v[2],d>0))
    ev=sorted([(x[0],k,0) for k,x in enumerate(X)]+[(x[1],k,1) for k,x in enumerate(X)]); m=len(ev)
    pos={(k,w):e for e,(_,k,w) in enumerate(ev)}; W=0; cr=[]
    for k,(s,t,o,d) in enumerate(X):
        ov,un=(pos[k,0],pos[k,1]) if o else (pos[k,1],pos[k,0]); sg=1 if (d==o) else -1; W+=sg
        ui,uo,oi,oo=un,(un+1)%m,ov,(ov+1)%m
        # PD order from the incoming under strand
        cr.append((ui,oo,uo,oi) if sg<0 else (ui,oi,uo,oo))
    # state sum, strands contracted crossing by crossing
    st={frozenset():Counter({0:1})}
    def join(m0,x,y):
        """add arc x-y to a matching; returns matching, loops"""
        mm=dict(m0)
        if x==y: return m0,1
        px=mm.pop(x,None)
        if px is not None: mm.pop(px)
        if px==y: return frozenset(mm.items()),1
        if px is None: px=x
        py=mm.pop(y,None)
        if py is not None: mm.pop(py)
        else: py=y
        mm[px]=py; mm[py]=px; return frozenset(mm.items()),0
    for a,b,c,d in cr:
        new={}
        for M,p in st.items():
            for pw,(e,f) in ((1,((a,b),(c,d))),(-1,((a,d),(b,c)))):
                M1,l1=join(M,*e); M2,l2=join(M1,*f); q=Counter({k+pw:v for k,v in p.items()})
                for _ in range(l1+l2):
                    r2=Counter()
                    for k,v in q.items(): r2[k+2]-=v; r2[k-2]-=v
                    q=r2
                t=new.setdefault(M2,Counter())
                for k,v in q.items(): t[k]+=v
        st=new
    assert len(st)==1
    p=list(st.values())[0]; s=(-1)**W
    return len(X),W,{(k-3*W)/-4:v*s for k,v in sorted(p.items()) if v}
if __name__=='__main__':
    # self test: trefoil (5 terms over the unknot factor)
    t=np.linspace(.05,2*math.pi-.05,200); print('trefoil',jones(np.c_[np.sin(t)+2*np.sin(2*t),np.cos(t)-2*np.cos(2*t),-np.sin(3*t)]*30)[2])
    q,a=loose(P4,SG4); print('step 4',jones(a.p))
    S2=[(380-x,y) for x,y in S]; f=smooth(S2,SG,15,19); fa=relax([f],it=30)[0]; print('bowline, mirrored',jones(fa.p)); print('bowline v1',jones(relax([smooth(S,SG,15,19)],it=30)[0].p))
    # jerk
    m=len(BIGHT); g=a.copy(); hold=set(range(q.marks[m+2],q.marks[m+4]+1)); e0=g.p[0].copy(); e1=g.p[-1].copy(); worst=9; fr=[g]
    path=[(376,222,40),(370,180,60),(330,130,70),(260,125,60),(200,140,30),(190,140,6)]
    for s in range(1,61):
        u=s/60*(len(path)-1); i=min(int(u),len(path)-2); w=u-i
        g.p[-1]=np.array(path[i])*(1-w)+np.array(path[i+1])*w
        g.p[0]=e0*(1-s/60)+np.array([190,330,0])*(s/60)
        g.pin=hold|{0,len(g.p)-1}; g=relax([g],it=25)[0]; worst=min(worst,report([g]))
        if s in(24,48): fr.append(g)
    g=relax([g],it=1500)[0]; fr.append(g); print('closest during the jerk',worst,report([g])); print('after the jerk',jones(g.p))
    np.save('jerk.npy',np.array([x.p for x in fr]))
    s=Image.new('RGB',(1440,1080))
    for i,t in enumerate(fr): s.paste(picture([(t,0,len(t.p)-1,None)],box=BOX,size=(720,540),bg=ground,poles=[T]),(i%2*720,i//2*540))
    s.save('k.png')
