from kstep import *
import rope as RM
from two_sheet import peg
G=NP+TREE_+LEFT
K1=NP+TREE_+[(118,122),(106,166),(98,206)]
K2=G+CORE[:7]+[(180,206),(140,224),(100,252)]
TURN=CORE[:7]+[(186,204),(172,212)]
K3=G+CORE[:7]+[(184,203),(166,211),(180,220),(218,221),(256,221),(290,221),(304,229),(290,237),(254,237),(222,237),(160,238),(110,256),(80,284)]
K4=G+CORE[:7]+[(184,203),(166,211),(180,220),(218,221),(256,221),(345,219),(382,218),(396,227),(382,237),(345,236),(254,237),(222,237),(160,238),(110,256),(80,284)]
SG1_,SG2_='UO','UOUOUU OOUO'
SG3_='UOOOUOOOUU OOUO UU UU'; SG4_='UOOOUUUOOOUU OOUO UUO OUU'
TIP=G.__len__()+7+7+1-0
def tens(g,Wn,extra,it,poles):
    """relax with the nodes before Wn (the long part up to the tree) pulled harder."""
    for _ in range(it):
        g=relax([g],poles=poles,it=6)[0]; P=g.p
        for _ in range(extra):
            L=np.zeros_like(P); L[1:-1]=(P[:-2]+P[2:])/2-P[1:-1]; L[Wn:]=0
            for i in g.pin: L[i]=0
            P+=.25*L
    return relax([g],poles=poles,it=60)[0]
def setup(tip=(330,214),end=(80,262),s0=(250,340),topS=None):
    a=bld(K4,SG4_,kk); g=a.copy(); m=g.marks; L=len(g.p)-1; f=m[K4.index((396,227))]; tree=set(range(m[kk],m[kk+4]+1)); e0,e1,ef=g.p[0].copy(),g.p[-1].copy(),g.p[f].copy()
    for s in range(1,81):
        v=s/80; g.p[f]=ef*(1-v)+np.array([*tip,0.])*v; g.p[-1]=e1*(1-v)+np.array([*end,0.])*v; g.p[0]=e0*(1-v)+np.array([*s0,0.])*v; g.pin={0,L,f}|tree; g=relax([g],it=25)[0]
    g.pin={0,L}|tree; po=lambda R0:[peg((tip[0]-R0-6,tip[1]),R0)]
    for R0 in (1,3,5): g=relax([g],poles=po(R0),it=40)[0]
    return a,g,po(5),m[kk]
if __name__=='__main__':
    q1,q2,q3,q4=bld(K1,SG1_,kk),bld(K2,SG2_,kk),bld(K3,SG3_,kk),bld(K4,SG4_,kk); print([round(report([x]),3) for x in (q1,q2,q3,q4)])
    a,g,po,w=setup(); good=relax([g],poles=po,it=9000)[0]; print('good',round(report([good]),3)); np.save('kgood.npy',good.p)
    bad=tens(g,w,6,500,po); print('bad',round(report([bad]),3)); np.save('kbad.npy',bad.p)
    ims=[picture([(x,0,len(x.p)-1,None)],box=BOX,size=(640,480),bg=ground,poles=[T]) for x in (q1,q2,q3,q4,good,bad)]
    s=Image.new('RGB',(1920,960)); [s.paste(m_,(i%3*640,i//3*480)) for i,m_ in enumerate(ims)]; s.save('k.png')
