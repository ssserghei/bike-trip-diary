from pist import *
import io,contextlib
def ext(x,n,far=(372,300,20)):
    p=x.p; a=p[0]; S=np.array([[a[0]+.1,a[1]+130,a[2]+.3]]); t=np.linspace(0,abs(n)*2*math.pi,max(2,abs(n)*24)); sg=np.sign(n) or 1
    W=[[*far],[a[0]+40,345,0]]+[[a[0]+40*math.cos(u),345+u*6,sg*40*math.sin(u)] for u in t]+[[300,445,3],[520,446,200],[191,101,203],[190,100,-200],[520,440,-210],[640,447,-190]]
    return np.vstack([S,p,W])
def sig(x):
    o=[]
    for n in (-2,-1,0,1,2):
        d=jones(ext(x,n))[2]; k=sorted(d); o.append(tuple((round(v-k[0]),int(d[v])) for v in k))
    return o
if __name__=='__main__':
    REF=sig(build(P4[:-7]+[(330,226),(370,226)],'OUO OUO U OOUU OUU'))
    TB=S_+TR+[(124,122)]
    # X: ring drawn to the left of the long part, the free end leaves lower than the first pass of w0
    X=TB+[(150,150),(180,180),(208,206),(240,222),(268,218),(276,198),(262,180),(240,176),(200,174),(166,178),(148,205),(148,246),(166,270),(200,274),(240,272),(272,268),(276,252),(262,246),(240,245),(200,246),(148,250),(110,250),(98,234),(112,224),(148,222)]
    sgn=dict(tail_low='')
    E1=X+[(200,200),(240,199),(300,199),(330,205),(372,215)]
    print(len(X))
    import itertools
    def tryit(P,sg):
        try: return build(P,sg)
        except AssertionError as e: print(str(e)[:900]); 
    a=tryit(E1,'UOOUU UUUUOOOOOUUUOOO')
    print(sig(a)==REF); show([start(),a]); [print(u,v) for u,v in zip(sig(a),REF)]
