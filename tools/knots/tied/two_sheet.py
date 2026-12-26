"""python3 two_sheet.py -> two.png: slipped bowline and Kalmyk loop, loose and tight."""
from two import *
from trucker_sheets import label,line,e,n,B,N,GR,RED,peg
from concurrent.futures import ThreadPoolExecutor
SH=lambda P:[(x,y+18) if (i<13 or i>21) and y>100 else (x,y) for i,(x,y) in enumerate(P)]
def pull(a,P,k,tipi,tip,end,it,s0=(190,340)):
    g=a.copy(); m=g.marks; L=len(g.p)-1; f=m[tipi]; tree=set(range(m[k],m[k+4]+1)); e0,e1,ef=g.p[0].copy(),g.p[-1].copy(),g.p[f].copy(); w=9
    for s in range(1,121):
        v=s/120; g.p[f]=ef*(1-v)+np.array([*tip,0.])*v; g.p[-1]=e1*(1-v)+np.array([*end,0.])*v; g.p[0]=e0*(1-v)+np.array([*s0,0.])*v; g.pin={0,L,f}|tree; g=relax([g],it=25)[0]; w=min(w,report([g]))
    g.pin={0,L}|tree
    for R0 in (1,3,5): g=relax([g],poles=[peg((tip[0],tip[1]+R0+6),R0)],it=40)[0]
    g=relax([g],poles=[peg((tip[0],tip[1]+11),5)],it=it)[0]; print('tight',round(w,3),round(report([g]),3)); return g
if __name__=='__main__':
    P,Q=SH(BW),SH(KW); b=bld(P,SB,k); q=bld(Q,SK_,k); print(report([b]),report([q])); h=len(HB)
    tb=BW.index((205,106)); tq=KW.index((207,106)); print(tb,tq)
    bt=pull(b,P,k,tb,(196,128),(300,300),9000); qt=pull(q,Q,k,tq,(196,128),(320,270),9000)
    np.save('bt.npy',bt.p); np.save('qt.npy',qt.p)
    ims=[picture([(a,0,e(a),c)],box=BOX,size=(960,720),bg=ground,poles=[T]) for a,c in ((b,(n(b,h+3),n(b,h+11))),(q,(n(q,h+3),n(q,h+8))),(bt,(n(bt,h+3),n(bt,h+11))),(qt,(n(qt,h+3),n(qt,h+8))))]
    s=Image.new('RGB',(1920,1440)); [s.paste(m_,(i%2*960,i//2*720)) for i,m_ in enumerate(ims)]; s.save('k.png')
