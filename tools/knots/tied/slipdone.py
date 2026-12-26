"""The finished bowline with the free end folded in two: the last part of the drawn bowline is doubled side by side."""
from key import *
from check import jones
def doubled(it=1500,w=7.2,peg=False):
    S2=[(380-x,y) for x,y in S]; f=smooth(S2,SG,15,19); b=relax([f],it=30)[0]
    p=b.p.copy(); p=p[:len(p)-int(np.argmax(p[::-1,1]>139))]; A=b.marks[22]; n=len(p); t=np.gradient(p[:,:2],axis=0); t/=np.linalg.norm(t,axis=1)[:,None]; nn=np.c_[-t[:,1],t[:,0]]
    u=np.clip((np.arange(n)-A)/18,0,1); u=u*u*(3-2*u); u=u*(1+.9*np.clip((np.arange(n)-n+20)/16,0,1))
    leg=p.copy(); leg[:,:2]-=nn*(w*u)[:,None]
    ret=p[A+8:].copy(); ret[:,:2]+=nn[A+8:]*w*np.where(u[A+8:]>1,u[A+8:],1)[:,None]
    # the fold: a half circle at the top
    c=(leg[-1]+ret[-1])/2; v=(leg[-1]-c); th=np.linspace(0,math.pi,9)[1:-1]; up=np.array([t[-1][0],t[-1][1],0])*w*2.2
    fold=[c+v*math.cos(a)+up*math.sin(a) for a in th]
    e=ret[0]; out=[e+(np.array([62,206,e[2]])-e)*k+np.array([0,14*math.sin(math.pi*k),0]) for k in np.linspace(0,1,14)[1:]]
    pts=np.vstack([leg,fold,ret[::-1],out]); d=np.r_[0,np.cumsum(np.linalg.norm(np.diff(pts,axis=0),axis=1))]
    N=int(d[-1]/ (np.linalg.norm(np.diff(p,axis=0),axis=1).mean())); q=np.linspace(0,d[-1],N); P=np.c_[tuple(np.interp(q,d,pts[:,i]) for i in range(3))]
    at=lambda k:int(np.searchsorted(q,d[k])); g=b.copy(); g.p=P; tip=at(len(leg)+3); h0,h1=b.marks[16],b.marks[18]
    g.pin={0,N-1}|set(range(at(h0),at(h1)+1))|set(range(tip-5,tip+6)); new=at(A)
    print('start',report([g]),jones(g.p))
    if peg:   # pulled tight: the fold hangs on a peg instead of being pinned, so that the rope can run
        r=relax([g],it=120)[0]; r.pin-=set(range(tip-5,tip+6)); c=(r.p[tip-5]+r.p[tip+5])/2; c=c*.5+r.p[tip]*.5-np.array([0,-3,0]); R0=5
        P0=Pole((0,0),(1,0),R0); P0.a,P0.b,P0.d=np.array([c[0],c[1],-90.]),np.array([c[0],c[1],90.]),np.array([0,0,1.]); r=relax([r],poles=[P0],it=it)[0]; print('tight',report([r]),jones(r.p)); return g,r,new,tip
    r=relax([g],it=it)[0]; print('end',report([r]),jones(r.p)); return g,r,new,tip
if __name__=='__main__':
    q=smooth(BIGHT+TREE+[(122,122),(130,168),(168,200),(214,210),(290,212),(336,210),(366,204),(384,220),(366,238),(336,234),(290,236),(214,238),(150,236),(92,226)],'UOOOOUO UUUU OUUOU OOU UOO',m:=len(BIGHT)+1,m+4)
    print('fold step',jones(relax([q],it=30)[0].p))
    fr=[]
    for it in(120,500,1500): g,r,new,tip=doubled(it); fr+= [r]
    s=Image.new('RGB',(1440,1080))
    for i,t in enumerate([g]+fr): s.paste(picture([(t,0,len(t.p)-1,new)],box=BOX,size=(720,540),bg=ground,poles=[T]),(i%2*720,i//2*540))
    s.save('k.png')
