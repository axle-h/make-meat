import sys; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools')
import dartsnap7 as D
o=D.Snap.fill
def fill(s,cid,can,a,b,ex):
    k=s.nm(cid)
    if not s.vm and k in('Class','PatchClass','TypeParameters','ClosureData','Field','Script','Library','Closure','Function','TypeArguments','Type','TypeParameter','FunctionType','RecordType','Record'):
        q=s.p
        try: o(s,cid,can,a,b,ex)
        finally:
            print('==',k,hex(q-s.base))
            for i in list(range(a,min(a+4,b)))+list(range(max(a+4,b-3),b)):
                x=s.refs[i]; print('  ',x.x,[ (s.refs[r].k, s.refs[r].x if s.refs[r].k in('String','int') else '') if r<len(s.refs) else r for r in (x.f or [])[:8]])
        return
    o(s,cid,can,a,b,ex)
D.Snap.fill=fill
try: D.load()
except Exception as e: print(str(e)[:200])
