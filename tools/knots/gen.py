import math, json, sys
W,H=220,150
SIZE={}
def spline(pts, n=14):
    out=[]
    P=[pts[0]]+pts+[pts[-1]]
    for i in range(1,len(P)-2):
        p0,p1,p2,p3=P[i-1],P[i],P[i+1],P[i+2]
        for k in range(n):
            t=k/n
            out.append(tuple(0.5*((2*p1[d])+(-p0[d]+p2[d])*t+(2*p0[d]-5*p1[d]+4*p2[d]-p3[d])*t*t+(-p0[d]+3*p1[d]-3*p2[d]+p3[d])*t**3) for d in (0,1)))
    out.append(pts[-1]); return out
def inter(a,b,c,d):
    def cr(o,p,q): return (p[0]-o[0])*(q[1]-o[1])-(p[1]-o[1])*(q[0]-o[0])
    d1=cr(c,d,a);d2=cr(c,d,b);d3=cr(a,b,c);d4=cr(a,b,d)
    return d1*d2<0 and d3*d4<0
ROPE="#E8913A"; ROPE2="#3F8FBF"; POLE="#8A5A2B"
def build(knot):
    """knot: list of layers. layer = dict(kind='rope', ropes=[(pts,color)], cross='OU..') or dict(kind='pole', a,b) or dict(kind='plain', pts,color)"""
    strokes=[]; info=[]
    for L in knot:
        if L['kind']=='pole':
            strokes.append(dict(p=[L['a'],L['b']],c=POLE,w=L.get('w',26),case=False))
        elif L['kind']=='plain':
            strokes.append(dict(p=spline(L['pts']),c=L.get('color',ROPE),w=7,case=False,dash=L.get('dash',False)))
        else:
            polys=[(spline(p),c) for p,c in L['ropes']]
            # visits: traverse each rope in order
            segs=[(ri,i) for ri,(pl,_) in enumerate(polys) for i in range(len(pl)-1)]
            crosses={} # key (ri,i,rj,j)
            visits=[]
            for ri,(pl,_) in enumerate(polys):
                for i in range(len(pl)-1):
                    for rj,(ql,_) in enumerate(polys):
                        for j in range(len(ql)-1):
                            if ri==rj and abs(i-j)<3: continue
                            if inter(pl[i],pl[i+1],ql[j],ql[j+1]):
                                visits.append((ri,i,rj,j))
            spec=L['cross']; over=[]; decided={}
            for n,(ri,i,rj,j) in enumerate(visits):
                key=frozenset([(ri,i),(rj,j)])
                if key in decided:
                    o = decided[key]!=(ri,i)
                    # the other strand was over -> this is under
                    isover = decided[key]==(ri,i)
                else:
                    ch=spec[len(decided)] if len(decided)<len(spec) else 'U'
                    isover = ch=='O'
                    decided[key]=(ri,i) if isover else (rj,j)
                info.append((n,ri,i,isover,polys[ri][0][i]))
            for pl,c in polys: strokes.append(dict(p=pl,c=c,w=7,case=False))
            for key,(ri,i) in decided.items():
                pl,c=polys[ri]; a=max(0,i-3); b=min(len(pl)-1,i+4)
                strokes.append(dict(p=pl[a:b+1],c=c,w=7,case=True,cc=L.get('case','#FBF3E2')))
            L['_n']=len(decided)
    return strokes,info
def svg(strokes,info=None,label=True,H=150):
    s=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W*2}" height="{H*2}"><rect width="{W}" height="{H}" fill="#FBF3E2"/>'
    for st in strokes:
        d="M"+" L".join(f"{x:.1f},{y:.1f}" for x,y in st['p'])
        cap='butt' if st['case'] else 'round'
        if st['case']: s+=f'<path d="{d}" fill="none" stroke="{st.get('cc','#FBF3E2')}" stroke-width="{st["w"]+4}" stroke-linecap="butt"/>'
        da=' stroke-dasharray="3 5"' if st.get('dash') else ''
        s+=f'<path d="{d}" fill="none" stroke="{st["c"]}" stroke-width="{st["w"]}" stroke-linecap="round" stroke-linejoin="round"{da}/>'
    return s+'</svg>'
