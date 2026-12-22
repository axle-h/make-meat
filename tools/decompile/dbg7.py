import sys; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools')
import dartsnap7 as D
o=D.Snap.alloc
def alloc(s,cid,can):
    q=s.p; n0=len(s.refs)
    try: o(s,cid,can)
    finally: print(hex(q-s.base),s.nm(cid),'can',can,len(s.refs)-n0,'->',hex(s.p-s.base),flush=True)
D.Snap.alloc=alloc
i=D.Snap.__init__
try:
    vm=D.Snap(D.VM_DATA,None,True); print('VM OK')
except Exception as e: print(repr(e)[:300])
