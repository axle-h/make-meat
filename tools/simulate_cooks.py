# /// script
# requires-python = ">=3.10"
# dependencies = ["numpy"]
# ///
"""Feasibility test behind the "Estimating" section of PLAN.md. Takes under a minute.

uv run tools/simulate_cooks.py

Simulates 24 cooks by radial heat conduction, rounds readings to 1 °C, then compares a fitted
model with a straight line. Known flaw: no evaporation at the surface, so carry-over is far too
high. The made-up meat also follows nearly the same physics as the model, so errors look too good.
"""
import numpy as np
N=24; x=np.linspace(0,1,N+1); dx=1/N; dt=.15*dx*dx
def run(u0,n,Bi,env,steps):
    "vectorised over cases; explicit finite-volume radial conduction; returns core series + all profiles every 20 steps"
    u=u0.copy(); f=(x[:-1]+x[1:])/2; A=f[None]**n[:,None]
    e=np.r_[0,f,1]; V=(e[1:][None]**(n[:,None]+1)-e[:-1][None]**(n[:,None]+1))/(n[:,None]+1)
    out=[]
    for k in range(steps):
        if k%20==0: out.append(u.copy())
        q=A*(u[:,1:]-u[:,:-1])/dx; d=np.zeros_like(u); d[:,:-1]+=q; d[:,1:]-=q; d[:,-1]+=Bi*(env-u[:,-1])
        u=u+dt*d/V
    return np.array(out)   # time,case,node
DT=20*dt
Bis=np.array([1.,2,3.5,6,10]); effs=np.array([.55,.7,.85,1.])
m=np.full(len(Bis),2.); U=run(np.zeros((len(Bis),N+1)),m,Bis,np.ones(len(Bis)),13000); core=U[:,:,0]; T=np.arange(len(core))*DT
rng=np.random.default_rng(1); rows=[]
for case in range(24):
    n=rng.uniform(.8,2); Bi=rng.uniform(1.2,6); eff=rng.uniform(.55,.95); tau=rng.uniform(4,16)*3600   # R^2/alpha, s
    oven=rng.choice([140,160,180,200]); T0=rng.uniform(4,12); target=rng.choice([54,60,70,74]); env=T0+eff*(oven-T0)
    P=T0+(env-T0)*run(np.zeros((1,N+1)),np.array([n]),np.array([Bi]),np.ones(1),13000)[:,0]; tt=T*tau
    room=20; rb=Bi*.35
    # true pull so that peak==target: bisect on pull index
    def peak(i): return run(P[i][None],np.array([n]),np.array([rb]),np.array([room]),5000)[:,0,0].max()
    hi=np.argmax(P[:,0]>=target) or len(P)-1; lo=0
    while hi-lo>3:
        mid=(lo+hi)//2
        if peak(mid)<target: lo=mid
        else: hi=mid
    pull=hi; tp=tt[pull]
    for frac in(.5,.7,.85,.95):
        now=frac*tp; ts=np.arange(0,now,30.); obs=np.round(np.interp(ts,tt,P[:,0])+rng.normal(0,.2,len(ts))); 
        best=(1e18,)
        cand=[]
        for b in range(len(Bis)):
            for e in effs:
                for ta in np.geomspace(2,30,60)*3600:
                    s=np.mean((T0+e*(oven-T0)*np.interp(ts/ta,T,core[:,b])-obs)**2); cand.append((s,b,e,ta))
        cand.sort(); preds=[]
        for s,b,e,ta in cand[:4]:
            en=T0+e*(oven-T0); prof=T0+(en-T0)*U[:,b]; h2=np.argmax(prof[:,0]>=target) or len(prof)-1; l2=0
            while h2-l2>4:
                mid=(l2+h2)//2; pk=run(prof[mid][None],np.array([2.]),np.array([Bis[b]*.35]),np.array([room]),3500)[:,0,0].max()
                if pk<target: l2=mid
                else: h2=mid
            preds.append((h2*DT*ta,prof[h2,0]))
        eta=np.median([p[0] for p in preds]); pt=np.median([p[1] for p in preds])
        w=ts>now-900; sl=np.polyfit(ts[w],obs[w],1)[0]; lin=now+(target-obs[-1])/max(sl,1e-5)
        rows.append((frac,(eta-tp)/60,(lin-tp)/60,pt-P[pull,0],tp/60,target-P[pull,0]))
R=np.array(rows)
print('true cook min..max (min)',R[:,4].min().round(),R[:,4].max().round(),' true carry-over C: min/med/max',np.percentile(R[:,5],[0,50,100]).round(1))
for f in(.5,.7,.85,.95):
    r=R[R[:,0]==f]; print(f'{f:.0%} through: model |err| median/p90 min',np.percentile(abs(r[:,1]),[50,90]).round(1),' straight line to target',np.percentile(abs(r[:,2]),[50,90]).round(1),' pull-temp err C',np.percentile(abs(r[:,3]),[50,90]).round(1))
