"""Step 4 of the slipped bowline: the folded free end goes through the new loop."""
from key import *
FOLD=[(122,122),(130,168),(168,200),(214,210),(290,212),(336,210),(372,206),(406,200),(428,220),(406,241),(372,236),(336,234),(290,236),(214,238),(150,236),(92,226)]
def folded():
    m=len(BIGHT); q=smooth(BIGHT+TREE+FOLD,'UOOOOUO UUUU OUUOU OOU UOO',m+1,m+5); a=relax([q],it=30)[0]
    h=q.copy(); k=q.marks[m+14]; h.pin={0,len(h.p)-1}|set(range(h.marks[m+2],h.marks[m+4]+1))|set(range(k-4,k+5))
    return a,a.marks[m+9],relax([h],it=150)[0]
