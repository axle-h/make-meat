import sys,struct; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools')
sys.argv=['x']
import dartsnap7 as D
vm,s=D.load(); pool=s.refs[[c for c in s.cl if s.nm(c[0])=='ObjectPool'][0][2]].x
def dbl(base,off):  # r5+base (untagging bias included), entries 4 bytes, two immediates
    i=(base+off-7)//4; a,b=pool[i],pool[i+1]
    return (a,b,struct.unpack('<d',struct.pack('<II',a[1]&0xffffffff,b[1]&0xffffffff))[0] if a[0]==b[0]=='imm' else None)
for b,o in((0x15403,0x2bc),(0x15403,0x2c4),(0x15403,0x2cc),(0x8803,0xec)):
    for bias in(0,4): print(hex(b),hex(o),bias,dbl(b+bias,o))
