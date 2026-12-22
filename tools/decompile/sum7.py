# summary per function: strings, doubles, calls only
import re,sys
cur=None; pats=sys.argv[2:]
for l in open(sys.argv[1]):
    if l.startswith('###'): cur=any(p in l for p in pats); 
    if not cur: continue
    if l.startswith('###') or re.search(r"; (->(?! base0| alloc:_?(GrowableList|List))|'|Double|int:|fn:|field:)",l) or re.search(r'mov (lr|r\d+|ip), #0x[0-9a-f]{2,3}\b|movw|cmp (r\d+|ip), #|vcmp|vmul|vadd|vdiv',l): print(l.rstrip()[:200])
