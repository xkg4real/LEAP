# 네 파일의 문장에서 낱말 몇 개를 가리고 KcBERT 가 채우게 해 비슷한 새 문장을 만든다 (작성자 표시를 이어받는다)
import sys,time,re; from bert import *
import os; from common import *; load=raw; os.makedirs(WORK,exist_ok=True); os.chdir(WORK)   # 중간 결과는 WORK 에 쓴다
import collections
NP=int(sys.argv[1]); NS=int(sys.argv[2])
rng=np.random.default_rng(7); R=load(); d=HF+'/kcbert/'
v=[l for l in open(d+'vocab.txt',encoding='utf-8').read().split('\n')]; 
if v[-1]=='': v=v[:-1]
from tokenizers import Tokenizer,models,normalizers,pre_tokenizers
t=Tokenizer(models.WordPiece({x:i for i,x in enumerate(v)},unk_token='[UNK]',max_input_chars_per_word=100)); t.normalizer=normalizers.BertNormalizer(lowercase=False,strip_accents=False); t.pre_tokenizer=pre_tokenizers.BertPreTokenizer()
from safetensors.numpy import load_file; sd=load_file(d+'model.safetensors'); print([k for k in sd if 'cls' in k])
T1=dict(w=sd['cls.predictions.transform.dense.weight'],b=sd['cls.predictions.transform.dense.bias'],g=sd['cls.predictions.transform.LayerNorm.weight'] if 'cls.predictions.transform.LayerNorm.weight' in sd else sd['cls.predictions.transform.LayerNorm.gamma'],
        c=sd['cls.predictions.transform.LayerNorm.bias'] if 'cls.predictions.transform.LayerNorm.bias' in sd else sd['cls.predictions.transform.LayerNorm.beta'],d=sd['cls.predictions.bias'])
cfg,P=load_model('kcbert'); P=jax.tree.map(jnp.asarray,P); T1=jax.tree.map(jnp.asarray,T1)
ok=np.array([bool(re.fullmatch(r'(##)?[가-힣ㄱ-ㅎㅏ-ㅣa-z0-9]+',x)) for x in v]); bad=jnp.asarray(np.where(ok,0,-1e9),jnp.float32)
@jax.jit
def f(P,T1,X,M,pos):   # pos: B,K 가린 자리
    h,_=encode(P,X,M,12); h=jnp.take_along_axis(h,pos[...,None],1); h=jax.nn.gelu(h@T1['w'].T+T1['b'],approximate=False); h=ln(h,T1['g'],T1['c'])
    return h@P['word'].T+T1['d']+bad
jobs=[]
for i,r in enumerate(R):
    e=t.encode(r[2]).ids[:29]
    for _ in range(NP):
        q=list(e); n=len(q)
        if rng.random()<.35 and n<28: q.insert(int(rng.integers(0,n+1)),4); 
        if rng.random()<.2 and n>4: q.pop(int(rng.integers(0,len(q))))
        k=max(1,int(round(rng.uniform(.1,.45)*len(q)))); 
        for j in rng.permutation(len(q))[:k]: q[j]=4
        if 4 not in q: q[int(rng.integers(0,len(q)))]=4
        jobs.append((i,[2]+q+[3]))
jobs.sort(key=lambda x:len(x[1])); K=8; B=64; out=[]; t0=time.time()
for s in range(0,len(jobs),B):
    b=jobs[s:s+B]; L=next(z for z in (10,14,20,32) if z>=max(len(q) for _,q in b)); X=np.zeros((B,L),np.int32); M=np.zeros((B,L),np.float32); M[:,0]=1; pos=np.zeros((B,K),np.int32)
    ps=[]
    for j,(_,q) in enumerate(b): 
        X[j,:len(q)]=q; M[j,:len(q)]=1; p=[z for z,c in enumerate(q) if c==4][:K]; ps.append(p); pos[j,:len(p)]=p
    lg=np.array(jax.lax.top_k(f(P,T1,X,M,pos),30)[0]); ti=np.array(jax.lax.top_k(f(P,T1,X,M,pos),30)[1]) if s==0 else None
    if s==0: tk=jax.jit(lambda P,T1,X,M,pos:jax.lax.top_k(f(P,T1,X,M,pos),30))
    lg,ti=map(np.array,tk(P,T1,X,M,pos))
    pr=np.exp(lg-lg.max(-1,keepdims=True)); pr/=pr.sum(-1,keepdims=True); cs=pr.cumsum(-1)
    for j,(i,q) in enumerate(b):
        seen=set()
        for _ in range(NS):
            z=list(q)
            for kk,p in enumerate(ps[j]): z[p]=int(ti[j,kk,min(29,(cs[j,kk]<rng.random()).sum())])
            z=[c for c in z[1:-1] if c not in (4,1)]
            w=''
            for c in z: x=v[c]; w+=x[2:] if x.startswith('##') else ' '+x
            w=w.strip()
            w=re.sub(r' ([?!.,~/\-+])',r'\1',w)
            if w and w!=R[i][2] and w not in seen: seen.add(w); out.append((i,w))
    if s//B%50==0: print(s,len(jobs),round(time.time()-t0),flush=True)
with open('mlm_all.tsv','w',encoding='utf-8') as g:
    for i,w in out: g.write(f'{R[i][0]}\t{i}\t{w}\n')
print(len(out))
