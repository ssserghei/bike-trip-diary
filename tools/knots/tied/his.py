"""python3 his.py -> his.png: the real Kalmyk loop in the order of Serghei's photos 175-181 (small loop, free end across, into the loop, bow), with the entry corrected."""
from folds import *
import re
S1=[(252,362),(246,330),(240,302),(240,256),(252,214),(282,186),(318,186),(344,212),(350,254),(334,294),(300,316),(262,312),(222,290),(188,254),(172,212),(177,172),(204,138),(236,112)]
kh=len(S1); R0_=[(130,112),(160,122),(204,137),(250,150),(286,170)]
IN2=[(299,198),(294,222),(270,234),(240,238),(180,236)]
HOME=S1+TREE_
S1a=S1[:14]+[(200,250),(206,200),(232,150),(250,118)]
H1=S1+TREE_+[(120,112),(106,160),(100,210)]
H2=HOME+[(130,112),(160,122),(204,137),(262,152),(330,166),(372,186)]
H3=HOME+R0_+IN2+[(130,250),(92,276)]
H4=HOME+R0_+IN2+[(140,234),(122,248),(140,262),(196,264),(240,264),(300,262),(348,262),(384,256),(402,268),(384,281),(342,276),(300,277),(240,280),(210,280),(150,290),(104,308)]
def cr(P):
    try: easy.bld(P,'O',kh); return []
    except AssertionError as x: return [(int(a),int(b),int(c)) for a,b,c in re.findall(r'\(0, (\d+), \((\d+), (\d+)\)\)',str(x))]
G1,G2='UO','UOUO'; G3='UOUOOUOOUU'; G4='UOOOUUUOUUOUOOUUOUOOUO'
EY=[(222,290),(188,258),(160,214),(130,170),(106,130)]; TOP=[(106,92),(140,52),(200,38),(262,52),(298,92)]; DN=[(306,130),(302,176)]
F4=S1[:12]+EY+TOP+DN+H4[len(HOME)+len(R0_):]; kf=len(S1[:12]+EY)
GF='UOOOUUUOUUOOUUOUOOUO'
def fbld(P,sg):
    q=flat([P],sg,r=r,pins=[(0,len(P)-1)])[0]; q.pin|=set(range(q.marks[kf],q.marks[kf+4]+1)); return relax([q],it=40)[0]
def crf(P):
    try: fbld(P,'O')
    except AssertionError as x: return [(int(a),int(b),int(c)) for a,b,c in re.findall(r'\(0, (\d+), \((\d+), (\d+)\)\)',str(x))]
def check(n,g,f): a=nm(jones(g.p)[2]); b=nm(jones(g.p[:f+1])[2]); T_=nm(jones(TRUE)[2]); print(n,'closest',round(report([g]),3),'whole unknotted',a==((0,-1),(1,-1)),'Kalmyk',b==T_)
def shape(g,f):
    """Opens the bow and rounds the big loop: only the free parts outside the knot are moved sideways."""
    p=g.p; ky=205; m=g.marks
    def lay(i,j,C):
        """Nodes i..j along a smooth curve through C, leaving both ends in the rope's own direction."""
        ti,tj=p[i]-p[i-6],p[j]-p[j+6]; ti/=np.linalg.norm(ti); tj/=np.linalg.norm(tj); Q=[p[i-8],p[i],p[i]+ti*7]+[np.array(c,float) for c in C]+[p[j]+tj*7,p[j],p[j+8]]
        X=np.asarray(spline([tuple(x) for x in Q],40)); u=int(np.argmin(np.linalg.norm(X-p[i],axis=1))); v=int(np.argmin(np.linalg.norm(X-p[j],axis=1))); X=X[u:v+1]
        t=np.r_[0,np.cumsum(np.linalg.norm(np.diff(X,axis=0),axis=1))]; q=np.linspace(0,t[-1],j-i+1); p[i:j+1]=np.c_[tuple(np.interp(q,t,X[:,k]) for k in range(3))]
    def up(st,step,y): return next(i for i in range(st,st+step*400,step) if p[i,1]>y)
    a,b=up(f,-1,188),up(f,1,188); x,y,z=p[f]; sg=1 if p[a,0]<p[b,0] else -1; z=14
    x=(p[a,0]+p[b,0])/2+3; lay(a,b,[(x-14*sg,y+42,z),(x-14*sg,y+22,z),(x-10*sg,y+8,z),(x,y+1,z),(x+10*sg,y+8,z),(x+14*sg,y+22,z),(x+14*sg,y+42,z)])
    c,d=up(m[kf],-1,186),up(m[kf+4],1,186)
    lay(c,d,[(134,136,0),(116,98,0),(128,60,0),(162,41,0),(202,35,0),(242,41,0),(276,60,0),(292,96,0),(280,136,0)])
    g.pin=set(range(0,m[kf+4]+1))|set(range(d,len(p))) if 0 else {0,len(p)-1}|set(range(c,d+1))|set(range(a,b+1)); return relax([g],it=12,gap=.94)[0]
def tight(tipxy=(204,104),s0=(262,340),end=(128,340),it=9000):
    q=fbld(F4,GF); m=q.marks; L=len(q.p)-1; f=m[F4.index((402,268))]; check('final, loose',q,f); eye=set(range(m[kf],m[kf+4]+1)); g=q.copy(); path=[q.p[f].copy(),np.array([360,190,55.]),np.array([280,110,60.]),np.array([*tipxy,22.])]; e0,e1=g.p[0].copy(),g.p[-1].copy(); w=9
    for s in range(1,161):
        v=s/160; u=v*3; i=min(int(u),2); g.p[f]=path[i]*(1-u+i)+path[i+1]*(u-i); g.p[0]=e0*(1-v)+np.array([*s0,0.])*v; g.p[-1]=e1*(1-v)+np.array([*end,0.])*v; g.pin=eye|{0,L,f}; g=relax([g],it=20)[0]; w=min(w,report([g]))
    P0=lambda R0:[peg((tipxy[0],tipxy[1]+R0+6),R0)]
    for R0 in (1,3,5,7): g=relax([g],poles=P0(R0),it=60)[0]
    g=relax([g],poles=P0(7),it=it)[0]; g=relax([g],poles=P0(7),it=1500,gap=.94)[0]; g=shape(g,f); print('worst',round(w,3)); check('final, tight',g,f); return g,f
if __name__=='__main__':
    q=easy.bld(H4,G4,kh); check('step 4',q,q.marks[H4.index((402,268))]); print(len(crf(F4)),crf(F4))
    qs=[easy.bld(P,g,kh) for P,g in ((H1,G1),(H2,G2),(H3,G3))]+[q]
    try: g,f=tight(); np.save('hist.npy',g.p)
    except AssertionError as x: print('final',str(x)[:300]); g=q
    M=lambda x,box,po,j:picture([(x,0,j,None),(x,j,len(x.p)-1,j)],box=box,size=(640,452),bg=ground,poles=po)
    ims=[M(x,(60,60,370,219+60),[T],x.marks[kh+2]) for x in qs]+[M(g,(40,28,350,250),[],g.marks[kf+2])]
    s=Image.new('RGB',(1920,904)); [s.paste(m_,(i%3*640,i//3*452)) for i,m_ in enumerate(ims)]; s.save('s.png')
