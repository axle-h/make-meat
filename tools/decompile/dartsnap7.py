"""Read-only parser for Dart 3.11.1 product AOT armv7 snapshots."""
import re, struct, sys, pickle, resource
resource.setrlimit(resource.RLIMIT_AS,(2<<30,2<<30))  # a parse bug must not exhaust the machine
S='/tmp/claude-1000/s/482089740469/scratchpad'
so=open(S+'/v7/lib/armeabi-v7a/libapp.so','rb').read()
VM_DATA,ISO_DATA,ISO_INSTR=0x280,0x7580,0x2dedc0
src=open(S+'/dartsrc311/class_id.h').read(); src=re.sub(r'//.*','',src)
L={m[1]:m[2] for m in re.finditer(r'#define (\w+)\(V\)((?:.*\\\n)*.*\n)',src)}
def expand(n):
    out=[]
    for a,b in re.findall(r'(?:\b(V)\((\w+)\))|(?:\b(CLASS_LIST\w*)\(V\))',L[n]) and [(m[2],m[3]) for m in re.finditer(r'\b(V)\((\w+)\)|\b(CLASS_LIST\w*)\(V\)',L[n])]:
        out+= [a] if a else expand(b)
    return out
names=['Illegal','NativePointer','FreeListElement','ForwardingCorpse']+expand('CLASS_LIST')+['Ffi'+x for x in expand('CLASS_LIST_FFI')]
TD0=len(names); tds=expand('CLASS_LIST_TYPED_DATA') if 'DART_CLASS_LIST_TYPED_DATA' not in L else expand('DART_CLASS_LIST_TYPED_DATA')
for t in tds: names+=['TD_'+t,'TDView_'+t,'TDExt_'+t,'TDUn_'+t]
TD1=len(names)
names+=['ByteDataView','UnmodifiableByteDataView','ByteBuffer','Null','Dynamic','Void','Never']
NPRE=len(names); CID={n:i for i,n in enumerate(names)}
ESZ=dict(Int8=1,Uint8=1,Uint8Clamped=1,Int16=2,Uint16=2,Int32=4,Uint32=4,Int64=8,Uint64=8,Float32=4,Float64=8,Float32x4=16,Int32x4=16,Float64x2=16)
class Obj:
    __slots__=('k','f','x')
    def __init__(s,k): s.k=k; s.f=None; s.x=None
    def __repr__(s): return f'<{s.k} {s.f} {s.x}>'
FROMTO=dict(TypeParameters=(4,''),PatchClass=(2,''),FfiTrampolineData=(4,'4 1'),Script=(1,'4'),Library=(10,'4 2 1 1'),Namespace=(1,''),
 UnlinkedCall=(2,'1'),LibraryPrefix=(2,'2 1'),Type=(3,'u'),FunctionType=(6,'1 4 2'),RecordType=(4,'1'),TypeParameter=(3,'2 2 1'),
 Closure=(6,''),GrowableObjectArray=(3,''),RegExp=(6,'4 4 1'),WeakProperty=(2,''),ConstMap=(5,''),ConstSet=(5,''),LoadingUnit=(1,'4'),SubtypeTestCache=(1,'4 4'),Function=(4,'u 4'))
RO=('PcDescriptors','CodeSourceMap','CompressedStackMaps','String')
class Snap:
    def __init__(s,base,parent,is_vm):
        s.d=so; s.base=base; s.p=base+20+32
        s.len=struct.unpack('<q',so[base+4:base+12])[0]
        e=so.index(b'\0',s.p); s.p=e+1; s.vm=is_vm
        nb,no,nc,s.itl,s.ito=[s.u() for _ in range(5)]
        s.nb,s.no=nb,no
        s.refs=[None]+(parent.refs[1:nb+1] if parent else [Obj('base%d'%i) for i in range(nb)])
        if parent: assert len(parent.refs)-1==nb,(len(parent.refs)-1,nb)
        s.cl=[]
        for i in range(nc):
            t=s.r(); t&=0xffffffff; cid=t>>12; can=(t>>1)&1
            st=len(s.refs); s.cur=[cid,can,st,None,{}]; s.alloc(cid,can); s.cur[3]=len(s.refs); s.cl.append(s.cur)
        assert len(s.refs)-1==no,(len(s.refs)-1,no)
        for c in s.cl:
            q=s.p
            if '-v' in sys.argv: print(s.nm(c[0]),c[1],c[3]-c[2],{a:b for a,b in c[4].items() if a!='len'},hex(q-s.base),flush=True)
            s.fill(*c)
        s.end=s.p-base
    def u(s,m=128):
        r=sh=0
        while 1:
            b=s.d[s.p]; s.p+=1
            if b>127: return r|((b-m)<<sh) if b>=m else r+((b-m)<<sh)
            r|=b<<sh; sh+=7
    def r(s): return s.u(192)
    def b1(s): s.p+=1; return s.d[s.p-1]
    def ref(s):
        r=0
        while 1:
            b=s.d[s.p]; s.p+=1
            if b>127: b-=256
            r=b+(r<<7)
            if b<0: return r+128
    def misc(s,spec): return [s.u() if c=='u' else s.b1() if c=='1' else s.r() for c in spec.split()]
    def new(s,k,n): s.refs+=[Obj(k) for _ in range(n)]
    def nm(s,cid): return names[cid] if cid<NPRE else 'I%d'%cid
    def alloc(s,cid,can):
        k=s.nm(cid); ex=s.cur[4]
        if cid>=NPRE or k=='Instance' or k.startswith('Ffi') and k!='FfiTrampolineData':
            n=s.u(); ex['nfo']=s.r(); ex['sz']=s.r(); s.new(k,n); return
        if k=='Class':
            n=s.u(); ex['pre']=n
            for _ in range(n): o=Obj(k); o.x=[s.r()]; s.refs.append(o)
            s.new(k,s.u()); return
        if k=='Code':
            n=s.u(); ex['n']=n
            for _ in range(n): s.r(); s.new(k,1)
            for _ in range(s.u()): s.r(); s.new('DeferredCode',1)
            return
        if k in RO:
            n=s.u(); off=0
            img=s.base+(s.len+4+63)//64*64
            for _ in range(n):
                off+=s.u()<<3; o=Obj(k); q=img+off; tag,_hash,ln=struct.unpack('<III',s.d[q:q+12]); c=tag>>12
                if k=='String':
                    ln>>=1; kk=s.nm(c)
                    if ln>1<<20: raise Exception(f'implausible string length {ln} at {q:#x}')
                    if kk=='OneByteString': o.x=s.d[q+12:q+12+ln].decode('latin1')
                    elif kk=='TwoByteString': o.x=s.d[q+12:q+12+2*ln].decode('utf-16le','replace')
                    else: raise Exception(f'rodata cid {c} {kk} at {q:#x} off {off:#x}')
                elif s.nm(c)!=k: raise Exception(f'rodata cid {s.nm(c)} expected {k}')
                s.refs.append(o)
            if k=='String' and can:
                s.u(); first=s.u()
                for _ in range(n-first): s.u()
            return
        if k=='Mint':
            for _ in range(s.u()): o=Obj('int'); o.x=s.r(); s.refs.append(o)
            return
        if k in('TypeArguments','ObjectPool','PcDescriptors','CodeSourceMap','CompressedStackMaps','ExceptionHandlers','Record','DeltaEncodedTypedData','Array','ImmutableArray','WeakArray','String','Context') or k.startswith('TD_'):
            n=s.u()
            ex['len']=[s.u() for _ in range(n)]
            s.new(k,n)
        elif k in FROMTO or k in('ClosureData','Field','Double','Int32x4','Float32x4','Float64x2') or k.startswith('TDView') or 'ByteDataView' in k: 
            n=s.u(); s.new(k,n)
        else: raise Exception('alloc '+k)
        if can and not s.vm and k in('TypeArguments','Type','FunctionType','RecordType','TypeParameter','String'):
            s.u(); first=s.u()
            for _ in range(n-first): s.u()
    def fill(s,cid,can,a,b,ex):
        k=s.nm(cid); R=s.refs
        if cid>=NPRE or k=='Instance' or k.startswith('Ffi') and k!='FfiTrampolineData':
            bm=s.u()
            for i in range(a,b):
                f=[]
                for w in range(1,ex['nfo']):
                    if bm>>w&1: f.append(('raw',s.r()&0xffffffff))
                    else: f.append(s.ref())
                R[i].f=f
            return
        if k in RO: return
        for i in range(a,b):
            o=R[i]
            if 'len' in ex:
                q=s.p; v=s.u(); s.p=q; w=ex['len'][i-a]
                if v!=w and k not in('ExceptionHandlers','CompressedStackMaps','Record','DeltaEncodedTypedData'): raise Exception(f'DESYNC {k} item {i-a}/{b-a} fill={v} alloc={w} pos={s.p-s.base}')
            if k=='Class':
                o.f=[s.ref() for _ in range(13)]; c=s.r(); o.x=[c,s.r(),s.r(),s.r(),s.r(),s.r(),s.r()]
                if i<a+ex['pre'] : s.u()
                elif c<(1<<20): s.u()
            elif k=='Code':
                if i<a+ex['n']: o.x=s.u()
                o.f=[s.ref() for _ in range(6)]
            elif k=='ClosureData': o.f=[s.ref(),s.ref()]; o.x=s.u()
            elif k=='Field': o.f=[s.ref() for _ in range(4)]; o.x=s.r(); o.f.append(s.ref())
            elif k=='Double': o.x=struct.unpack('<d',struct.pack('<Q',s.r()&(2**64-1)))[0]
            elif k in('Int32x4','Float32x4','Float64x2'): o.x=s.d[s.p:s.p+16]; s.p+=16
            elif k=='TypeArguments': n=s.u(); s.r(); s.u(); s.ref(); o.f=[s.ref() for _ in range(n)]
            elif k=='ObjectPool':
                n=s.u(); o.x=[]
                for _ in range(n):
                    e=s.b1(); bh=e>>5; ty=e&15
                    if bh: o.x.append(('beh',bh))
                    elif ty==1: o.x.append(('ref',s.ref()))
                    elif ty==0: o.x.append(('imm',s.r()))
                    else: o.x.append(('nat',0))
            elif k in('PcDescriptors','CodeSourceMap'): n=s.u(); s.p+=n
            elif k=='CompressedStackMaps': n=s.u()>>2; s.p+=n
            elif k=='ExceptionHandlers':
                n=s.u()>>1; s.ref()
                for _ in range(n): s.r(); s.r(); s.p+=3
            elif k=='Record': n=s.u()&0xffff; o.f=[s.ref() for _ in range(n)]
            elif k=='DeltaEncodedTypedData': n=s.u()>>1; [s.u() for _ in range(n)]
            elif k in('Array','ImmutableArray'): n=s.u(); s.ref(); o.f=[s.ref() for _ in range(n)]
            elif k=='WeakArray': n=s.u(); o.f=[s.ref() for _ in range(n)]
            elif k=='String':
                e=s.u(); n=e>>1
                if e&1: o.x=s.d[s.p:s.p+2*n].decode('utf-16le','replace'); s.p+=2*n
                else: o.x=s.d[s.p:s.p+n].decode('latin1'); s.p+=n
            elif k.startswith('TD_'): n=s.u()*ESZ[k[3:]]; o.x=s.d[s.p:s.p+n]; s.p+=n
            elif k.startswith('TDView') or 'ByteDataView' in k: o.f=[s.ref() for _ in range(3)]
            elif k=='int': pass
            elif k in FROMTO:
                n,sp=FROMTO[k]; o.f=[s.ref() for _ in range(n)]; o.x=s.misc(sp)
            elif k=='Mint': pass
            else: raise Exception('fill '+k)
def load():
    vm=Snap(VM_DATA,None,True); return vm,Snap(ISO_DATA,vm,False)
if __name__=='__main__':
    sys.setrecursionlimit(10000)
    vm,iso=load()
    for n,x in(('vm',vm),('iso',iso)):
        print(n,'base',x.nb,'objects',x.no,'end',x.end,'declared',x.len,'itable',x.itl,x.ito)
        print('  ',[(x.nm(c[0]),c[3]-c[2]) for c in x.cl][:90])
