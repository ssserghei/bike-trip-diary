"""Bowline by Serghei's way: key loop, bight of the long part pulled through it, the end from the left into the bight, jerk."""
from bow import *
import bow
BIGHT=[(130,330),(150,292),(182,262),(214,250),(252,250),(290,250),(322,246),(336,222),(322,198),(290,192),(252,190),(222,186),(205,170),(212,146),(238,132),(270,140),(290,172),(292,235),(264,276),(228,268),(212,232),(218,190),(238,148)]
TREE=[(256,112),(248,86),(228,60),(190,46),(152,60),(134,84)]
END=[(122,122),(130,170),(168,206),(214,219),(290,219),(336,221),(376,222)]
HANG=[(122,122),(118,170),(110,216)]
P3=BIGHT+TREE+HANG; P4=BIGHT+TREE+END
SG3='UOOUOUUOOU'; SG4='UOOOUO UUU OUOU OOU'
def loose(P,sg,it=30):
    a=len(BIGHT); q=smooth(P,sg,a+1,a+5); return q,relax([q],it=it)[0]
if __name__=='__main__':
    q,a=loose(P4,SG4); print(report([a]))
    out=[a]
    g=a; 
    for n in (150,500,1500):
        h=q.copy(); m=len(BIGHT); h.pin={0,len(h.p)-1}|set(range(h.marks[m+2],h.marks[m+4]+1)); out.append(relax([h],it=n)[0])
    from concurrent.futures import ThreadPoolExecutor
    ims=list(ThreadPoolExecutor(4).map(lambda t:picture([(t,0,len(t.p)-1,None)],box=BOX,size=(720,540),bg=ground,poles=[T]),out))
    s=Image.new('RGB',(1440,1080))
    for i,m in enumerate(ims): s.paste(m,(i%2*720,i//2*540))
    s.save('k.png')
