import sys; sys.path.insert(0,'/tmp/claude-1000/s/482089740469/scratchpad/tools'); sys.argv=['x']
import dartsnap7 as D,re
vm,s=D.load(); R=s.refs
S=[o.x for o in R if o is not None and o.k=='String' and isinstance(o.x,str)]
print(sorted({m[1] for x in S if (m:=re.match(r'package:([^/]+)/',x))}))
print('URLS',sorted({x for x in S if re.search(r'https?://|\.com\b|\.cn\b',x)})[:60])
print('KEYWORDS',sorted({x for x in S if re.search(r'(?i)ota\b|firmware|dfu|calibrat|predict|estimat|remain|eta\b|manufacturer|rssi|usda|doneness|medium|rare|well.?done',x)})[:150])
print('UUIDish',sorted({x for x in S if re.fullmatch(r'(?i)[0-9a-f]{4}|[0-9a-f]{8}-.*',x)}))
print('CJK',sorted({x for x in S if re.search(r'[\u4e00-\u9fff]',x)})[:250])
