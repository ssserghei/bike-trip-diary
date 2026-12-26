from easy import *
from check import jones
# photo 158, y flipped as in the image frame; z>0 is towards the viewer; end = the tip of the bow (as if pulled through)
O,U=20,-20
P=[(840,1980,0),(780,1560,O),(800,1420,0),(810,1240,U),(790,1090,U),(690,1020,0),(585,1060,O),(530,1150,O),(525,1300,O),(530,1410,O),(650,1510,0),(780,1560,U),(920,1500,0),(950,1440,U),(955,1240,U),(958,1090,O),(945,700,0),(740,225,0),(400,700,0),(560,1050,U),(790,1090,O),(957,1090,U),(1040,1160,0),(955,1240,O),(810,1240,O),(530,1150,U),(300,1110,0),(60,1200,0)]
def nm(d): k=sorted(d); return [(round(v-k[0],1),d[v]) for v in k]
ph=np.array(P,float)*[.2,.2,1]
a3=bld(A3,'UOOOUUUOOOUU OOUO UUO OUU',k1); m=a3.marks
full=a3.p; t=len(G1+IN); 
i=max(range(m[k1],len(full)),key=lambda j:full[j][0]); cut=full[:i+1]
beh=lambda p:p*[-1,1,-1]
for n,p in (('photo',ph),('sheet',cut),('sheet from behind',beh(cut)),('photo mirrored',ph*[-1,1,1])): r=jones(p); print(n,r[0],nm(r[2]))
