from two import *
NP=[(262,335),(250,308),(240,282),(250,240),(256,200),(268,166),(298,150),(332,168),(346,218),(334,266),(296,290),(256,290),(232,268),(220,220),(222,170),(248,132)]
LEFT=[(122,116),(130,150),(160,172)]
CORE=[(220,176),(262,178),(300,182),(312,192),(298,202),(256,202),(216,202),(186,204),(176,212),(188,220),(218,220),(256,220),(300,219)]
KE=NP+TREE_+LEFT+CORE+[(345,218),(385,216)]
kk=len(NP)
if __name__=='__main__':
    ke_=bld(KW[:len(HB)+13],'UOOUUOUO OUOUUO',k); fl=lambda p:p*[-1,1,-1]+[380,0,0]; J=lambda p:norm(jones(p)[2])
    be=bld(BM,SGB,15); R={'kalmyk front':J(ke_.p),'kalmyk back':J(fl(ke_.p)),'bowline front':J(be.p),'bowline back':J(fl(be.p))}
    mr=lambda d:[(d[-1][0]-a,b) for a,b in d[::-1]]
    try: bld(KE,'O',kk)
    except AssertionError as x: print(x)
    # S: X, rim left lower..upper (A, out, in), rim right (A), X again, leg (A, out, in);  W: leg, rim, rim, leg, leg, rim, rim right
    for X in 'OU':
        for o in 'OU':
            i=lambda c:'O' if c=='U' else 'U'; win='O'; rin='O'; rout='U'; a=i(o)
            sg=X+i('U')+i(rout)+i(rin)+i('O')+i(X)+i(a)+i(o)+i(win)+win+rin+rout+o+a+'U'+'O'
            q=bld(KE,sg,kk); j=J(q.p); print('X',X,'out',o,sg,j,[n_ for n_,v in R.items() if [(x,abs(y)) for x,y in v] in ([(x,abs(y)) for x,y in j],[(x,abs(y)) for x,y in mr(j)])])
    q=bld(KE,'UOOUUOOUUOOUOUUO',kk); mi=lambda p:p*[-1,1,1]+[380,0,0]
    for nm,p in (('mine',q.p),('mine mirrored',mi(q.p)),('kalmyk',ke_.p)): print(nm,J(p),J(fl(p)))
    picture([(q,0,len(q.p)-1,None)],box=BOX,size=(960,720),bg=ground,poles=[T]).save('k.png')
