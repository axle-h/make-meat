import sys,struct,pickle,os,re; S='/tmp/claude-1000/s/482089740469/scratchpad'; sys.path.insert(0,S+'/tools')
import dartsnap7 as D
from capstone import *
vm,s=D.load(); R=s.refs
def desc(r,d=0):
    if r>=len(R): return '?%d'%r
    o=R[r]
    if o is None: return 'null'
    if o.k.startswith('base'): return {'base0':'null','base9':'true','base10':'false','base3':'[]'}.get(o.k,o.k)
    if o.k=='String': return repr(o.x)
    if o.k in('int','Double'): return f'{o.k}:{o.x}'
    if o.k=='Function': return 'fn:'+fname(o)
    if o.k=='Class': return 'class:'+str(R[o.f[0]].x)
    if o.k=='Field': return 'field:'+str(R[o.f[0]].x)
    if o.k in('Array','ImmutableArray','GrowableObjectArray','ConstMap','ConstSet') and d<3:
        return o.k+'['+', '.join(desc(x,d+1) for x in (o.f or [])[:60])+']'
    if o.k=='UnlinkedCall': return 'call:'+desc(o.f[0])
    if o.k=='Type': return 'Type'
    if o.k=='Closure': return 'closure('+desc(o.f[3])+')'
    if o.k[0]=='I' and o.k[1:].isdigit(): 
        c=cls.get(int(o.k[1:])); return 'inst:'+(cname(c) if c else o.k)+('('+', '.join((desc(x,d+1) if not isinstance(x,tuple) else hex(x[1])) for x in o.f[:12])+')' if d<3 else '')
    return o.k
def cname(c): return str(R[c.f[0]].x)
def owner(o):
    w=R[o.f[1]]
    while w.k=='PatchClass': w=R[w.f[0]]
    return w
def fname(o):
    n=str(R[o.f[0]].x); w=owner(o)
    if n=='<anonymous closure>' or w.k=='Function' or R[o.f[3]].k=='ClosureData':
        dd=R[o.f[3]]
        if dd.k=='ClosureData': return fname(R[dd.f[0]])+'.'+n
    return (cname(w) if w.k=='Class' else w.k)+'.'+n
def lib(o):
    w=owner(o)
    return str(R[R[w.f[7]].f[1]].x) if w.k=='Class' and R[w.f[7]].k=='Library' else '?'
cls={}
for r in R:
    if r is not None and r.k=='Class' and r.x and r.f: cls[r.x[0]]=r
o=s.base+(s.len+4+63)//64*64+s.ito+12
hd=struct.unpack('<4I',s.d[o:o+16])
if hd[1]!=s.itl:
    o=s.base+(s.len+63)//64*64+s.ito+12; hd=struct.unpack('<4I',s.d[o:o+16])
assert hd[1]==s.itl,(hd,s.itl)
N=hd[1]; FEC=hd[2]; ent=[struct.unpack('<I',s.d[o+16+8*i:o+20+8*i])[0] for i in range(N)]
code=[c for c in s.cl if s.nm(c[0])=='Code'][0]
nm={}; fnlib={}
for i in range(FEC,N):
    c=R[code[2]+i-FEC]; w=R[c.f[0]] if c.f[0]<len(R) else None
    if w is None: continue
    if w.k=='Function': nm[i]=fname(w); fnlib[i]=lib(w)
    elif w.k=='Class': nm[i]='alloc:'+cname(w)
    else: nm[i]=w.k
for f in R:
    if f is not None and f.k=='Function' and f.x and f.x[0]>0 and f.x[0]-1<N:
        i=f.x[0]-1; nm[i]=fname(f); fnlib[i]=lib(f)
pool=R[[c for c in s.cl if s.nm(c[0])=='ObjectPool'][0][2]].x
def pd(off):
    i=(off-POFF)//4
    if not 0<=i<len(pool): return '?'
    t,v=pool[i]; return desc(v) if t=='ref' else f'{t}:{v:#x}'
POFF=7
def find_base():
    best=None
    for b in range(0,256,4):
        n=sum(s.d[D.ISO_INSTR+b+e:D.ISO_INSTR+b+e+4]==bytes.fromhex('00482de9') for e in ent[200:1200])
        if best is None or n>best[0]: best=(n,b)
    return best
bn,B=find_base(); T=D.ISO_INSTR+B
at={T+e:i for i,e in enumerate(ent)}
md=Cs(CS_ARCH_ARM,CS_MODE_ARM); md.skipdata=True
def dis(i,raw=False):
    a=T+ent[i]; e=T+ent[i+1] if i+1<N else a+400; hi={}; out=[f'\n### [{i}] {nm.get(i)}  ({fnlib.get(i)}) {a:#x}..{e:#x}']
    for ins in md.disasm(s.d[a:e],a):
        m,op=ins.mnemonic,ins.op_str; c=''
        x=re.match(r'(\w+), r5, #(0x[0-9a-f]+|\d+)$',op)
        if m=='add' and x: hi[x[1]]=int(x[2],0); c=pd(hi[x[1]])
        x=re.match(r'(\w+), (\w+), #(0x[0-9a-f]+|\d+)$',op)
        if m=='add' and x and x[2]!='r5' and x[2] in hi: hi[x[1]]=hi[x[2]]+int(x[3],0)
        x=re.match(r'(\w+), \[(\w+)(?:, #(0x[0-9a-f]+|\d+))?\]$',op)
        if m=='ldr' and x:
            o=int(x[3] or '0',0)
            if x[2]=='r5': c=pd(o)
            elif x[2] in hi: c=pd(hi[x[2]]+o)
        if m!='add': 
            w=op.split(',')[0]
            if m[:3] in('ldr','mov','sub','and','orr'): hi.pop(w,None)
        if m.split('.')[0][:2] in('bl','b','bx') and op.startswith('#') and int(op[1:],16) in at: c='-> '+str(nm.get(at[int(op[1:],16)]))
        out.append(f'{ins.address:x}: {m} {op}'+(f'   ; {c[:600]}' if c else ''))
    return '\n'.join(out)
if __name__=='__main__':
    if len(sys.argv)<2:
        print('fill end',hex(s.end),'declared',hex(s.len),'entries',N,'first with code',FEC,'pool',len(pool),'text base match',bn,'of 1000 at',B)
        from collections import Counter
        print(Counter(v for v in fnlib.values() if 'AIBBQ' in v))
        for i in sorted(fnlib):
            if 'command.dart' in fnlib[i] or 'device_bind' in fnlib[i] or 'application.dart' in fnlib[i] or 'temperature_model' in fnlib[i]: print(i,nm[i],(ent[i+1]-ent[i]) if i+1<N else '')
    else:
        for p in sys.argv[1:]:
            for i in sorted(nm):
                if (p.isdigit() and i==int(p)) or (not p.isdigit() and re.search(p,fnlib.get(i,'')+'::'+str(nm[i]))): print(dis(i))
