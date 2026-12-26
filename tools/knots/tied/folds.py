"""python3 folds.py: ways of tying with folds only (the small loop is led round the free end, then a fold of the free end goes through it), compared with the real Kalmyk."""
import io,contextlib
with contextlib.redirect_stdout(io.StringIO()):
    pass
    import easy
    from kstep2 import *
    from true import *
E_=(190,100)
SGR='UOOOUUUOUUOUOOUUOUOOUO'
real=easy.bld(easy.A3,SGR,easy.k1); mk=real.marks; tip=max(range(mk[easy.k1],len(real.p)),key=lambda j:real.p[j][0])
RS=sig(np.vstack([real.p[:tip+1],[[410,240,0]]]),E_); RW=nm(jones(real.p)[2])
def F(d,x,b,w=0):
    """d: the loop goes over (1) or under the free end first; x: twist of the small loop (0, 1, -1); b: the bow comes up (1) or goes down through the loop."""
    h=30
    I=[(352,340,0),(346,260,0),(326,205,0),(250,192,0),(200,192,h*d),(160,192,h*d),(132,198,0),(122,216,0),(132,236,0),(160,240,-h*d),(190,242,-h*d)]
    O=[(190,264,-h*d),(160,264,-h*d),(118,258,0),(96,216,0),(114,176,0),(160,168,h*d),(200,168,h*d),(236,160,0),(252,126,0)]
    if x: tipp=[(212,246,x*8),(232,262,x*8),(262,276,0),(288,252,0),(262,228,0),(232,244,-x*8),(212,262,-x*8)]
    else: tipp=[(225,232,0),(262,228,0),(288,252,0),(262,276,0),(225,274,0)]
    Z=I+tipp+O; TR_=[(248,86,-20),(228,60,-60),(190,46,-60),(152,60,-60),(132,86,-20)]
    R=[(146,130,0),(160,168,0),(160,216,0),(160,264,0),(166,290,0)]
    bow=[(200,300,-b*22),(236,290,-b*22),(256,268,-b*18),(272,250,b*4),(284,246,b*20),(310,240,b*20),(330,236,b*20)]
    if not w: return np.array(Z+TR_+R+bow+[(410,232,b*20)],float)
    back_=[(334,250,b*20),(310,254,b*20),(290,258,b*20),(274,262,b*4),(262,278,-b*18),(240,304,-b*22),(200,314,-b*22),(150,316,0),(90,320,0)]
    return np.array(Z+TR_+R+bow+back_,float)
if __name__=='__main__':
    print('real: whole',RW); print(RS)
    for d,x,b in itertools.product((1,-1),(0,1,-1),(1,-1)):
        s=sig(F(d,x,b),E_); print(d,x,b,'whole',nm(jones(F(d,x,b,1))[2]),same(s,RS),s[2])
