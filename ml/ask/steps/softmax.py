import numpy as np,numba as nb
@nb.njit(parallel=True,fastmath=True)
def fwd(ptr,ix,v,W,b,O):
    for i in nb.prange(len(ptr)-1):
        o=O[i]; o[:]=b
        for k in range(ptr[i],ptr[i+1]): 
            w=W[ix[k]]; x=v[k]
            for c in range(o.shape[0]): o[c]+=x*w[c]
@nb.njit(parallel=True,fastmath=True)
def back(ptr,ix,v,E,D,T):
    n=len(ptr)-1; C=E.shape[1]; G=np.zeros((T,D,C),np.float32)
    for t in nb.prange(T):
        g=G[t]
        for i in range(n*t//T,n*(t+1)//T):
            e=E[i]
            for k in range(ptr[i],ptr[i+1]):
                w=g[ix[k]]; x=v[k]
                for c in range(C): w[c]+=x*e[c]
    return G.sum(0) if T>1 else G[0]
def sm(F): F=F-F.max(1,keepdims=True); E=np.exp(F); return E/E.sum(1,keepdims=True)
def fit(X,Q,w,lam,it=100,W0=None,T=2,verbose=False):
    """소프트맥스 회귀. Q: 정답 확률, w: 줄 무게. L-BFGS(기억 8)."""
    ptr,ix,v=X.indptr.astype(np.int64),X.indices.astype(np.int32),X.data.astype(np.float32); D,C=X.shape[1],Q.shape[1]; w=(w/w.sum()).astype(np.float32)[:,None]
    O=np.zeros((X.shape[0],C),np.float32)
    def f(z):
        W,b=z[:-1],z[-1]; fwd(ptr,ix,v,W,b,O); M=O.max(1,keepdims=True); E=np.exp(O-M); Z=E.sum(1,keepdims=True); P=E/Z
        l=float((w*(Q*(np.log(Z)+M-O))).sum())+lam/2*float((W*W).sum()); e=(P-Q)*w; g=np.empty_like(z); g[:-1]=back(ptr,ix,v,e,D,T)+lam*W; g[-1]=e.sum(0); return l,g
    z=np.zeros((D+1,C),np.float32) if W0 is None else W0.copy(); l,g=f(z); S=[];Y=[];
    for t in range(it):
        q=g.copy(); al=[]
        for s,yy in zip(reversed(S),reversed(Y)): r=1/float((s*yy).sum()); a=r*float((s*q).sum()); q-=a*yy; al.append((a,r))
        if S: q*=float((S[-1]*Y[-1]).sum())/float((Y[-1]*Y[-1]).sum())
        else: q*=1/np.sqrt(float((g*g).sum()))
        for (a,r),s,yy in zip(reversed(al),S,Y): q+=(a-r*float((yy*q).sum()))*s
        d=-q; gd=float((g*d).sum()); st=1.
        while True:
            z2=z+st*d; l2,g2=f(z2)
            if l2<=l+1e-4*st*gd or st<1e-6: break
            st*=.4
        s,yy=z2-z,g2-g
        if float((s*yy).sum())>1e-12: S.append(s);Y.append(yy)
        if len(S)>8: S.pop(0);Y.pop(0)
        dl=l-l2; z,l,g=z2,l2,g2
        if verbose and t%20==0: print(t,l)
        if dl<1e-6*max(1,abs(l)) : break
    return z[:-1],z[-1]
def predict(X,W,b): return X@W+b
