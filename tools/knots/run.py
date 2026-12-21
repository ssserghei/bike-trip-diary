import sys
from gen import *
from knots import K
name=sys.argv[1]
st,info=build(K[name])
print(name,[ (n,io,round(p[0]),round(p[1])) for n,ri,i,io,p in info])
import knots
open(f'{name}.svg','w').write(svg(st,H=getattr(knots,'HEIGHT',{}).get(name,150)))
