from cand import *
import key
P4K,SG4K=key.P4,key.SG4
Z0=[(200,330),(204,300),(210,272),(236,238),(262,206),(300,194),(326,224),(306,256),(270,264),(240,254),(224,230),(228,180),(250,136)]
BIG=TR[:]+[(124,122)]
IN=[(146,176),(186,208),(224,214),(270,222),(326,234),(352,262),(330,296),(270,308),(204,314)]
TB1=Z0+BIG+IN+[(160,308),(160,288),(207,286),(246,284),(280,262),(286,226),(292,194),(300,160),(330,150)]
def bld(P,sg,k,it=40):
    q=flat([P],sg,r=r,pins=[(0,len(P)-1)])[0]; back(q,k-1,k+5); q.pin|=set(range(q.marks[k],q.marks[k+4]+1)); return relax([q],it=it)[0]
def norm(d): k=sorted(d); return [(round(v-k[0]),int(d[v])) for v in k]
def sg2(x,**k):
    """Polynomials of the closed curve for five closures; equal (or mirrored) lists = the same tied loop."""
    return [norm(jones(ext(x,n,**k))[2]) for n in (-2,-1,0,1,2)]
def mir(L): return [[(d[-1][0]-a,b) for a,b in d[::-1]] for d in L[::-1]]
def same(a,b):
    ab=lambda L:[[(x,abs(y)) for x,y in d] for d in L]
    return ab(a)==ab(b), ab(mir(a))==ab(b)
if __name__=='__main__':
    P=[*P4K]
    ref=bld(P4K,SG4K,len(BIGHT)); R0=sg2(ref); k=len(Z0)
    for v in ('UOOUUOOUU OOUUOUUOO','UOOUUOOUU OOOUOUUUO'):
        a=bld(TB1,v,k); print(v,round(report([a]),2),same(sg2(a),R0)); print(sg2(a)[2],R0[2])
    show([ref,a])
