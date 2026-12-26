"""Slipped bowline and Kalmyk loop side by side: the same small loop, the free end goes round the long part or round the big loop's own side."""
from kal import *
import bow
BM=[(380-x,y) for x,y in bow.S]; SGB=bow.SG
NIP=BM[:3]+[(228,214),(242,186),(231,157),(196,146)]+BM[7:12]+[(256,214),(274,176),(270,128)]; TREE_=[(248,86),(228,60),(190,46),(152,60),(132,86)]; HB=NIP+TREE_+[(122,116),(134,142),(162,146)]; k=len(NIP)
BW=HB+BM[23:35]+[(206,194),(199,172),(197,150),(196,120),(205,106),(214,118),(215,150),(222,172),(238,190),(266,202),(296,228),(322,268)]
SB='OUUUOOOUOUU UOUOOUUOO'
KW=HB+[(176,160),(190,186),(208,204),(236,208),(262,208),(292,208),(302,196),(290,186),(262,187),(234,187),(210,178),(200,150),(198,120),(207,106),(216,118),(216,150),(223,164),(242,170),(272,170),(306,168),(332,184),(346,214)]
SK_='UOOOUUUOUOO OUOUUOOUU'
def full(P,n): return P[:n]
if __name__=='__main__':
    b=bld(BW,SB,k); q=bld(KW,SK_,k); print(report([b]),report([q]))
    # the ends pulled through whole
    be=bld(BM,SGB,15); ke_=bld(KW[:len(HB)+13],'UOOUUOUO OUOUUO',k)
    J=lambda P:norm(jones(P)[2])
    p=ke_.p; m=ke_.marks; leg=p[:m[14]+1][::-1]; wi=p[m[len(HB)-2]:]; Kp=np.vstack([leg,[[190,345,0],[60,346,0],[59,150,0]],wi]); Kp=Kp*[-1,1,-1]+[380,0,0]
    print('bowline',J(be.p)); print('kalmyk with the two ends of the small loop swapped',J(Kp)); print('kalmyk itself',J(ke_.p))
    ims=[picture([(a,0,len(a.p)-1,None)],box=BOX,size=(960,720),bg=ground,poles=[T]) for a in (b,q)]
    s=Image.new('RGB',(1920,720)); [s.paste(m_,(i*960,0)) for i,m_ in enumerate(ims)]; s.save('k.png')
