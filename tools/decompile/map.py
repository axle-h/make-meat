import sys,struct,pickle; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools')
import dartsnap as D
vm,s=D.load(); R=s.refs
print('objects',s.no,'fill end',hex(s.end),'declared len',hex(s.len))
img=s.base+(s.len+63)//64*64 if s.len%64 else s.base+s.len
if s.d[s.base:s.base+4]!=b'\xf5\xf5\xdc\xdc': print('bad')
hits=[]
for cand in (img,s.base+(s.len+4+63)//64*64):
    o=cand+s.ito+16; h=struct.unpack('<4I',s.d[o:o+16]); print(hex(cand),h,s.itl); hits.append((o,h))
o,h=[x for x in hits if x[1][1]==s.itl][0]
ent=[struct.unpack('<2I',s.d[o+16+8*i:o+24+8*i])[0] for i in range(h[1])]
print('entries',ent[:5],ent[-1])
P=[c for c in s.cl if s.nm(c[0])=='ObjectPool'][0]; pool=R[P[2]].x; print('pool',len(pool))
pickle.dump(None,open('/dev/null','wb'))
