import sys; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools'); sys.argv=['x']
import dartsnap7 as D
vm,s=D.load(); R=s.refs
S=[o.x for o in R if o is not None and o.k=='String' and isinstance(o.x,str)]
print([x for x in S if x.startswith('assets/')])
print([x for x in S if ('isRecommend' in x or 'starTemp' in x) ][:5])
cl={}
for r in R:
    if r is not None and r.k=='Class' and r.x and r.f: cl[r.x[0]]=str(R[r.f[0]].x)
for o in R:
    if o is not None and o.k[0]=='I' and o.k[1:].isdigit() and cl.get(int(o.k[1:])) in('CookTypeItem','TargetModel'): print(cl[int(o.k[1:])],o.f)
