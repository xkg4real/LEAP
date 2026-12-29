"""7단계. 글자마다 이름 안(1)/밖(0)을 고르는 선형 모델. 둘레 글자 묶음의 해시만 쓴다.
  python s7_names.py eval | final
"""
import sys,pickle; import numpy as np,scipy.sparse as sp; from common import *; import softmax as S; from feat import clean_,feats,spans,path
BITS,LIFT,SWITCH=14,1.5,1.5   # 특징 칸 2^14, 이름 쪽에 얹는 점수, 안팎이 바뀔 때마다 깎는 점수
def gold(text,names):
    g=np.zeros(len(text),int); 
    for n in sorted(names,key=len,reverse=True):
        st=0
        while True:
            k=text.find(n,st)
            if k<0: break
            if g[k:k+len(n)].sum()==0: g[k:k+len(n)]=1; break
            st=k+1
    return g
def mat(rows,bits):
    r,c,yy,own=[],[],[],[]; n=0
    for j,(t,nm) in enumerate(rows):
        cs=clean_(t); g=gold(t,nm)
        for i in range(len(cs)):
            f=feats(cs,i,bits); r+=[n]*len(f); c+=f; yy.append(g[i]); own.append(j); n+=1
    X=sp.csr_matrix((np.full(len(r),.2,np.float32),(r,c)),shape=(n,1<<bits)); X.sum_duplicates(); return X,np.array(yy),np.array(own)
def more(rows,pool,rng):
    """이름만 다른 문장을 하나씩 더해 이름의 생김새보다 둘레 말을 보게 한다."""
    o=list(rows)
    for t,nm in rows:
        s,new=t,[]
        for n in nm:
            q=pool[int(rng.integers(len(pool)))]
            if n in s: s=s.replace(n,q,1); new.append(q)
        if nm: o.append((s,new))
    return o
def learn(rows):
    rng=np.random.default_rng(5); X,y,_=mat(more(rows,sorted({n for _,m in rows for n in m}),rng),BITS); W,b=S.fit(X,np.eye(2,dtype=np.float32)[y],np.ones(len(y)),3e-6,60)
    w=W[:,1]-W[:,0]; s=np.abs(w).max()/127; return np.clip(np.rint(w/s),-127,127).astype(np.int8),np.float32(s*.2),np.float32(b[1]-b[0]+LIFT)
def names(text,M):
    q,s,b=M; cs=clean_(text); d=[float(b)+float(s)*sum(int(q[f]) for f in feats(cs,i,BITS)) for i in range(len(cs))]; return spans(path(d,SWITCH),text) if cs else []
def main(mode):
    R=clean()
    if mode=='eval':
        store=[]
        for w in 'abcd':
            tr=[(r[2],r[4]) for r in R if r[0]!=w]; known={n for _,m in tr for n in m}; M=learn(tr); store+=[(r,known,names(r[2],M)) for r in R if r[0]==w]
        pickle.dump(store,open(os.path.join(WORK,'names.pkl'),'wb')); no=[x for x in store if not x[0][4]]; ye=[x for x in store if x[0][4]]; nw=[x for x in ye if all(n not in x[1] for n in x[0][4])]
        g=sum(len(x[0][4]) for x in ye); p=sum(len(x[2]) for x in store); h=sum(len(set(x[0][4])&set(x[2])) for x in ye)
        print(f'이름 없는 문장에서 잘못 찾음 {100*np.mean([bool(x[2]) for x in no]):.1f}% ({len(no)}) · 이름 있는 문장에서 찾음 {100*np.mean([bool(x[2]) for x in ye]):.1f}% ({len(ye)}) · 배운 적 없는 이름 {100*np.mean([bool(x[2]) for x in nw]):.1f}% ({len(nw)}) · 글자까지 같음 재현 {100*h/g:.1f} 정밀 {100*h/p:.1f}')
    else:
        q,s,b=learn([(r[2],r[4]) for r in R])
        with open(os.path.join(OUT,'names.bin'),'wb') as f: f.write(b'LQN1'+bytes([BITS,0,0,0])+np.array([s,b,SWITCH],'<f4').tobytes()+q.tobytes())
        print('names.bin',os.path.getsize(os.path.join(OUT,'names.bin')))
if __name__=='__main__': main(sys.argv[1])
