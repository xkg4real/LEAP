# 선생: KcELECTRA-base 앞 8층. 1~4층은 얼리고(한 번만 계산해 둔다) 5~8층과 머리를 우리 자료로 맞춘다.
#  python s3_teach.py cache          -> 4층 값을 파일로
#  python s3_teach.py run abcd       -> 작성자 하나씩 빼고 맞춘 뒤 자료와 새 문장에 점수를 붙인다 (all 은 네 파일 전부)
import sys,time,numpy as np; from bert import *
import os; from common import *; load=raw; os.makedirs(WORK,exist_ok=True); os.chdir(WORK)   # 중간 결과는 WORK 에 쓴다
R=load(); y=np.array([CODES.index(r[3]) for r in R]); W=np.array([r[0] for r in R]); C=len(CODES)
POOL=[l.rstrip('\n').split('\t') for f in ('mlm.tsv','rule.tsv') if os.path.exists(f) for l in open(f,encoding='utf-8')]
seen=set(); U=[]
for w,i,s in POOL:
    k=(w,s)
    if k in seen: continue
    seen.add(k); U.append((w,int(i),s))
tok=tokenizer('kcb'); BK=(8,12,16,22,30)
def enc(s): e=tok.encode(s).ids[:28]; return [1]+e+[2]
def buckets(E):
    b={T:[] for T in BK}
    for i,e in enumerate(E): b[next(T for T in BK if T>=len(e))].append(i)
    return b
def cache(E,tag):
    cfg,P=load_model('kcb',[0,1,2,3]); P=jax.tree.map(jnp.asarray,P); f=jax.jit(lambda P,X,M:encode(P,X,M,12)[0].astype(jnp.float16)); t0=time.time(); B=64
    for T,ix in buckets(E).items():
        np.save(f'h4/{tag}_{T}_ix.npy',np.array(ix,np.int64)); 
        o=np.lib.format.open_memmap(f'h4/{tag}_{T}.npy','w+',np.float16,(len(ix),T,768)); ln_=np.array([len(E[i]) for i in ix]); np.save(f'h4/{tag}_{T}_len.npy',ln_)
        for s in range(0,len(ix),B):
            X=np.zeros((B,T),np.int32); M=np.zeros((B,T),np.float32); M[:,0]=1; b=ix[s:s+B]
            for j,i in enumerate(b): X[j,:len(E[i])]=E[i]; M[j,:len(E[i])]=1
            o[s:s+len(b)]=np.asarray(f(P,X,M))[:len(b)]
        del o; print(tag,T,len(ix),round(time.time()-t0),flush=True)
def upper(P,x,M,key=None,rate=.1):
    ks=iter(jax.random.split(key,13)) if key is not None else iter([None]*13); B,T,D=x.shape; am=jnp.where(M[:,None,None,:]>0,0.,-1e9); x=x.astype(jnp.float32)
    for l in P:
        sp=lambda y:y.reshape(B,T,12,64).transpose(0,2,1,3); q,k,v=sp(x@l['q'].T+l['qb']),sp(x@l['k'].T+l['kb']),sp(x@l['v'].T+l['vb'])
        a=drop(jax.nn.softmax(q@k.transpose(0,1,3,2)/8.+am,-1),rate,next(ks)); y_=(a@v).transpose(0,2,1,3).reshape(B,T,D)@l['o'].T+l['ob']; x=ln(x+drop(y_,rate,next(ks)),l['g1'],l['b1'])
        y_=jax.nn.gelu(x@l['f'].T+l['fb'],approximate=False)@l['h'].T+l['hb']; x=ln(x+drop(y_,rate,next(ks)),l['g2'],l['b2'])
    return x
def logits(p,x,M,key=None):
    h=pool(upper(p['e'],x,M,key),M); h=h if key is None else drop(h,.2,jax.random.fold_in(key,5)); return h@p['W']+p['b']
def loss(p,x,M,Y,key): lp=jax.nn.log_softmax(logits(p,x,M,key)); t=jax.nn.one_hot(Y,C)*.95+.05/C; return -(lp*t).sum(-1).mean()
LR,HLR=6e-5,1e-3
@jax.jit
def step(p,m,v,t,fr,x,M,Y,key):
    l,g=jax.value_and_grad(loss)(p,x,M,Y,key); n=jnp.sqrt(sum((z**2).sum() for z in jax.tree.leaves(g))); g=jax.tree.map(lambda z:z*jnp.minimum(1,1/(n+1e-6)),g)
    m=jax.tree.map(lambda a,b:.9*a+.1*b,m,g); v=jax.tree.map(lambda a,b:.999*a+.001*b*b,v,g)
    up=lambda q,m,v,lr:q-lr*fr*((m/(1-.9**t))/(jnp.sqrt(v/(1-.999**t))+1e-8)+.01*q)
    return dict(e=jax.tree.map(lambda q,m,v:up(q,m,v,LR),p['e'],m['e'],v['e']),W=up(p['W'],m['W'],v['W'],HLR),b=up(p['b'],m['b'],v['b'],HLR)),m,v,l
ev=jax.jit(logits)
def openh(tag): return {T:(np.load(f'h4/{tag}_{T}_ix.npy'),np.load(f'h4/{tag}_{T}_len.npy'),np.load(f'h4/{tag}_{T}.npy',mmap_mode='r')) for T in BK}
def score(p,H,n,keep=None):
    o=np.zeros((n,C),np.float32); B=64
    for T,(ix,le,h) in H.items():
        rows=np.arange(len(ix)) if keep is None else np.where(keep[ix])[0]
        for s in range(0,len(rows),B):
            r=rows[s:s+B]; x=np.zeros((B,T,768),np.float16); x[:len(r)]=h[r]; M=np.zeros((B,T),np.float32); M[:,0]=1; M[:len(r)]=np.arange(T)[None]<le[r][:,None]
            o[ix[r]]=np.asarray(ev(p,x,M))[:len(r)]
    return o
def main(w,EP=int(os.environ.get('ASK_EP',7)),bs=32):
    H=openh('d'); tr=set(np.where(W!=w)[0]); cfg,P=load_model('kcb',[4,5,6,7]); rng=np.random.default_rng(3)
    p=dict(e=jax.tree.map(jnp.asarray,P['layers']),W=jnp.asarray(rng.normal(0,.02,(768,C)),jnp.float32),b=jnp.zeros(C)); del P; m=jax.tree.map(jnp.zeros_like,p); v=jax.tree.map(jnp.zeros_like,p)
    rows={T:np.array([j for j,i in enumerate(H[T][0]) if i in tr],int) for T in BK}; N=sum(int(np.ceil(len(r)/bs)) for r in rows.values())*EP; t=0; t0=time.time(); key=jax.random.PRNGKey(1)
    for ep in range(EP):
        bt=[]; L=[]
        for T,r in rows.items():
            r=rng.permutation(r)
            for s in range(0,len(r),bs):
                b=r[s:s+bs]
                if len(b)<bs: b=np.concatenate([b,rng.choice(r,bs-len(b))])
                bt.append((T,np.sort(b)))
        for k in rng.permutation(len(bt)):
            T,b=bt[k]; ix,le,h=H[T]; t+=1; M=(np.arange(T)[None]<le[b][:,None]).astype(np.float32); p,m,v,l=step(p,m,v,t,min(t/(.1*N),(N-t)/(.9*N)+1e-3),h[b],M,y[ix[b]],jax.random.fold_in(key,t)); L.append(float(l))
        msg=''
        if w!='all' and ep in(3,EP-1): o=score(p,H,len(R),W==w); te=W==w; msg=f'acc {(o[te].argmax(1)==y[te]).mean()*100:.1f}'
        print(w,'ep',ep+1,round(np.mean(L),3),msg,round(time.time()-t0),flush=True)
    np.save(f'oof/kcb_{w}_R.npy',score(p,H,len(R)))
    HU=openh('u'); keep=np.array([w not in u[0] for u in U]); np.save(f'oof/kcb_{w}_U.npy',score(p,HU,len(U),keep)); print(w,'done',round(time.time()-t0),flush=True)
if __name__=='__main__':
    os.makedirs('h4',exist_ok=True); os.makedirs('oof',exist_ok=True); print('U',len(U))
    if sys.argv[1]=='cache': cache([enc(r[2]) for r in R],'d'); cache([enc(u[2]) for u in U],'u')
    else:
        for w in (sys.argv[2:] ): main(w)
