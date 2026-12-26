"""python3 four.py: all bowline-like loops with the collar round the loop side ("anti-bowlines"): direction through the small loop, collar in front/behind first, exit of the free end. Which are unknotted as a whole (folds only)?"""
from ph158 import *
import itertools
def rope(d,l,t,whole=1):
    s=d; Q=[(840,1980,0),(780,1560,20),(800,1420,0),(810,1240,0),(790,1090,0),(690,1020,0),(585,1060,0),(530,1150,0),(525,1300,0),(530,1410,0),(650,1510,0),(780,1560,-20),(920,1500,0),(950,1440,0),(955,1240,0),(958,1090,0),(945,700,0),(740,225,0),(400,700,0)]
    k=40
    Q+=[(560,1050,-k*s),(680,1070,0),(790,1090,k*s),(957,1090,k*l),(1040,1160,0),(955,1240,-k*l),(810,1240,k*s),(680,1200,0),(530,1150,-k*s),(300,1110,0)]
    Q+=[(215,1270,0),(300,1400,0),(530,1410,-k*s),(680,1415,0),(805,1420,k*s),(950,1440,k*t),(1380,1420,0),(1700,1420,0)] if whole else [(60,1200,0)]
    return Q
def J(p): return nm(jones(np.array(p,float)*[.2,.2,1])[2])
if __name__=='__main__':
    print('photo =',J(rope(1,-1,1,0)),J(rope(1,-1,1)))
    for d,l,t in itertools.product((1,-1),repeat=3):
        w=J(rope(d,l,t)); print('up' if d>0 else 'down','collar first','in front' if l>0 else 'behind','| end leaves','in front' if t>0 else 'behind','| whole',w,'UNKNOT' if w==[(0,-1),(1,-1)] else '','| not slipped',J(rope(d,l,t,0)))
