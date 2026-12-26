"""Serghei's knot tied "with a pistol" (photos 141-147): the hand is really turned here, with collisions, and the result compared with other knots."""
from sib import *
LOOP=[(188,214),(190,262),(174,280),(158,262),(154,214),(140,196),(126,214),(124,250)]
TAIL=[(118,290),(104,316)]
def start():
    P=S_+TR+W0[:3]+LOOP+TAIL
    q=flat([P],'',r=r,pins=[(0,len(P)-1)])[0]; k=len(S_); a=k+len(TR)+3; m=q.marks
    zs=[21,21,0,-21,-21,0,21,21]; i=np.arange(len(q.p)); xs=[0]+[m[a+j] for j in range(8)]+[m[a+8],len(q.p)-1]
    q.p[:,2]=np.interp(i,[m[0],m[1],m[4],m[5],m[a-1]]+xs[1:9]+xs[9:],[12,21,14,0,8]+zs+[8,0])
    back(q,k-1,k+5); q.tree=set(range(m[k],m[k+4]+1)); q.L=(m[a],m[a+7]); q.pin={0,len(q.p)-1}|q.tree; return q
def rot(ax,t):
    c,s=math.cos(t),math.sin(t); return np.array([[c,-s,0],[s,c,0],[0,0,1]]) if ax=='z' else np.array([[c,0,-s],[0,1,0],[s,0,c]])
def turn(q,n=40):
    g=q.copy(); a,b=q.L; X=q.p[a:b+1].copy(); C=np.array([155.,237,0]); X-=C; out=[]; w=9
    H=math.pi/2; e0=g.p[-1].copy(); m=g.marks
    KF=[((155,237,0),0,0,0),((282,200,-4),1,0,0),((280,200,42),1,1,0),((192,214,38),1,2,0),((186,222,36),1,2,1)]
    for (c0,a0,b0,d0),(c1,a1,b1,d1) in zip(KF,KF[1:]):
        for s in range(1,n+1):
            v=s/n; mix=lambda x,y:x*(1-v)+y*v
            Rm=rot('z',-H*mix(d0,d1))@rot('y',H*mix(b0,b1))@rot('z',H*mix(a0,a1)); g.p[a:b+1]=X@Rm.T+mix(np.array(c0,float),np.array(c1,float))
            g.pin={0,len(g.p)-1}|g.tree|set(range(a,b+1)); g=relax([g],it=12)[0]; w=min(w,report([g]))
        out.append(g.copy()); print('stage',round(w,3))
    return out
def pull(g,node,to=300,n=70,cz=36):
    g=g.copy(); a,b=g.L; e=g.p[node].copy(); path=[e,(118,262,20),(112,224,cz),(150,222,cz),(to,222,cz)]; w=9; L=len(g.p)-1; end=g.p[-1].copy(); base={0}|g.tree|set(range(a,b+1))|({L} if node!=L else set())
    for s in range(1,n+1):
        u=s/n*(len(path)-1); i=min(int(u),len(path)-2); v=u-i; g.p[node]=np.array(path[i],float)*(1-v)+np.array(path[i+1],float)*v; g.pin=base|{node}; g=relax([g],it=20)[0]; w=min(w,report([g]))
    print('pull',round(w,3)); return g
def show(L,fn='k.png',box=BOX):
    ims=[picture([(a,0,len(a.p)-1,(a.L[0],a.L[1]) if hasattr(a,"L") else None)],box=box,size=(640,480),bg=ground,poles=[T]) for a in L]; s=Image.new('RGB',(1920,480*((len(L)+2)//3)))
    for i,m in enumerate(ims): s.paste(m,(i%3*640,i//3*480))
    s.save(fn)
if __name__=='__main__':
    q=start(); O=turn(q); g=O[-1]; L=len(g.p)-1; b=g.L[1]
    B=pull(g,b+(L-b)//2); E=pull(g,L)
    A=build(P4,SG4); P4b=P4[:-7]+[(330,226),(370,226)]; Ae=build(P4b,'OUO OUO U OOUU OUU'); w=lambda q:q.marks[len(S_)+len(TR)-1]
    for n,x in (('A bight',A),('B bight',B),('A end',Ae),('B end',E)): print(n,'whole',jones(x.p)[2],'W',jones(x.p[w(x):])[2])
    np.save('pulled.npy',B.p); show([q]+O+[B])
