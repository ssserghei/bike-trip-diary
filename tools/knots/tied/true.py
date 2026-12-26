"""python3 true.py: the real Kalmyk (anti-bowline whose slipped form is unknotted as a whole) against the sheet's knot, the bowline, photo 57 and a new way of tying with folds only."""
from four import rope
from check import jones
import numpy as np, itertools, math
def nm(d): k=sorted(d); return tuple((round(v-k[0]),int(round(d[v]))) for v in k)
def mir(t): m=t[-1][0]; return tuple((m-a,b) for a,b in t[::-1])
def wind(p,n,eye):
    """The end led in front of everything to below the long part, n turns round it, then closed."""
    p=np.array(p,float); a=p[0]; e=p[-1]; X=max(p[:,0].max(),a[0])+80; Y=p[:,1].max()+60
    a2=np.array([a[0]+.3,Y+90,a[2]+.2]); t=np.linspace(0,abs(n)*2*math.pi,max(2,abs(n)*20)); s=1 if n>=0 else -1
    H=[[a[0]+30*math.cos(u)+.1,Y+u*4,s*30*math.sin(u)] for u in t]
    return np.vstack([[a2],p,[[e[0]+.4,e[1]+.3,150]],[[X+.7,Y-37,150]],[[X,Y,0]],H,[[X+11,Y+77,3],[X+31,Y+78,220],[eye[0]+.7,eye[1],223],[eye[0],eye[1]+.7,-220],[X+33,Y+80,-222],[X+61,Y+81,-190]]])
def sig(p,eye=(140,120)): return [nm(jones(wind(p,n,eye))[2]) for n in (-2,-1,0,1,2)]
def same(a,b): return 'same' if a==b else 'mirror' if [mir(x) for x in a[::-1]]==b else '-'
sc=lambda Q:np.array(Q,float)*[.2,.2,1]
TRUE=sc(rope(1,1,-1,0)); SHEET=sc(rope(1,-1,1,0)); wt=sc(rope(1,1,-1)); 
if __name__=='__main__':
    import io,contextlib
    with contextlib.redirect_stdout(io.StringIO()):
        from ph57 import a as p57,be,ke_
    R={'photo 158':sc(__import__('ph158').P),'real Kalmyk':TRUE,'sheet':SHEET,'bowline':be.p,'photo 57':p57.p,'old "source" Kalmyk':ke_.p,'other 1':sc(rope(-1,1,1,0)),'other 2':sc(rope(-1,-1,1,0))}
    S={k:sig(v,(190,100) if k in ('bowline','photo 57','old "source" Kalmyk') else (140,120)) for k,v in R.items()}
    for a,b in itertools.combinations(S,2):
        r=same(S[a],S[b]); 
        if r!='-': print(a,'=',b,r)
    for k in S: print(k,S[k][2],S[k][1])
