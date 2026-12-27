"""4단계. 만든 문장과 선생 다섯(작성자를 뺀 넷 + 전부)의 확률 위 여섯 개를 한 파일로 묶는다."""
import numpy as np,gzip; from common import *
def main(U,oof,out):
    P={}
    for w in ('a','b','c','d','all'):
        L=np.load(f'{oof}/kcb_{w}_U.npy'); L=L-L.max(1,keepdims=True); E=np.exp(L); P[w]=E/E.sum(1,keepdims=True)
    with gzip.open(out,'wt',encoding='utf-8',compresslevel=9) as f:
        f.write('from\tsource\tsaid\tteacher_a\tteacher_b\tteacher_c\tteacher_d\tteacher_all\n')
        for i,(w,src,s) in enumerate(U):
            c=[]
            for t in ('a','b','c','d','all'):
                if t in w: c.append('-'); continue
                p=P[t][i]; o=np.argsort(-p)[:6]; c.append(' '.join(f'{j}:{p[j]:.3f}' for j in o if p[j]>=.004))
            f.write('\t'.join([w,str(src),s]+c)+'\n')
if __name__=='__main__':
    seen=set(); U=[]
    for f in ('mlm.tsv','rule.tsv'):
        for l in open(os.path.join(WORK,f),encoding='utf-8'):
            w,i,s=l.rstrip('\n').split('\t')
            if (w,s) not in seen: seen.add((w,s)); U.append((w,int(i),s))
    main(U,os.path.join(WORK,'oof'),os.path.join(OUT,'pool.tsv.gz')); print(len(U))
