"""8단계. 다른 말로 옮긴 계산이 맞는지 보는 대조 자료 golden.tsv 를 만든다. intent.bin 과 names.bin 을 다시 읽어 계산하므로 파일 형식도 함께 확인된다."""
import struct; import numpy as np; from common import *; import feat,s7_names as N
def read():
    b=open(os.path.join(OUT,'intent.bin'),'rb').read(); assert b[:4]==b'LQI2'; bits,c=b[4],b[5]; s=np.frombuffer(b,'<f4',c,8); k=np.frombuffer(b,'<f4',c,8+4*c); v=np.frombuffer(b,np.uint8,offset=8+8*c)
    q=np.empty(2*len(v),np.int8); q[0::2]=(v&15).astype(np.int8)-7; q[1::2]=(v>>4).astype(np.int8)-7; return bits,c,s,k,q[:(c<<bits)].reshape(1<<bits,c)
def names_model():
    b=open(os.path.join(OUT,'names.bin'),'rb').read(); assert b[:4]==b'LQN1'; s,k,sw=struct.unpack('<3f',b[8:20]); return np.frombuffer(b,np.int8,offset=20),s,k,sw
def score(text,M):
    bits,c,s,k,q=M; f=feat.features(text,bits); m=q[f].astype(int).sum(0) if f else np.zeros(c,int); o=k.astype(float)+s.astype(float)*m/np.sqrt(max(1,len(f))); e=np.exp(o-o.max()); return f,m,o,e/e.sum()
EDGE=['','???','12,000원','넷플릭스 1만7천원 맞아?','YouTube Premium 얼마야','ㅋㅋㅋㅋ','이번달총지출얼마','이번 달   총   지출 얼마!!','OTT 3개 합치면 45,900 원?','가 나 다','3.3% 떼고','헬스장😀 언제 결제돼']
def main():
    M,Q=read(),names_model(); R=clean(); rng=np.random.default_rng(4); by={}
    for r in R: by.setdefault(r[3],[]).append(r[2])
    T=list(EDGE)+[by[c][int(rng.integers(len(by[c])))] for c in CODES]
    while len(T)<100:
        s=R[int(rng.integers(len(R)))][2]
        if s not in T: T.append(s)
    with open(os.path.join(OUT,'golden.tsv'),'w',encoding='utf-8') as g:
        g.write('said\tfeatures\tsums\ttop\tnames\n')
        for t in T:
            f,m,o,p=score(t,M); j=np.argsort(-o,kind='stable')[:3]
            g.write('\t'.join([t,' '.join(map(str,f)),' '.join(map(str,m)),' '.join(f'{CODES[i]}:{o[i]:.4f}:{p[i]:.4f}' for i in j),'|'.join(names(t,Q)) or '-'])+'\n')
    print('golden.tsv',len(T))
def names(t,Q):
    q,s,b,sw=Q; cs=N.clean_(t); d=[b+s*sum(int(q[f]) for f in N.feats(cs,i,N.BITS)) for i in range(len(cs))]; return N.spans(N.path(d,sw),t) if cs else []
if __name__=='__main__': main()
