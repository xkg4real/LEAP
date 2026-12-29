"""5단계. 글자 묶음 선형 모델을 선생의 확률로 가르친다.
  python s5_student.py eval   작성자 하나씩 빼고 재기 (점수는 WORK/lowo.npz)
  python s5_student.py final  네 파일 전부로 배워 intent.bin 을 쓴다 (확률을 맞추는 온도는 eval 결과에서 고른다)
"""
import sys,gzip,re,collections; import numpy as np,scipy.sparse as sp; from common import *; import feat,more,softmax as S
BITS,WR,WV,LAM,IT,CLIP,TOP=14,20,10,1e-6,100,.5,7     # 특징 칸 2^14, 사람이 코드를 붙인 문장과 그 변형의 무게(선생이 붙인 문장은 1), 규제, 되풀이,
                                                    # 코드마다 가장 큰 무게의 절반에서 자르기, 4비트 정수의 끝값
C=len(CODES)
def rows(X): n=np.maximum(np.asarray(X.sum(1)).ravel(),1); return sp.csr_matrix(sp.diags((1/np.sqrt(n)).astype(np.float32))@X,dtype=np.float32)
def pool():
    who,txt,Q=[],[],{t:[] for t in ('a','b','c','d','all')}
    for l in gzip.open(os.path.join(OUT,'pool.tsv.gz'),'rt',encoding='utf-8').read().split('\n')[1:]:
        if not l: continue
        p=l.split('\t'); who.append(p[0]); txt.append(p[2])
        for t,c in zip(Q,p[3:]):
            q=np.zeros(C,np.float32)
            if c!='-':
                for z in c.split(): j,v=z.split(':'); q[int(j)]=float(v)
                q[q==0]=max(0.,1-q.sum())/max(1,(q==0).sum()); q/=q.sum()
            Q[t].append(q)
    return who,txt,{t:np.array(v) for t,v in Q.items()}
def quant(W,b):
    """코드(열)마다 배율 하나를 둔 4비트 정수(-7~7). 가장 큰 무게의 절반에서 자르면 낱말 하나에 끌려가지 않아 처음 보는 말투에서 오히려 낫다."""
    s=np.abs(W).max(0)*CLIP/TOP; s[s==0]=1; return np.clip(np.rint(W/s),-TOP,TOP).astype(np.int8),s.astype(np.float32),b.astype(np.float32)
def pack(q):
    """(칸, 코드) 순서로 늘어놓고 둘씩 한 바이트에. 앞의 것이 아래 네 비트. 값에 7을 더해 0~14 로 둔다."""
    v=(q.reshape(-1)+TOP).astype(np.uint8); v=np.append(v,np.uint8(TOP)) if len(v)%2 else v; return (v[0::2]|(v[1::2]<<4)).tobytes()
def learn(X,Y,w,it=IT): return S.fit(sp.vstack(X).tocsr(),np.vstack(Y),np.concatenate([np.full(len(q),k) for q,k in zip(Y,w)]),LAM,it)
def temperature(L,y):
    """점수를 나눌 온도: 정답의 평균 로그 확률이 가장 큰 값"""
    f=lambda t:-np.log(S.sm(L/t)[np.arange(len(y)),y]+1e-12).mean(); return min(np.arange(.5,3,.05),key=f)
STRANGE='한빛상회 모던다락 블루핀 도토리마켓 새벽김밥 참솔약방 고고라이드 누리짐 하늘세탁 룰루필라테스 미소치킨 올데이카페 북두서점 달토끼분식 자몽스튜디오 레몬노트 파도요가 은하피티 마루렌탈 구름패스 돌고래TV 단비케어 솔방울보험 초록우유 아라넷'.split()   # 배울 때 쓰지 않은 이름
def renamed(r,rng):
    s=r[2]
    for n in r[4]: s=s.replace(n,STRANGE[int(rng.integers(len(STRANGE)))],1)
    return s
def main(mode):
    R=clean(); y=np.array([CODES.index(r[3]) for r in R]); W=np.array([r[0] for r in R]); Y=np.eye(C,dtype=np.float32)[y]
    who,txt,Q=pool(); XR,XU=rows(feat.csr([r[2] for r in R],BITS)),rows(feat.csr(txt,BITS)); V=more.variants(R); vi=np.array([i for i,_ in V]); XV=rows(feat.csr([t for _,t in V],BITS)); os.makedirs(WORK,exist_ok=True)
    if mode=='eval':
        dup={}; key=lambda s:re.sub('[^0-9a-z가-힣ㄱ-ㅎㅏ-ㅣ]','',s.lower())
        for r in raw(): dup.setdefault(key(r[2]),set()).add(r[0])
        once=np.array([len(dup[key(r[2])])==1 for r in R]); L=np.zeros((len(R),C),np.float32); Lp=L.copy(); Lf=L.copy(); rng=np.random.default_rng(1); XG=rows(feat.csr([r[2].replace(' ','') for r in R],BITS)); XN=rows(feat.csr([renamed(r,rng) for r in R],BITS)); nm=np.array([bool(r[4]) and r[3] in more.NAMED for r in R]); side=[]
        for w in 'abcd':
            tr,te=np.where(W!=w)[0],np.where(W==w)[0]; u=np.array([w not in x for x in who])
            v=W[vi]!=w; Wt,b=learn([XR[tr],XV[v],XU[u]],[Y[tr],Y[vi[v]],Q[w][u]],[WR,WV,1]); Lf[te]=S.predict(XR[te],Wt,b); q,s,b=quant(Wt,b); L[te]=XR[te]@(q*s)+b; Lp[te]=S.predict(XR[te],*learn([XR[tr]],[Y[tr]],[1],80))
            hit=lambda X:(X[te]@(q*s)+b).argmax(1)==y[te]; side.append([hit(XG).mean(),hit(XR)[nm[te]].mean(),hit(XN)[nm[te]].mean()]); np.savez(os.path.join(WORK,f'fold_{w}.npz'),q=q,s=s,b=b)
            m=te[once[te]]; print(w,'선생에게 배움',round((Lf[m].argmax(1)==y[m]).mean()*100,1),'4비트',round((L[m].argmax(1)==y[m]).mean()*100,1),'문장만',round((Lp[m].argmax(1)==y[m]).mean()*100,1),flush=True)
        print('붙여 쓴 문장, 이름 있는 문장, 그 이름을 처음 보는 이름으로 바꾼 문장',np.round(100*np.mean(side,0),1)); T=temperature(L,y); print('온도',T); np.savez(os.path.join(WORK,'lowo.npz'),L=L,Lp=Lp,Lf=Lf,y=y,once=once,W=W,T=T)
    else:
        T=float(np.load(os.path.join(WORK,'lowo.npz'))['T']); q,s,b=quant(*learn([XR,XV,XU],[Y,Y[vi],Q['all']],[WR,WV,1])); s,b=(s/T).astype('<f4'),(b/T).astype('<f4')
        with open(os.path.join(OUT,'intent.bin'),'wb') as f: f.write(b'LQI2'+bytes([BITS,C,0,0])+s.tobytes()+b.tobytes()+pack(q))
        print('intent.bin',os.path.getsize(os.path.join(OUT,'intent.bin')),'바이트, 배운 문장 정확도',(( XR@(q*s)+b).argmax(1)==y).mean())
if __name__=='__main__': main(sys.argv[1])
